package dev.dshn.app.runtime

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SnapshotStorageItem(
    val info: EnvSnapshotInfo,
    val sizeBytes: Long
)

data class StorageBreakdown(
    val computedAtMs: Long = 0L,
    val runtimeEnvBytes: Long = 0L,
    val dshDataBytes: Long = 0L,
    val sessionCount: Int = 0,
    val workspaceFilesBytes: Long = 0L,
    val uploadsBytes: Long = 0L,
    val uploadsFileCount: Int = 0,
    val snapshotsBytes: Long = 0L,
    val snapshots: List<SnapshotStorageItem> = emptyList(),
    val pluginStagingBytes: Long = 0L,
    val cleanablePluginStagingBytes: Long = 0L,
    val tempCachesBytes: Long = 0L,
    val v8CacheBytes: Long = 0L,
    val logsBytes: Long = 0L,
    val deviceAvailableBytes: Long = 0L
) {
    val totalAppBytes: Long
        get() = runtimeEnvBytes + dshDataBytes + workspaceFilesBytes +
            snapshotsBytes + pluginStagingBytes + tempCachesBytes + v8CacheBytes + logsBytes

    val totalCleanableCacheBytes: Long
        get() = tempCachesBytes + v8CacheBytes
}

data class CleanupResult(
    val removedCount: Int,
    val freedBytes: Long
)

@Serializable
data class DshBackupMeta(
    val formatVersion: Int = 1,
    val exportedAtMs: Long = 0L,
    val dshVersion: String = "",
    val appVersion: String = "",
    val sessionCount: Int = 0,
    val excludesSecrets: Boolean = true
)

data class DshBackupExportResult(
    val meta: DshBackupMeta,
    val filesWritten: Int,
    val rawBytesRead: Long,
    val compressedBytesWritten: Long,
    val sha256Hex: String
)

data class DshBackupImportResult(
    val restoredSessionCount: Int,
    val backupMeta: DshBackupMeta?,
    val preImportSnapshotId: String?,
    val filesExtracted: Int
)

/**
 * Computes storage usage across DSHN's private directories, performs safe cache/upload/snapshot
 * cleanups, and handles credential-free `.tar.gz` export and transactional import of `~/.dsh`.
 *
 * Security invariants:
 * - Never follows symlinks when calculating sizes or cleaning directories.
 * - Never includes `files/security/`, `api_key`, `.credentials.yaml`, `dshn-providers.patch.yml`,
 *   `*.enc`, `*.lock`, or `*.sock` in exported backups.
 * - Strips any secret files from imported archives before atomic swap and always preserves local
 *   credentials via [EnvManager.replaceDshStateAtomically].
 */
