package dev.dshn.app.runtime

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Locale

enum class ContainerFileSortMode {
    NAME,
    SIZE_DESC,
    MODIFIED_DESC
}

data class ContainerFileEntry(
    val name: String,
    val containerPath: String,
    val isDirectory: Boolean,
    val isSymlink: Boolean,
    val isEscapedSymlink: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val isHtmlPreviewable: Boolean,
    val isProtectedAnchor: Boolean
)

/**
 * Strictly confined file manager for user-accessible container paths (`/root` and, when explicitly
 * mounted by the user, `/mnt/workspace`).
 *
 * Security invariants:
 * - Confines every operation to canonical paths under `<rootfs>/root` or `<extraWorkspaceHostDir>`.
 * - Rejects `..`, NUL bytes, backslashes, and symlink escapes outside the active root.
 * - Hides and blocks read/write/export/rename/delete on all DSHN credential and security paths
 *   (`files/security`, `secrets.enc`, `adb_identity.enc`, `agent_secrets.enc`, `third_party_keys.enc`,
 *   `deepseek_account.enc`, `audit.jsonl`, `/root/.dsh/api_key`, `/root/.dsh/.credentials.yaml`,
 *   `/root/.dsh/dshn-providers.patch.yml`).
 * - Recursive deletion never traverses through symlinks (`LinkOption.NOFOLLOW_LINKS`).
 */