class DshnStorageManager(
    private val envManager: EnvManager,
    private val cacheDir: File,
    private val posixOps: TarGzExtractor.PosixFsOps = TarGzExtractor.DefaultPosixFsOps
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    companion object {
        const val MAX_IMPORT_COMPRESSED_BYTES = 512L * 1024L * 1024L
        const val MAX_IMPORT_EXTRACTED_BYTES = 1024L * 1024L * 1024L
        const val MAX_IMPORT_ENTRIES = 60_000
        const val SHARE_EXPORTS_DIR_NAME = "share-exports"

        private val BACKUP_EXCLUDED_BASENAMES = setOf(
            "api_key",
            ".credentials.yaml",
            "dshn-providers.patch.yml",
            "secrets.enc",
            "adb_identity.enc",
            "agent_secrets.enc",
            "third_party_keys.enc",
            "deepseek_account.enc",
            "audit.jsonl"
        )

        fun isExcludedFromDshBackup(relPath: String): Boolean {
            val norm = relPath.replace('\\', '/').trimStart('/')
            val base = norm.substringAfterLast('/')
            if (base in BACKUP_EXCLUDED_BASENAMES) return true
            if (base.endsWith(".lock") || base.endsWith(".sock") || base.endsWith(".enc")) return true
            if (norm.contains("files/security")) return true
            return false
        }

        fun buildBackupFileName(exportedAtMs: Long = System.currentTimeMillis()): String {
            val fmt = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
            return "dshn-backup-${fmt.format(Date(exportedAtMs))}.tar.gz"
        }

        fun formatBytes(bytes: Long): String {
            val b = bytes.coerceAtLeast(0L)
            return when {
                b >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
                b >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
                b >= 1024L -> String.format(Locale.US, "%.1f KB", b / 1024.0)
                else -> "$b B"
            }
        }
    }

    fun computeBreakdown(
        defaultCwd: String = "/root",
        extraWorkspaceHostDir: File? = null
    ): StorageBreakdown {
        val rootfs = envManager.rootfs
        val rootHome = File(rootfs, "root")
        val dshDir = envManager.dshStateDir
        val pluginStagingDir = LocalPluginImporter.stagingRoot(rootfs)
        val v8CacheDir = File(rootHome, ".cache/dshn-v8")

        // 1. Runtime environment (Ubuntu rootfs minus /root)
        val runtimeEnvBytes = if (rootfs.isDirectory) {
            rootfs.listFiles()?.sumOf { child ->
                if (child.name == "root") 0L else computeSizeNoFollow(child)
            } ?: 0L
        } else {
            0L
        }

        // 2. ~/.dsh (excluding local-plugins staging, which has its own bucket)
        val dshDataBytes = if (dshDir.isDirectory) {
            dshDir.listFiles()?.sumOf { child ->
                if (child.name == "local-plugins") 0L else computeSizeNoFollow(child)
            } ?: 0L
        } else {
            0L
        }
        val sessionCount = countSessions(File(dshDir, "sessions"))

        // 3. Plugin staging (total vs cleanable)
        val pluginStagingBytes = computeSizeNoFollow(pluginStagingDir)
        val cleanablePluginStagingBytes = computeCleanablePluginStagingBytes(rootfs)

        // 4. V8 compile cache & user workspace files under /root (excluding .dsh and .cache/dshn-v8)
        val v8CacheBytes = computeSizeNoFollow(v8CacheDir)
        val workspaceFilesBytes = if (rootHome.isDirectory) {
            rootHome.listFiles()?.sumOf { child ->
                when (child.name) {
                    ".dsh" -> 0L
                    ".cache" -> {
                        val totalDotCache = computeSizeNoFollow(child)
                        (totalDotCache - v8CacheBytes).coerceAtLeast(0L)
                    }
                    else -> computeSizeNoFollow(child)
                }
            } ?: 0L
        } else {
            0L
        }

        // 5. Active uploads directory (<defaultCwd>/uploads)
        val uploadsDir = resolveUploadsDir(defaultCwd, extraWorkspaceHostDir)
        val (uploadsFileCount, uploadsBytes) = if (uploadsDir != null && uploadsDir.isDirectory) {
            countAndSizeFilesNoFollow(uploadsDir)
        } else {
            0 to 0L
        }

        // 6. Snapshots
        val snapItems = envManager.listSnapshots().map { info ->
            SnapshotStorageItem(info = info, sizeBytes = computeSizeNoFollow(File(info.path)))
        }
        val snapshotsBytes = snapItems.sumOf { it.sizeBytes }

        // 7. Temporary app caches (attach-tmp, camera, share-exports, bxroot-tmp, diagnostics)
        val tempCachesBytes = listOf(
            File(cacheDir, "attach-tmp"),
            File(cacheDir, "camera"),
            File(cacheDir, SHARE_EXPORTS_DIR_NAME),
            File(cacheDir, "bxroot-tmp"),
            File(cacheDir, "dshn-diagnostics-latest.json")
        ).sumOf { computeSizeNoFollow(it) }

        // 8. Logs
        val logsBytes = computeSizeNoFollow(File(envManager.appFilesDir, "logs"))

        val availBytes = runCatching { envManager.appFilesDir.usableSpace }.getOrDefault(0L)

        return StorageBreakdown(
            computedAtMs = System.currentTimeMillis(),
            runtimeEnvBytes = runtimeEnvBytes,
            dshDataBytes = dshDataBytes,
            sessionCount = sessionCount,
            workspaceFilesBytes = workspaceFilesBytes,
            uploadsBytes = uploadsBytes,
            uploadsFileCount = uploadsFileCount,
            snapshotsBytes = snapshotsBytes,
            snapshots = snapItems,
            pluginStagingBytes = pluginStagingBytes,
            cleanablePluginStagingBytes = cleanablePluginStagingBytes,
            tempCachesBytes = tempCachesBytes,
            v8CacheBytes = v8CacheBytes,
            logsBytes = logsBytes,
            deviceAvailableBytes = availBytes
        )
    }

    /**
     * Clears safe regenerable caches: image/camera/share temp dirs, diagnostics scratch file,
     * Node V8 compile cache, and `bxroot-tmp` (when [runtimeRunning] is false).
     */
    fun clearTemporaryCaches(runtimeRunning: Boolean): CleanupResult {
        var removed = 0
        var freed = 0L
        val dirs = mutableListOf(
            File(cacheDir, "attach-tmp"),
            File(cacheDir, "camera"),
            File(cacheDir, SHARE_EXPORTS_DIR_NAME),
            File(envManager.rootfs, "root/.cache/dshn-v8")
        )
        if (!runtimeRunning) {
            dirs += File(cacheDir, "bxroot-tmp")
        }
        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles()?.forEach { child ->
                val sz = computeSizeNoFollow(child)
                if (deleteNoFollow(child)) {
                    removed++
                    freed += sz
                }
            }
        }
        val diagFile = File(cacheDir, "dshn-diagnostics-latest.json")
        if (diagFile.isFile) {
            val sz = diagFile.length()
            if (runCatching { diagFile.delete() }.getOrDefault(false)) {
                removed++
                freed += sz
            }
        }
        return CleanupResult(removedCount = removed, freedBytes = freed)
    }

    /** Clears unreferenced local plugin staging artifacts while protecting installed local plugins. */
    fun clearPluginStaging(): CleanupResult {
        val (count, freed) = LocalPluginImporter.clearStagingDir(envManager.rootfs, includeReferenced = false)
        return CleanupResult(removedCount = count, freedBytes = freed)
    }

    /** Clears uploaded files inside `<defaultCwd>/uploads` strictly within allowed container roots. */
    fun clearUploadsDirectory(
        defaultCwd: String = "/root",
        extraWorkspaceHostDir: File? = null
    ): CleanupResult {
        val dir = resolveUploadsDir(defaultCwd, extraWorkspaceHostDir) ?: return CleanupResult(0, 0L)
        if (!dir.exists() || !dir.isDirectory) return CleanupResult(0, 0L)
        var removed = 0
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            val sz = computeSizeNoFollow(child)
            if (deleteNoFollow(child)) {
                removed++
                freed += sz
            }
        }
        return CleanupResult(removedCount = removed, freedBytes = freed)
    }

    /**
     * Streams a credential-free `.tar.gz` backup of `/root/.dsh` into [outputStream].
     * Format: `backup.meta.json` + `dsh-data/...`.
     */
    fun exportDshBackupToStream(
        outputStream: OutputStream,
        appVersion: String = ""
    ): Result<DshBackupExportResult> = runCatching {
        val dshDir = envManager.dshStateDir
        require(dshDir.exists() && dshDir.isDirectory) { "未找到 ~/.dsh 数据目录" }
        val manifest = envManager.loadManifest()
        val now = System.currentTimeMillis()
        val sessionCount = countSessions(File(dshDir, "sessions"))
        val meta = DshBackupMeta(
            formatVersion = 1,
            exportedAtMs = now,
            dshVersion = manifest.dshVersion,
            appVersion = appVersion,
            sessionCount = sessionCount,
            excludesSecrets = true
        )
        val metaBytes = json.encodeToString(meta).toByteArray(Charsets.UTF_8)
        val stats = TarGzArchiver.archiveDirectory(
            sourceDir = dshDir,
            outputStream = outputStream,
            rootPrefixInArchive = "dsh-data",
            extraEntries = listOf(
                TarGzArchiver.ExtraBytesEntry(
                    archivePath = "backup.meta.json",
                    content = metaBytes,
                    mtimeSeconds = now / 1000L
                )
            ),
            shouldInclude = { relPath, _ -> !isExcludedFromDshBackup(relPath) }
        )
        DshBackupExportResult(
            meta = meta,
            filesWritten = stats.filesWritten,
            rawBytesRead = stats.rawBytesRead,
            compressedBytesWritten = stats.compressedBytesWritten,
            sha256Hex = stats.sha256Hex
        )
    }

    /**
     * Imports a `.tar.gz` backup of `~/.dsh` from [inputStream].
     *
     * Supports:
     * - DSHN backup archives (`backup.meta.json` + `dsh-data/...`)
     * - Raw `~/.dsh` tarballs (`.dsh/...` or `sessions/...` at archive root)
     *
     * Enforces compressed/entry/extracted size ceilings, strips any embedded credentials, validates
     * session format compatibility, creates a pre-import safety snapshot, and atomically swaps
     * `/root/.dsh` while preserving local credentials.
     */
    fun importDshBackupFromStream(
        inputStream: InputStream,
        createSafetySnapshot: Boolean = true
    ): Result<DshBackupImportResult> = runCatching {
        val staging = File(envManager.envDir, "import-staging-${System.currentTimeMillis()}")
        if (staging.exists()) staging.deleteRecursively()
        staging.mkdirs()
        try {
            val limited = LimitedInputStream(inputStream, MAX_IMPORT_COMPRESSED_BYTES)
            val stats = TarGzExtractor.extract(
                gzipStream = limited,
                destDir = staging,
                posixOps = posixOps,
                onProgress = { compressedBytes, entries ->
                    if (compressedBytes > MAX_IMPORT_COMPRESSED_BYTES) {
                        throw IOException("备份压缩包超过 512 MB 上限")
                    }
                    if (entries > MAX_IMPORT_ENTRIES) {
                        throw IOException("备份文件条目数超过 $MAX_IMPORT_ENTRIES 上限")
                    }
                }
            )
            val extractedSize = computeSizeNoFollow(staging)
            if (extractedSize > MAX_IMPORT_EXTRACTED_BYTES) {
                throw IOException("备份解压体积超过 1 GB 上限")
            }

            val metaFile = File(staging, "backup.meta.json")
            val backupMeta = if (metaFile.isFile) {
                runCatching { json.decodeFromString<DshBackupMeta>(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
            } else {
                null
            }

            val dataDir = resolveExtractedDshDataDir(staging)
                ?: throw IllegalArgumentException("备份包内未找到有效的 DSH 数据目录（缺少 dsh-data 或 sessions 目录）")

            sanitizeExtractedTree(dataDir)
            envManager.validateSnapshotCompatibility(dataDir)

            val preImportSnapshotId = if (createSafetySnapshot && envManager.dshStateDir.isDirectory) {
                envManager.createSnapshot("pre-import").getOrNull()?.id
            } else {
                null
            }

            val restoredSessions = envManager.replaceDshStateAtomically(dataDir).getOrThrow()
            DshBackupImportResult(
                restoredSessionCount = restoredSessions,
                backupMeta = backupMeta,
                preImportSnapshotId = preImportSnapshotId,
                filesExtracted = stats.filesExtracted
            )
        } finally {
            runCatching { staging.deleteRecursively() }
        }
    }

    private fun resolveExtractedDshDataDir(staging: File): File? {
        val dshData = File(staging, "dsh-data")
        if (dshData.isDirectory) return dshData
        val dotDsh = File(staging, ".dsh")
        if (dotDsh.isDirectory) return dotDsh
        val hasSessionsOrProfiles = File(staging, "sessions").isDirectory ||
            File(staging, "profiles").isDirectory ||
            File(staging, "attachments").isDirectory
        if (hasSessionsOrProfiles) return staging
        return null
    }

    /** Removes any excluded credential/lock files and out-of-tree symlinks inside an extracted backup. */
    private fun sanitizeExtractedTree(rootDir: File) {
        val canonicalRoot = rootDir.canonicalFile
        fun walk(dir: File, relDir: String) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                val rel = if (relDir.isEmpty()) child.name else "$relDir/${child.name}"
                if (isExcludedFromDshBackup(rel)) {
                    deleteNoFollow(child)
                    continue
                }
                val pathObj = child.toPath()
                if (Files.isSymbolicLink(pathObj)) {
                    val canonicalTarget = runCatching { child.canonicalFile }.getOrNull()
                    val safe = canonicalTarget != null &&
                        (canonicalTarget.path == canonicalRoot.path ||
                            canonicalTarget.path.startsWith(canonicalRoot.path + File.separator))
                    if (!safe) {
                        runCatching { Files.deleteIfExists(pathObj) }
                    }
                    continue
                }
                if (Files.isDirectory(pathObj, LinkOption.NOFOLLOW_LINKS)) {
                    walk(child, rel)
                }
            }
        }
        walk(rootDir, "")
    }

    private fun resolveUploadsDir(defaultCwd: String, extraWorkspaceHostDir: File?): File? {
        val cleanCwd = ContainerFileManager.normalizeContainerPath(defaultCwd.ifBlank { "/root" }) ?: "/root"
        val uploadsContainerPath = "${cleanCwd.trimEnd('/')}/uploads"
        val host = ContainerUploads.containerPathToHost(uploadsContainerPath, envManager.rootfs, extraWorkspaceHostDir)
        // Confine strictly to <rootfs>/root or extraWorkspaceHostDir
        val rootCanonical = runCatching { File(envManager.rootfs, "root").canonicalFile }.getOrNull()
        val wsCanonical = runCatching { extraWorkspaceHostDir?.canonicalFile }.getOrNull()
        val hostCanonical = runCatching { host.canonicalFile }.getOrNull() ?: return null
        val insideRoot = rootCanonical != null &&
            (hostCanonical.path == rootCanonical.path || hostCanonical.path.startsWith(rootCanonical.path + File.separator))
        val insideWs = wsCanonical != null &&
            (hostCanonical.path == wsCanonical.path || hostCanonical.path.startsWith(wsCanonical.path + File.separator))
        return if (insideRoot || insideWs) host else null
    }

    private fun computeCleanablePluginStagingBytes(rootfs: File): Long {
        val root = LocalPluginImporter.stagingRoot(rootfs)
        if (!root.isDirectory) return 0L
        val referenced = LocalPluginImporter.referencedLocalPluginEntryNames(rootfs)
        return root.listFiles()?.sumOf { child ->
            if (child.name in referenced) 0L else computeSizeNoFollow(child)
        } ?: 0L
    }

    private fun countSessions(sessionsDir: File): Int {
        if (!sessionsDir.isDirectory) return 0
        // DSH stores sessions as either top-level `.jsonl` files or `<proj>/<session-id>/session.v*.jsonl*`
        var count = 0
        sessionsDir.listFiles()?.forEach { entry ->
            if (entry.name.startsWith(".")) return@forEach
            if (entry.isFile && entry.name.endsWith(".jsonl")) {
                count++
            } else if (entry.isDirectory) {
                val hasSessionFile = entry.listFiles()?.any { it.isFile && it.name.startsWith("session.") } == true
                if (hasSessionFile) {
                    count++
                } else {
                    count += entry.listFiles()?.count { sub ->
                        !sub.name.startsWith(".") && sub.isDirectory
                    } ?: 0
                }
            }
        }
        return count
    }

    private fun countAndSizeFilesNoFollow(dir: File): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        fun walk(f: File) {
            val p = f.toPath()
            if (Files.isSymbolicLink(p)) return
            if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                f.listFiles()?.forEach { walk(it) }
            } else if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                count++
                bytes += f.length()
            }
        }
        walk(dir)
        return count to bytes
    }

    private fun computeSizeNoFollow(file: File): Long {
        if (!file.exists()) return 0L
        val p = file.toPath()
        if (Files.isSymbolicLink(p)) return 0L
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
            return file.listFiles()?.sumOf { computeSizeNoFollow(it) } ?: 0L
        }
        return if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) file.length() else 0L
    }

    private fun deleteNoFollow(target: File): Boolean {
        val p = target.toPath()
        if (Files.isSymbolicLink(p)) {
            return runCatching { Files.deleteIfExists(p) }.getOrDefault(false)
        }
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
            target.listFiles()?.forEach { child -> deleteNoFollow(child) }
        }
        return runCatching { target.delete() }.getOrDefault(false)
    }

    private class LimitedInputStream(
        delegate: InputStream,
        private val maxBytes: Long
    ) : FilterInputStream(delegate) {
        private var readCount = 0L

        override fun read(): Int {
            val v = super.read()
            if (v >= 0) {
                readCount++
                if (readCount > maxBytes) throw IOException("输入流超过允许的最大字节数 ($maxBytes)")
            }
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                readCount += n
                if (readCount > maxBytes) throw IOException("输入流超过允许的最大字节数 ($maxBytes)")
            }
            return n
        }
    }
}