class ContainerFileManager(
    private val rootfsDir: File,
    private val extraWorkspaceHostDirProvider: () -> File? = { null }
) {
    companion object {
        const val ROOT_HOME = "/root"
        const val WORKSPACE_MOUNT = "/mnt/workspace"
        const val MAX_IMPORT_BYTES = 256L * 1024L * 1024L
        const val MAX_SHARE_STAGE_BYTES = 100L * 1024L * 1024L
        private const val SHARE_STALE_MS = 2L * 60L * 60L * 1000L

        private val PROTECTED_MARKERS = listOf(
            "files/security",
            "secrets.enc",
            "adb_identity.enc",
            "agent_secrets.enc",
            "third_party_keys.enc",
            "deepseek_account.enc",
            "audit.jsonl"
        )

        private val DSH_SECRET_NAMES = setOf(
            "api_key",
            ".credentials.yaml",
            "dshn-providers.patch.yml"
        )

        private val PROTECTED_ANCHORS = setOf(
            ROOT_HOME,
            WORKSPACE_MOUNT,
            "/root/.dsh"
        )

        fun normalizeContainerPath(raw: String): String? {
            val cleaned = raw.trim().replace('\\', '/')
            if (!cleaned.startsWith("/") || cleaned.indexOf('\u0000') >= 0) return null
            val parts = cleaned.split('/').filter { it.isNotEmpty() && it != "." }
            if (parts.any { it == ".." }) return null
            if (parts.isEmpty()) return null
            return "/" + parts.joinToString("/")
        }

        fun parentContainerPath(containerPath: String): String? {
            val norm = normalizeContainerPath(containerPath) ?: return null
            if (norm == ROOT_HOME || norm == WORKSPACE_MOUNT) return null
            val idx = norm.lastIndexOf('/')
            if (idx <= 0) return null
            val parent = norm.substring(0, idx)
            return if (parent == ROOT_HOME || parent.startsWith("$ROOT_HOME/") ||
                parent == WORKSPACE_MOUNT || parent.startsWith("$WORKSPACE_MOUNT/")
            ) {
                parent
            } else {
                null
            }
        }

        fun isProtectedSecretPath(containerPath: String, hostPath: String? = null): Boolean {
            val normContainer = containerPath.replace('\\', '/').lowercase(Locale.ROOT)
            if (PROTECTED_MARKERS.any { normContainer.contains(it) }) return true
            if (normContainer == "/root/.dsh/api_key" ||
                normContainer == "/root/.dsh/.credentials.yaml" ||
                normContainer == "/root/.dsh/dshn-providers.patch.yml"
            ) {
                return true
            }
            if (normContainer.startsWith("/root/.dsh/")) {
                val baseName = normContainer.substringAfterLast('/')
                if (baseName in DSH_SECRET_NAMES) return true
            }
            if (hostPath != null) {
                val normHost = hostPath.replace('\\', '/').lowercase(Locale.ROOT)
                if (PROTECTED_MARKERS.any { normHost.contains(it) }) return true
                if (normHost.contains("/.dsh/")) {
                    val baseName = normHost.substringAfterLast('/')
                    if (baseName in DSH_SECRET_NAMES) return true
                }
            }
            return false
        }

        fun guessMimeType(name: String): String {
            return when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "html", "htm" -> "text/html"
                "md", "markdown" -> "text/markdown"
                "txt", "log", "env", "ini", "conf", "cfg" -> "text/plain"
                "json", "jsonl" -> "application/json"
                "xml" -> "application/xml"
                "yml", "yaml" -> "text/yaml"
                "csv" -> "text/csv"
                "js", "mjs", "cjs", "ts", "tsx", "jsx", "kt", "java", "py", "rs", "sh", "c", "cpp", "h", "css", "sql" -> "text/plain"
                "pdf" -> "application/pdf"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "svg" -> "image/svg+xml"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "ogg" -> "audio/ogg"
                "mp4" -> "video/mp4"
                "webm" -> "video/webm"
                "zip" -> "application/zip"
                "gz", "tgz" -> "application/gzip"
                "tar" -> "application/x-tar"
                "apk" -> "application/vnd.android.package-archive"
                else -> "application/octet-stream"
            }
        }

        fun isHtmlFile(name: String): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return ext == "html" || ext == "htm"
        }

        private fun isSameOrInside(root: File, target: File): Boolean {
            val r = root.path
            val t = target.path
            return t == r || t.startsWith(r + File.separator)
        }
    }

    private data class ResolvedTarget(
        val containerPath: String,
        val allowedRoot: File,
        val hostFile: File,
        val isSymlink: Boolean,
        val isEscapedSymlink: Boolean
    )

    fun hasWorkspaceMount(): Boolean {
        val dir = extraWorkspaceHostDirProvider() ?: return false
        return dir.exists() && dir.isDirectory
    }

    private fun resolveTarget(rawContainerPath: String, allowMissingLeaf: Boolean = false): ResolvedTarget? {
        val norm = normalizeContainerPath(rawContainerPath) ?: return null
        if (isProtectedSecretPath(norm)) return null

        val (rootHostRaw, hostFileRaw) = when {
            norm == ROOT_HOME -> File(rootfsDir, "root") to File(rootfsDir, "root")
            norm.startsWith("$ROOT_HOME/") -> {
                val rel = norm.removePrefix("$ROOT_HOME/")
                File(rootfsDir, "root") to File(File(rootfsDir, "root"), rel)
            }
            norm == WORKSPACE_MOUNT -> {
                val ws = extraWorkspaceHostDirProvider()?.takeIf { it.exists() && it.isDirectory } ?: return null
                ws to ws
            }
            norm.startsWith("$WORKSPACE_MOUNT/") -> {
                val ws = extraWorkspaceHostDirProvider()?.takeIf { it.exists() && it.isDirectory } ?: return null
                val rel = norm.removePrefix("$WORKSPACE_MOUNT/")
                ws to File(ws, rel)
            }
            else -> return null
        }

        val canonicalRoot = runCatching { rootHostRaw.canonicalFile }.getOrNull() ?: return null
        val isSymlink = runCatching { Files.isSymbolicLink(hostFileRaw.toPath()) }.getOrDefault(false)

        if (allowMissingLeaf && !hostFileRaw.exists() && !isSymlink) {
            val parentCanonical = runCatching { hostFileRaw.parentFile?.canonicalFile }.getOrNull() ?: return null
            if (!isSameOrInside(canonicalRoot, parentCanonical)) return null
            if (isProtectedSecretPath(norm, File(parentCanonical, hostFileRaw.name).path)) return null
            return ResolvedTarget(
                containerPath = norm,
                allowedRoot = canonicalRoot,
                hostFile = File(parentCanonical, hostFileRaw.name),
                isSymlink = false,
                isEscapedSymlink = false
            )
        }

        val canonicalTarget = runCatching { hostFileRaw.canonicalFile }.getOrNull()
        val escaped = canonicalTarget == null || !isSameOrInside(canonicalRoot, canonicalTarget)
        if (!isSymlink && escaped) return null
        if (canonicalTarget != null && isProtectedSecretPath(norm, canonicalTarget.path)) return null

        return ResolvedTarget(
            containerPath = norm,
            allowedRoot = canonicalRoot,
            hostFile = hostFileRaw,
            isSymlink = isSymlink,
            isEscapedSymlink = escaped
        )
    }

    fun listDirectory(
        containerDir: String,
        showHidden: Boolean = false,
        sortMode: ContainerFileSortMode = ContainerFileSortMode.NAME
    ): Result<List<ContainerFileEntry>> = runCatching {
        val resolved = resolveTarget(containerDir)
            ?: throw SecurityException("路径不在允许访问范围内：$containerDir")
        if (resolved.isEscapedSymlink) {
            throw SecurityException("禁止访问指向容器外的符号链接")
        }
        val dir = resolved.hostFile
        if (!dir.exists() || !dir.isDirectory) {
            throw IOException("目录不存在：$containerDir")
        }
        val rawChildren = dir.listFiles() ?: emptyArray()
        val items = ArrayList<ContainerFileEntry>(rawChildren.size)
        for (child in rawChildren) {
            val name = child.name
            if (!showHidden && name.startsWith(".")) continue
            val childContainerPath = "${resolved.containerPath.trimEnd('/')}/$name"
            val pathObj = child.toPath()
            val isLink = runCatching { Files.isSymbolicLink(pathObj) }.getOrDefault(false)
            val canonicalChild = runCatching { child.canonicalFile }.getOrNull()
            if (isProtectedSecretPath(childContainerPath, canonicalChild?.path ?: child.path)) continue
            val escaped = isLink && (canonicalChild == null || !isSameOrInside(resolved.allowedRoot, canonicalChild))
            val isDir = if (escaped) false else child.isDirectory
            val size = if (isDir || escaped) 0L else runCatching { child.length() }.getOrDefault(0L)
            val mtime = runCatching { child.lastModified() }.getOrDefault(0L)
            items.add(
                ContainerFileEntry(
                    name = name,
                    containerPath = childContainerPath,
                    isDirectory = isDir,
                    isSymlink = isLink,
                    isEscapedSymlink = escaped,
                    sizeBytes = size,
                    lastModifiedMs = mtime,
                    mimeType = if (isDir) "inode/directory" else guessMimeType(name),
                    isHtmlPreviewable = !isDir && !escaped && isHtmlFile(name),
                    isProtectedAnchor = childContainerPath in PROTECTED_ANCHORS
                )
            )
        }

        val comparator = when (sortMode) {
            ContainerFileSortMode.NAME -> compareBy<ContainerFileEntry>({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) })
            ContainerFileSortMode.SIZE_DESC -> compareBy<ContainerFileEntry>({ !it.isDirectory }, { -it.sizeBytes }, { it.name.lowercase(Locale.ROOT) })
            ContainerFileSortMode.MODIFIED_DESC -> compareBy<ContainerFileEntry>({ !it.isDirectory }, { -it.lastModifiedMs }, { it.name.lowercase(Locale.ROOT) })
        }
        items.sortedWith(comparator)
    }

    fun createFolder(parentContainerDir: String, rawFolderName: String): Result<String> = runCatching {
        val cleanName = validateSingleSegmentName(rawFolderName)
        val parent = resolveTarget(parentContainerDir)
            ?: throw SecurityException("父目录受限：$parentContainerDir")
        if (parent.isEscapedSymlink || !parent.hostFile.isDirectory) {
            throw IOException("父目录不可用：$parentContainerDir")
        }
        val childContainerPath = "${parent.containerPath.trimEnd('/')}/$cleanName"
        val childTarget = resolveTarget(childContainerPath, allowMissingLeaf = true)
            ?: throw SecurityException("目标路径受限：$childContainerPath")
        if (childTarget.hostFile.exists()) {
            throw IOException("同名文件或文件夹已存在：$cleanName")
        }
        check(childTarget.hostFile.mkdir()) { "创建文件夹失败：$cleanName" }
        childContainerPath
    }

    fun renameEntry(containerPath: String, rawNewName: String): Result<String> = runCatching {
        val cleanNewName = validateSingleSegmentName(rawNewName)
        val src = resolveTarget(containerPath)
            ?: throw SecurityException("路径受限：$containerPath")
        if (src.containerPath in PROTECTED_ANCHORS) {
            throw SecurityException("系统保护目录不可重命名：${src.containerPath}")
        }
        if (!src.hostFile.exists() && !src.isSymlink) {
            throw IOException("文件不存在：$containerPath")
        }
        val parentPath = parentContainerPath(src.containerPath)
            ?: throw SecurityException("无法重命名根目录")
        val dstContainerPath = "$parentPath/$cleanNewName"
        if (dstContainerPath == src.containerPath) return@runCatching dstContainerPath
        val dst = resolveTarget(dstContainerPath, allowMissingLeaf = true)
            ?: throw SecurityException("目标名称受限：$cleanNewName")
        if (dst.hostFile.exists() || Files.isSymbolicLink(dst.hostFile.toPath())) {
            throw IOException("目标名称已存在：$cleanNewName")
        }
        check(src.hostFile.renameTo(dst.hostFile)) { "重命名失败：$cleanNewName" }
        dstContainerPath
    }

    fun deleteEntry(containerPath: String): Result<Long> = runCatching {
        val target = resolveTarget(containerPath)
            ?: throw SecurityException("路径受限：$containerPath")
        if (target.containerPath in PROTECTED_ANCHORS) {
            throw SecurityException("系统保护目录不可删除：${target.containerPath}")
        }
        if (!target.hostFile.exists() && !target.isSymlink) {
            throw IOException("文件不存在：$containerPath")
        }
        deleteRecursivelyNoFollow(target.hostFile)
    }

    fun importFromStream(
        parentContainerDir: String,
        displayName: String,
        inputStream: InputStream
    ): Result<ContainerFileEntry> = runCatching {
        val parent = resolveTarget(parentContainerDir)
            ?: throw SecurityException("目标目录受限：$parentContainerDir")
        if (parent.isEscapedSymlink || !parent.hostFile.isDirectory) {
            throw IOException("目标目录不可用：$parentContainerDir")
        }
        val existingNames = parent.hostFile.list()?.toSet().orEmpty()
        val rawLeaf = displayName.substringAfterLast('/').substringAfterLast('\\')
            .replace("..", "_")
            .trimStart('.')
        val safeBase = ContainerUploads.sanitizeFileName(rawLeaf.ifBlank { "file" })
        val finalName = ContainerUploads.dedupeName(safeBase, existingNames)
        val childContainerPath = "${parent.containerPath.trimEnd('/')}/$finalName"
        val dst = resolveTarget(childContainerPath, allowMissingLeaf = true)
            ?: throw SecurityException("不允许导入此文件名：$finalName")

        var total = 0L
        var created: File? = null
        try {
            created = dst.hostFile
            dst.hostFile.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = inputStream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_IMPORT_BYTES) {
                        throw IOException("单文件超过 ${MAX_IMPORT_BYTES / (1024 * 1024)} MB 限制")
                    }
                    out.write(buf, 0, n)
                }
                out.flush()
            }
        } catch (t: Throwable) {
            runCatching { created?.delete() }
            throw t
        }
        ContainerFileEntry(
            name = finalName,
            containerPath = childContainerPath,
            isDirectory = false,
            isSymlink = false,
            isEscapedSymlink = false,
            sizeBytes = total,
            lastModifiedMs = dst.hostFile.lastModified(),
            mimeType = guessMimeType(finalName),
            isHtmlPreviewable = isHtmlFile(finalName),
            isProtectedAnchor = false
        )
    }

    fun exportToStream(containerPath: String, outputStream: OutputStream): Result<Long> = runCatching {
        val src = resolveTarget(containerPath)
            ?: throw SecurityException("路径受限：$containerPath")
        if (src.isEscapedSymlink) {
            throw SecurityException("禁止导出指向容器外的符号链接")
        }
        val file = src.hostFile
        if (!file.isFile) {
            throw IOException("只能导出普通文件：$containerPath")
        }
        if (!file.canRead()) {
            throw IOException("文件不可读（可能由 Root 进程创建）：$containerPath")
        }
        var copied = 0L
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                outputStream.write(buf, 0, n)
                copied += n
            }
            outputStream.flush()
        }
        copied
    }

    /**
     * Stages a container regular file into `cacheDir/share-exports/` so Android's `FileProvider`
     * can share it via `ACTION_SEND` without exposing `rootfs` in `dshn_file_paths.xml`.
     */
    fun stageForShare(containerPath: String, shareExportsDir: File): Result<File> = runCatching {
        val src = resolveTarget(containerPath)
            ?: throw SecurityException("路径受限：$containerPath")
        if (src.isEscapedSymlink) {
            throw SecurityException("禁止分享指向容器外的符号链接")
        }
        val file = src.hostFile
        if (!file.isFile) {
            throw IOException("只能分享普通文件：$containerPath")
        }
        if (!file.canRead()) {
            throw IOException("文件不可读：$containerPath")
        }
        if (file.length() > MAX_SHARE_STAGE_BYTES) {
            throw IOException("超过 100 MB 的文件请使用「保存到手机」导出")
        }
        shareExportsDir.mkdirs()
        val cutoff = System.currentTimeMillis() - SHARE_STALE_MS
        shareExportsDir.listFiles()?.forEach { old ->
            if (old.isFile && old.lastModified() < cutoff) runCatching { old.delete() }
        }
        val cleanName = ContainerUploads.sanitizeFileName(file.name)
        val outFile = File(shareExportsDir, cleanName)
        file.inputStream().use { input ->
            outFile.outputStream().use { out ->
                input.copyTo(out, bufferSize = 64 * 1024)
                out.flush()
            }
        }
        outFile
    }

    private fun validateSingleSegmentName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") {
            throw IllegalArgumentException("名称不能为空或为 . / ..")
        }
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.indexOf('\u0000') >= 0) {
            throw IllegalArgumentException("名称不能包含斜杠或非法字符")
        }
        if (trimmed.length > 120) {
            throw IllegalArgumentException("名称过长（最多 120 个字符）")
        }
        return trimmed
    }

    private fun deleteRecursivelyNoFollow(target: File): Long {
        val path = target.toPath()
        if (Files.isSymbolicLink(path)) {
            Files.deleteIfExists(path)
            return 0L
        }
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            var freed = 0L
            target.listFiles()?.forEach { child ->
                freed += deleteRecursivelyNoFollow(child)
            }
            if (!target.delete()) {
                throw IOException("无法删除目录：${target.name}")
            }
            return freed
        }
        val sz = target.length()
        if (!target.delete()) {
            throw IOException("无法删除文件：${target.name}")
        }
        return sz
    }
}
