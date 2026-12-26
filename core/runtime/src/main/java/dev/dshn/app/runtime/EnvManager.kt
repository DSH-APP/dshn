package dev.dshn.app.runtime

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

@Serializable
data class EnvManifest(
    val schemaVersion: Int = 1,
    val assetBundleHash: String = "",
    val stagedAssetSha256: Map<String, String> = emptyMap(),
    val apkFingerprint: String = "",
    val bundledEnvVersion: String = "",
    val dshVersion: String = "",
    val nodeVersion: String = "",
    val rootfsReady: Boolean = false,
    val lastSyncedEpochMs: Long = 0L,
    val lastSelfTestEpochMs: Long = 0L,
    val lastSelfTestPassed: Boolean = false,
    val pendingSnapshotRestore: String? = null,
    val pendingBackupDir: String? = null
)

@Serializable
data class BundledArchiveSpec(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val assetPath: String,
    val targetSubdir: String = "",
    val stripComponents: Int = 0,
    val sizeBytes: Long = 0L,
    val sha256: String = ""
)

@Serializable
data class BundledSymlinkSpec(
    val linkPath: String,
    val target: String
)

@Serializable
data class BundledEnvManifest(
    val schemaVersion: Int = 1,
    val bundleVersion: String = "",
    val ubuntuVersion: String = "",
    val nodeVersion: String = "",
    val dshVersion: String = "",
    val minFreeSpaceMb: Long = 900L,
    val caCertAssetPath: String = "",
    val archives: List<BundledArchiveSpec> = emptyList(),
    val symlinks: List<BundledSymlinkSpec> = emptyList()
)

data class EnvInstallProgress(
    val inProgress: Boolean = false,
    val stageIndex: Int = 0,
    val stageCount: Int = 0,
    val stageLabelZh: String = "",
    val stageLabelEn: String = "",
    val bytesDone: Long = 0L,
    val totalBytes: Long = 0L,
    val entriesExtracted: Int = 0,
    val error: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDone.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class EnvSnapshotInfo(
    val id: String,
    val createdAtMs: Long,
    val dshVersion: String,
    val sessionCount: Int,
    val path: String
)

@Serializable
data class SelfTestCheck(
    val name: String,
    val passed: Boolean,
    val detail: String
)

@Serializable
data class SelfTestReport(
    val timestampMs: Long,
    val allPassed: Boolean,
    val checks: List<SelfTestCheck>
)

@Serializable
data class DshUpgradeReport(
    val targetVersion: String,
    val previousVersion: String,
    val installedVersion: String,
    val snapshotId: String?,
    val selfTestPassed: Boolean,
    val logTail: String
)

/**
 * Manages Ubuntu/DSH environment lifecycle, atomic asset staging (`opt/dshn/`),
 * transactional `~/.dsh` snapshots & rollback with format checks, DSH upgrades, and container self-tests.
 */
class EnvManager(
    filesDir: File,
    private val assetOpener: ((String) -> ByteArray)? = null,
    private val commandRunner: ((String, Array<String>) -> ContainerLauncher.Result)? = null,
    private val longCommandRunner: ((String, Array<String>, Long) -> ContainerLauncher.Result)? = null,
    private val assetStreamOpener: ((String) -> InputStream)? = null,
    private val posixOps: TarGzExtractor.PosixFsOps = TarGzExtractor.DefaultPosixFsOps,
    private val assetApkSliceOpener: ((String) -> Triple<String, Long, Long>?)? = null,
    private val nativeLibDir: File? = null,
    private val apkFingerprintProvider: () -> String = { "" },
    private val networkDnsSnapshotProvider: () -> NetworkDnsSnapshot = { NetworkDnsSnapshot() },
    private val beforeRootfsReplace: (() -> Unit)? = null
) {
    constructor(context: Context, launcher: ContainerLauncher = ContainerLauncher(context)) : this(
        filesDir = context.filesDir,
        assetOpener = { assetPath -> context.assets.open(assetPath).use { it.readBytes() } },
        commandRunner = { exe, args -> launcher.runCapture(exe, *args, timeoutSec = 25) },
        longCommandRunner = { exe, args, timeoutSec -> launcher.runCapture(exe, *args, timeoutSec = timeoutSec) },
        assetStreamOpener = { assetPath -> context.assets.open(assetPath) },
        assetApkSliceOpener = { assetPath ->
            try {
                val apkPath = context.applicationInfo.sourceDir
                context.assets.openFd(assetPath).use { afd ->
                    Triple(apkPath, afd.startOffset, afd.declaredLength)
                }
            } catch (_: Throwable) {
                null
            }
        },
        nativeLibDir = launcher.nativeLibDir,
        apkFingerprintProvider = {
            try {
                val apk = File(context.applicationInfo.sourceDir)
                if (apk.isFile) "${apk.length()}:${apk.lastModified()}" else ""
            } catch (_: Throwable) {
                ""
            }
        },
        networkDnsSnapshotProvider = { ContainerDnsBridge.readAndroidNetworkDnsSnapshot(context) },
        beforeRootfsReplace = {
            launcher.unmountChrootQuietly()
            launcher.fixChrootOwnershipQuietly()
        }
    )

    private fun openAssetStream(assetPath: String): InputStream? {
        assetStreamOpener?.let { opener ->
            return runCatching { opener(assetPath) }.getOrNull()
        }
        assetOpener?.let { opener ->
            return runCatching { ByteArrayInputStream(opener(assetPath)) }.getOrNull()
        }
        return null
    }

    fun loadBundledManifest(): BundledEnvManifest? {
        val stream = openAssetStream(BUNDLED_ENV_MANIFEST_ASSET) ?: return null
        return runCatching {
            stream.use { s ->
                json.decodeFromString<BundledEnvManifest>(s.readBytes().toString(Charsets.UTF_8))
            }
        }.getOrNull()?.takeIf { it.archives.isNotEmpty() }
    }

    fun hasBundledEnvironment(): Boolean = loadBundledManifest() != null

    /**
     * Transactionally extracts the APK-bundled Ubuntu + Node.js + DSH environment into
     * `files/linux/ubuntu.staging`, verifies SHA-256 of every archive, preserves any existing
     * `root/.dsh` data (`api_key` and sessions), and atomically swaps it into `files/linux/ubuntu`.
     */
    fun installBundledEnvironment(
        onProgress: (EnvInstallProgress) -> Unit = {}
    ): Result<EnvManifest> = runCatching {
        val bundle = loadBundledManifest()
            ?: error("Bundled environment manifest ($BUNDLED_ENV_MANIFEST_ASSET) not found in APK")

        val linuxParent = rootfs.parentFile ?: File(rootFilesDir, "linux")
        linuxParent.mkdirs()

        // Clean stale staging / old backup dirs before checking free space
        val staging = File(linuxParent, "ubuntu.staging")
        if (staging.exists()) staging.deleteRecursively()
        linuxParent.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("ubuntu.old-") }
            ?.forEach { it.deleteRecursively() }

        if (bundle.minFreeSpaceMb > 0L) {
            val availMb = linuxParent.usableSpace / (1024L * 1024L)
            if (availMb in 1 until bundle.minFreeSpaceMb) {
                error("Insufficient storage: ${availMb} MB available, at least ${bundle.minFreeSpaceMb} MB required")
            }
        }

        staging.mkdirs()
        val totalBytes = bundle.archives.sumOf { it.sizeBytes }.coerceAtLeast(1L)
        val totalStages = bundle.archives.size + 1
        var completedArchiveBytes = 0L
        var totalEntries = 0

        try {
            bundle.archives.forEachIndexed { idx, archive ->
                onProgress(
                    EnvInstallProgress(
                        inProgress = true,
                        stageIndex = idx + 1,
                        stageCount = totalStages,
                        stageLabelZh = archive.labelZh,
                        stageLabelEn = archive.labelEn,
                        bytesDone = completedArchiveBytes,
                        totalBytes = totalBytes,
                        entriesExtracted = totalEntries
                    )
                )

                val targetDir = if (archive.targetSubdir.isBlank()) staging else File(staging, archive.targetSubdir)
                targetDir.mkdirs()

                val progressReporter: (Long, Int) -> Unit = { archiveBytes, archiveEntries ->
                    val curDone = (completedArchiveBytes + archiveBytes).coerceAtMost(totalBytes)
                    onProgress(
                        EnvInstallProgress(
                            inProgress = true,
                            stageIndex = idx + 1,
                            stageCount = totalStages,
                            stageLabelZh = archive.labelZh,
                            stageLabelEn = archive.labelEn,
                            bytesDone = curDone,
                            totalBytes = totalBytes,
                            entriesExtracted = totalEntries + archiveEntries
                        )
                    )
                }

                val isZstd = archive.assetPath.endsWith(".zst", ignoreCase = true) ||
                    archive.assetPath.endsWith(".zst.bin", ignoreCase = true)
                val apkSlice = if (DshnNativeCore.isAvailable) assetApkSliceOpener?.invoke(archive.assetPath) else null
                val stats = if (apkSlice != null) {
                    val (apkPath, startOffset, declaredLen) = apkSlice
                    val nativeJson = DshnNativeCore.extractTarFile(
                        archivePath = apkPath,
                        offsetBytes = startOffset,
                        lengthBytes = declaredLen,
                        destDir = targetDir.absolutePath,
                        stripComponents = archive.stripComponents,
                        expectedSha256 = archive.sha256.ifBlank { null },
                        isZstd = isZstd,
                        callback = object : DshnNativeCore.ExtractProgressCallback {
                            override fun onProgress(compressedBytesRead: Long, entriesExtracted: Int) {
                                progressReporter(compressedBytesRead, entriesExtracted)
                            }
                        }
                    )
                    val obj = json.parseToJsonElement(nativeJson).jsonObject
                    TarGzExtractor.ExtractStats(
                        entriesExtracted = obj["entries"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                        filesExtracted = obj["files"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                        symlinksCreated = obj["symlinks"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                        hardlinksCopied = obj["hardlinks"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                        compressedBytesRead = obj["bytes"]?.jsonPrimitive?.content?.toLongOrNull() ?: declaredLen,
                        sha256Hex = obj["sha256"]?.jsonPrimitive?.content.orEmpty()
                    )
                } else {
                    val stream = openAssetStream(archive.assetPath)
                        ?: error("Missing bundled archive asset: ${archive.assetPath}")
                    TarGzExtractor.extract(
                        gzipStream = stream,
                        destDir = targetDir,
                        stripComponents = archive.stripComponents,
                        expectedSha256 = archive.sha256.ifBlank { null },
                        posixOps = posixOps,
                        onProgress = progressReporter
                    )
                }
                completedArchiveBytes += if (archive.sizeBytes > 0L) archive.sizeBytes else stats.compressedBytesRead
                totalEntries += stats.entriesExtracted
            }

            // Finalize stage: symlinks, CA certs, DNS, shell profile, mountpoints, preserve ~/.dsh
            onProgress(
                EnvInstallProgress(
                    inProgress = true,
                    stageIndex = totalStages,
                    stageCount = totalStages,
                    stageLabelZh = "校验并配置容器环境",
                    stageLabelEn = "Verifying and configuring container",
                    bytesDone = totalBytes,
                    totalBytes = totalBytes,
                    entriesExtracted = totalEntries
                )
            )

            for (link in bundle.symlinks) {
                val linkFile = File(staging, link.linkPath)
                linkFile.parentFile?.mkdirs()
                posixOps.symlink(link.target, linkFile)
            }

            val dshBinEntry = File(staging, "opt/node24/lib/node_modules/@deepseek-ai/dsh/lib/bin.js")
            if (dshBinEntry.exists()) {
                posixOps.chmod(dshBinEntry, 0x1ED) // 0755
            }
            for (pnpmBinRel in listOf(
                "opt/node24/lib/node_modules/pnpm/bin/pnpm.cjs",
                "opt/node24/lib/node_modules/pnpm/bin/pnpx.cjs"
            )) {
                val f = File(staging, pnpmBinRel)
                if (f.exists()) {
                    posixOps.chmod(f, 0x1ED) // 0755
                }
            }

            // Install Mozilla CA bundle if bundled and not already present
            if (bundle.caCertAssetPath.isNotBlank()) {
                val caTarget = File(staging, "etc/ssl/certs/ca-certificates.crt")
                if (!caTarget.exists()) {
                    openAssetStream(bundle.caCertAssetPath)?.use { caIn ->
                        writeFsyncAtomic(caTarget, caIn.readBytes())
                        posixOps.chmod(caTarget, 0x1A4) // 0644
                    }
                }
            }

            // Standard mountpoints & runtime directories
            listOf("run/dshn-bridge", "mnt/workspace", ".l2s", "root/.dsh", "tmp").forEach { rel ->
                val d = File(staging, rel).apply { mkdirs() }
                posixOps.chmod(d, if (rel == "tmp") 0x1FF else 0x1ED)
            }

            // Configure container DNS, /etc/hosts and default PATH / SSL_CERT_FILE / NODE_OPTIONS for interactive shells
            val stagedResolv = File(staging, "etc/resolv.conf")
            val resolvContent = ContainerDnsConfig.buildResolvConf(runCatching { networkDnsSnapshotProvider() }.getOrElse { NetworkDnsSnapshot() })
            writeFsyncAtomic(stagedResolv, resolvContent.toByteArray(Charsets.UTF_8))
            posixOps.chmod(stagedResolv, 0x1A4) // 0644
            val stagedHosts = File(staging, "etc/hosts")
            ContainerDnsConfig.ensureHostsFile(stagedHosts)
            posixOps.chmod(stagedHosts, 0x1A4) // 0644
            ensureContainerProfile(File(staging, "root/.bashrc"))
            ensureContainerProfile(File(staging, "root/.profile"))

            // Verify critical runtime binaries exist inside staging before committing
            val hasShell = File(staging, "bin/sh").exists() || File(staging, "usr/bin/sh").exists()
            check(hasShell) { "Staged rootfs missing /bin/sh" }
            check(File(staging, "opt/node24/bin/node").exists()) { "Staged rootfs missing /opt/node24/bin/node" }
            check(File(staging, "opt/node24/lib/node_modules/@deepseek-ai/dsh/package.json").exists()) {
                "Staged rootfs missing @deepseek-ai/dsh"
            }

            // Preserve existing user ~/.dsh state (sessions + api_key + credentials + providers patch)
            if (dshStateDir.exists() && dshStateDir.isDirectory) {
                val stagedDsh = File(staging, "root/.dsh")
                copyDirectoryPreservingAll(dshStateDir, stagedDsh)
                for (secretName in listOf("api_key", ".credentials.yaml", "dshn-providers.patch.yml")) {
                    val stagedSecret = File(stagedDsh, secretName)
                    if (stagedSecret.exists()) {
                        posixOps.chmod(stagedSecret, 0x180) // 0600
                    }
                }
            }

            // Ensure any active chroot bind mounts are cleanly detached before swapping rootfs.
            beforeRootfsReplace?.invoke()

            // Atomic directory swap with rollback if moving staging into place fails
            val backupOld = File(linuxParent, "ubuntu.old-${System.currentTimeMillis()}")
            val hadExisting = rootfs.exists()
            if (hadExisting) {
                check(rootfs.renameTo(backupOld)) { "Failed to move existing rootfs aside for upgrade" }
            }
            if (!staging.renameTo(rootfs)) {
                if (hadExisting && backupOld.exists()) backupOld.renameTo(rootfs)
                error("Failed to commit staged rootfs into ${rootfs.absolutePath}")
            }
            if (backupOld.exists()) {
                // Preserve all user files and folders under /root (e.g. uploads/, *.html, projects,
                // dotfiles) across bundled runtime upgrades and repairs via same-FS move.
                runCatching {
                    migrateUserRootHomeEntries(
                        oldRootHome = File(backupOld, "root"),
                        newRootHome = File(rootfs, "root")
                    )
                }
                backupOld.deleteRecursively()
            }

            val synced = ensureRuntimeAssets(force = true).copy(
                bundledEnvVersion = bundle.bundleVersion,
                nodeVersion = readNodePackageVersion().ifEmpty { bundle.nodeVersion },
                dshVersion = readDshPackageVersion().ifEmpty { bundle.dshVersion }
            )
            saveManifest(synced)
            synced
        } catch (t: Throwable) {
            staging.deleteRecursively()
            throw t
        }
    }

    private fun ensureContainerProfile(profileFile: File) {
        val marker = "# DSHN bundled runtime PATH"
        val legacyNodeOptLine = "if [ -f /opt/dshn/dshn-dns-preload.cjs ]; then export NODE_OPTIONS=\"--require=/opt/dshn/dshn-dns-preload.cjs \${NODE_OPTIONS:-}\"; fi"
        val idempotentNodeOptLine = "if [ -f /opt/dshn/dshn-dns-preload.cjs ]; then case \" \${NODE_OPTIONS:-} \" in *\"--require=/opt/dshn/dshn-dns-preload.cjs\"*) ;; *) export NODE_OPTIONS=\"--require=/opt/dshn/dshn-dns-preload.cjs \${NODE_OPTIONS:-}\" ;; esac; fi"
        val existing = if (profileFile.exists()) runCatching { profileFile.readText(Charsets.UTF_8) }.getOrDefault("") else ""
        if (existing.contains(marker)) {
            if (existing.contains(legacyNodeOptLine)) {
                val fixed = existing.replace(legacyNodeOptLine, idempotentNodeOptLine)
                writeFsyncAtomic(profileFile, fixed.toByteArray(Charsets.UTF_8))
            }
            return
        }
        val block = buildString {
            if (existing.isNotEmpty() && !existing.endsWith("\n")) append("\n")
            append("\n$marker\n")
            append("export PATH=\"/opt/node24/bin:\$PATH\"\n")
            append("if [ -f /etc/ssl/certs/ca-certificates.crt ]; then export SSL_CERT_FILE=\"/etc/ssl/certs/ca-certificates.crt\"; fi\n")
            append("$idempotentNodeOptLine\n")
        }
        writeFsyncAtomic(profileFile, (existing + block).toByteArray(Charsets.UTF_8))
    }

    private fun copyDirectoryPreservingAll(src: File, dst: File) {
        if (!src.exists()) return
        dst.mkdirs()
        val children = src.listFiles() ?: return
        for (child in children) {
            if (child.name.endsWith(".lock") || child.name.endsWith(".sock")) continue
            val target = File(dst, child.name)
            val childPath = child.toPath()
            if (java.nio.file.Files.isSymbolicLink(childPath)) {
                val linkTarget = runCatching { java.nio.file.Files.readSymbolicLink(childPath).toString() }.getOrNull()
                if (linkTarget != null) {
                    runCatching { posixOps.symlink(linkTarget, target) }
                }
                continue
            }
            if (java.nio.file.Files.isDirectory(childPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                copyDirectoryPreservingAll(child, target)
            } else if (java.nio.file.Files.isRegularFile(childPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                child.inputStream().use { input ->
                    FileOutputStream(target).use { out ->
                        input.copyTo(out)
                        out.fd.sync()
                    }
                }
            }
        }
    }

    /**
     * Migrates user-created files and directories from [oldRootHome] into [newRootHome] after a
     * bundled runtime upgrade/repair swap. Uses O(1) same-filesystem `renameTo` when possible,
     * skips `.dsh` (already preserved transactionally), `.dsh.bak-*` / `.dsh.restore-*`, system
     * shell profiles (`.bashrc` / `.profile`), and Node's regenerable `.cache/dshn-v8`.
     */
    internal fun migrateUserRootHomeEntries(oldRootHome: File, newRootHome: File) {
        if (!oldRootHome.exists() || !oldRootHome.isDirectory) return
        newRootHome.mkdirs()
        val children = oldRootHome.listFiles() ?: return
        for (child in children) {
            val name = child.name
            if (name == ".dsh" ||
                name == ".bashrc" ||
                name == ".profile" ||
                name.startsWith(".dsh.bak-") ||
                name.startsWith(".dsh.restore-")
            ) {
                continue
            }
            if (name == ".cache" && child.isDirectory && !java.nio.file.Files.isSymbolicLink(child.toPath())) {
                val newCache = File(newRootHome, ".cache").apply { mkdirs() }
                child.listFiles()?.forEach { cacheEntry ->
                    if (cacheEntry.name != "dshn-v8") {
                        moveOrMergeEntry(cacheEntry, File(newCache, cacheEntry.name))
                    }
                }
                continue
            }
            moveOrMergeEntry(child, File(newRootHome, name))
        }
    }

    private fun moveOrMergeEntry(src: File, dst: File) {
        val srcPath = src.toPath()
        if (!dst.exists() && !java.nio.file.Files.isSymbolicLink(dst.toPath())) {
            dst.parentFile?.mkdirs()
            if (src.renameTo(dst)) return
        }
        if (java.nio.file.Files.isSymbolicLink(srcPath)) {
            if (!dst.exists() && !java.nio.file.Files.isSymbolicLink(dst.toPath())) {
                val linkTarget = runCatching { java.nio.file.Files.readSymbolicLink(srcPath).toString() }.getOrNull()
                if (linkTarget != null) {
                    runCatching { posixOps.symlink(linkTarget, dst) }
                }
            }
            return
        }
        if (java.nio.file.Files.isDirectory(srcPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            dst.mkdirs()
            src.listFiles()?.forEach { nested ->
                moveOrMergeEntry(nested, File(dst, nested.name))
            }
        } else if (java.nio.file.Files.isRegularFile(srcPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            if (!dst.exists()) {
                dst.parentFile?.mkdirs()
                runCatching {
                    src.inputStream().use { input ->
                        FileOutputStream(dst).use { out ->
                            input.copyTo(out)
                            out.fd.sync()
                        }
                    }
                }
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val rootFilesDir = File(filesDir.absolutePath.replaceFirst("/data/user/0/", "/data/data/"))
    val appFilesDir: File get() = rootFilesDir
    val rootfs: File = File(rootFilesDir, "linux/ubuntu")
    val envDir: File = File(rootFilesDir, "env")
    val snapshotsDir: File = File(envDir, "snapshots")
    private val manifestFile = File(envDir, "env-manifest.json")
    val dshStateDir: File = File(rootfs, "root/.dsh")

    @Volatile
    private var envInitialized: Boolean = false

    @Volatile
    private var cachedHasBundledPnpm: Boolean? = null

    private fun ensureEnvInitialized() {
        if (envInitialized) return
        synchronized(this) {
            if (envInitialized) return
            envDir.mkdirs()
            snapshotsDir.mkdirs()
            envInitialized = true
            recoverInterruptedTransaction()
        }
    }

    fun loadManifest(): EnvManifest {
        ensureEnvInitialized()
        if (!manifestFile.exists()) return EnvManifest(rootfsReady = isRootfsReady())
        return runCatching {
            json.decodeFromString<EnvManifest>(manifestFile.readText(Charsets.UTF_8))
        }.getOrDefault(EnvManifest(rootfsReady = isRootfsReady()))
    }

    fun isRootfsReady(): Boolean = File(rootfs, "bin/sh").exists() && File(rootfs, "opt/node24/bin/node").exists()

    fun isBundledPnpmReady(): Boolean {
        val pnpmCjs = File(rootfs, "opt/node24/lib/node_modules/pnpm/bin/pnpm.cjs")
        val pnpmLink = File(rootfs, "opt/node24/bin/pnpm")
        return pnpmCjs.isFile && pnpmLink.exists()
    }

    /**
     * Extracts the APK-bundled offline `pnpm` tarball into `/opt/node24/lib/node_modules/pnpm`
     * and wires `/opt/node24/bin/pnpm` + `/opt/node24/bin/pnpx` symlinks without requiring network.
     *
     * Returns `Result.success(true)` when pnpm is ready (already present or extracted from APK),
     * or `Result.success(false)` if this APK was built without bundled env assets.
     */
    fun ensureBundledPnpmInstalled(force: Boolean = false): Result<Boolean> = runCatching {
        ensureEnvInitialized()
        if (!isRootfsReady()) return@runCatching false

        val pnpmEntry = File(rootfs, "opt/node24/lib/node_modules/pnpm/bin/pnpm.cjs")
        val pnpxEntry = File(rootfs, "opt/node24/lib/node_modules/pnpm/bin/pnpx.cjs")
        val pnpmLink = File(rootfs, "opt/node24/bin/pnpm")
        val pnpxLink = File(rootfs, "opt/node24/bin/pnpx")

        if (!force && pnpmEntry.isFile) {
            posixOps.chmod(pnpmEntry, 0x1ED)
            if (pnpxEntry.isFile) posixOps.chmod(pnpxEntry, 0x1ED)
            if (!pnpmLink.exists()) {
                pnpmLink.parentFile?.mkdirs()
                posixOps.symlink("../lib/node_modules/pnpm/bin/pnpm.cjs", pnpmLink)
            }
            if (!pnpxLink.exists() && pnpxEntry.isFile) {
                pnpxLink.parentFile?.mkdirs()
                posixOps.symlink("../lib/node_modules/pnpm/bin/pnpx.cjs", pnpxLink)
            }
            if (pnpmLink.exists()) return@runCatching true
        }

        val bundle = loadBundledManifest() ?: return@runCatching false
        val pnpmArchive = bundle.archives.firstOrNull { it.id == "pnpm" } ?: return@runCatching false
        val nodeModulesDir = File(rootfs, "opt/node24/lib/node_modules").apply { mkdirs() }
        val targetDir = File(rootfs, pnpmArchive.targetSubdir.ifBlank { "opt/node24/lib/node_modules/pnpm" })
        val stagingDir = File(nodeModulesDir, ".pnpm.staging-${System.currentTimeMillis()}")
        stagingDir.mkdirs()

        try {
            val isZstd = pnpmArchive.assetPath.endsWith(".zst", ignoreCase = true) ||
                pnpmArchive.assetPath.endsWith(".zst.bin", ignoreCase = true)
            val apkSlice = if (DshnNativeCore.isAvailable) assetApkSliceOpener?.invoke(pnpmArchive.assetPath) else null
            if (apkSlice != null) {
                val (apkPath, startOffset, declaredLen) = apkSlice
                DshnNativeCore.extractTarFile(
                    archivePath = apkPath,
                    offsetBytes = startOffset,
                    lengthBytes = declaredLen,
                    destDir = stagingDir.absolutePath,
                    stripComponents = pnpmArchive.stripComponents,
                    expectedSha256 = pnpmArchive.sha256.ifBlank { null },
                    isZstd = isZstd,
                    callback = null
                )
            } else {
                val stream = openAssetStream(pnpmArchive.assetPath) ?: return@runCatching false
                TarGzExtractor.extract(
                    gzipStream = stream,
                    destDir = stagingDir,
                    stripComponents = pnpmArchive.stripComponents,
                    expectedSha256 = pnpmArchive.sha256.ifBlank { null },
                    posixOps = posixOps
                )
            }

            val stagedPnpmCjs = File(stagingDir, "bin/pnpm.cjs")
            check(stagedPnpmCjs.isFile) { "Bundled pnpm archive missing bin/pnpm.cjs" }
            posixOps.chmod(stagedPnpmCjs, 0x1ED)
            val stagedPnpxCjs = File(stagingDir, "bin/pnpx.cjs")
            if (stagedPnpxCjs.isFile) posixOps.chmod(stagedPnpxCjs, 0x1ED)

            val backupDir = File(nodeModulesDir, ".pnpm.old-${System.currentTimeMillis()}")
            val hadExisting = targetDir.exists()
            if (hadExisting) {
                check(targetDir.renameTo(backupDir)) { "Failed to rotate old pnpm directory" }
            }
            if (!stagingDir.renameTo(targetDir)) {
                if (hadExisting && backupDir.exists()) backupDir.renameTo(targetDir)
                error("Failed to install staged pnpm directory")
            }
            if (backupDir.exists()) backupDir.deleteRecursively()

            val pnpmSymlinks = bundle.symlinks.filter { it.linkPath.endsWith("/pnpm") || it.linkPath.endsWith("/pnpx") }
                .ifEmpty {
                    listOf(
                        BundledSymlinkSpec("opt/node24/bin/pnpm", "../lib/node_modules/pnpm/bin/pnpm.cjs"),
                        BundledSymlinkSpec("opt/node24/bin/pnpx", "../lib/node_modules/pnpm/bin/pnpx.cjs")
                    )
                }
            for (link in pnpmSymlinks) {
                val lf = File(rootfs, link.linkPath)
                lf.parentFile?.mkdirs()
                if (lf.exists()) lf.delete()
                posixOps.symlink(link.target, lf)
            }
            isBundledPnpmReady()
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            throw t
        }
    }

    fun ensureRuntimeAssets(force: Boolean = false): EnvManifest {
        ensureEnvInitialized()
        val current = loadManifest()
        if (!isRootfsReady()) {
            val updated = current.copy(rootfsReady = false)
            if (current.rootfsReady || !manifestFile.exists()) saveManifest(updated)
            return updated
        }

        val optDshn = File(rootfs, "opt/dshn").apply { mkdirs() }
        val opener = assetOpener
        val apkStamp = runCatching { apkFingerprintProvider() }.getOrDefault("")
        val nativeRelaySrc = nativeLibDir?.let { File(it, "libdshn_mcp_relay.so") }
        val pnpmReadyNow = isBundledPnpmReady()
        val needsBundledPnpmCheck = !pnpmReadyNow && hasBundledPnpmArchive()
        // Fast path on steady cold boots: when the APK fingerprint matches the persisted manifest,
        // bundled pnpm is already wired, and every staged /opt/dshn file matches its recorded
        // SHA-256 (self-healing any in-container edits to bridge scripts), skip APK re-reads.
        if (!force &&
            !needsBundledPnpmCheck &&
            apkStamp.isNotEmpty() &&
            current.rootfsReady &&
            current.assetBundleHash.isNotEmpty() &&
            current.apkFingerprint == apkStamp &&
            current.dshVersion.isNotEmpty() &&
            current.nodeVersion.isNotEmpty() &&
            manifestFile.exists() &&
            hasAllStagedAssetsOnDisk(optDshn, opener != null, nativeRelaySrc, current.stagedAssetSha256)
        ) {
            return current
        }

        if (needsBundledPnpmCheck) {
            runCatching { ensureBundledPnpmInstalled() }
        }

        val digest = MessageDigest.getInstance("SHA-256")
        val recordedHashes = LinkedHashMap<String, String>()
        var anyFileChanged = false
        if (opener != null) {
            for ((assetName, executable) in BUNDLED_ASSETS) {
                val rawBytes = opener("dshn/$assetName")
                val bytes = if (assetName == BRIDGE_PATCH_ASSET_NAME) {
                    filterBridgePatchEntries(rawBytes.toString(Charsets.UTF_8)) { containerPath ->
                        File(rootfs, containerPath.removePrefix("/")).exists()
                    }.toByteArray(Charsets.UTF_8)
                } else {
                    rawBytes
                }
                digest.update(assetName.toByteArray(Charsets.UTF_8))
                digest.update(bytes)
                recordedHashes[assetName] = sha256Hex(bytes)
                val target = File(optDshn, assetName)
                if (!target.exists() || target.length() != bytes.size.toLong() || !target.readBytes().contentEquals(bytes)) {
                    writeFsyncAtomic(target, bytes)
                    anyFileChanged = true
                }
                if (executable) {
                    target.setExecutable(true, false)
                    target.setReadable(true, false)
                } else {
                    target.setExecutable(false, false)
                    target.setReadable(true, false)
                }
            }
        }
        // Stage static Rust MCP UDS relay binary inside container opt/dshn/ if bundled in jniLibs
        if (nativeRelaySrc != null && nativeRelaySrc.isFile) {
            val nativeRelayDst = File(optDshn, "dshn-mcp-relay")
            val srcBytes = nativeRelaySrc.readBytes()
            if (!nativeRelayDst.exists() || nativeRelayDst.length() != srcBytes.size.toLong() || !nativeRelayDst.readBytes().contentEquals(srcBytes)) {
                writeFsyncAtomic(nativeRelayDst, srcBytes)
                anyFileChanged = true
            }
            nativeRelayDst.setExecutable(true, false)
            nativeRelayDst.setReadable(true, false)
            digest.update("dshn-mcp-relay".toByteArray(Charsets.UTF_8))
            digest.update(srcBytes)
            recordedHashes["dshn-mcp-relay"] = sha256Hex(srcBytes)
        }

        ensureResolvConf()
        val migratedCreds = migrateLegacyCredentialsYaml(rootfs)
        val patchedDsh = applyDshProfileResolutionOptimization(rootfs)
        val bundleHash = digest.digest().joinToString("") { "%02x".format(it) }
        val dshPkgVer = readDshPackageVersion()
        val nodePkgVer = readNodePackageVersion()
        val nextDshVer = dshPkgVer.ifEmpty { current.dshVersion }
        val nextNodeVer = nodePkgVer.ifEmpty { current.nodeVersion }
        val unchanged = current.rootfsReady &&
            current.assetBundleHash == bundleHash &&
            current.stagedAssetSha256 == recordedHashes &&
            current.apkFingerprint == apkStamp &&
            current.dshVersion == nextDshVer &&
            current.nodeVersion == nextNodeVer &&
            !anyFileChanged &&
            !patchedDsh &&
            !migratedCreds &&
            manifestFile.exists()
        if (unchanged) {
            return current
        }
        val updated = current.copy(
            assetBundleHash = bundleHash,
            stagedAssetSha256 = recordedHashes,
            apkFingerprint = apkStamp,
            dshVersion = nextDshVer,
            nodeVersion = nextNodeVer,
            rootfsReady = true,
            lastSyncedEpochMs = System.currentTimeMillis()
        )
        saveManifest(updated)
        return updated
    }

    private fun hasBundledPnpmArchive(): Boolean {
        cachedHasBundledPnpm?.let { return it }
        val result = loadBundledManifest()?.archives?.any { it.id == "pnpm" } == true
        cachedHasBundledPnpm = result
        return result
    }

    private fun hasAllStagedAssetsOnDisk(
        optDshn: File,
        hasBundledAssets: Boolean,
        nativeRelaySrc: File?,
        expectedHashes: Map<String, String>
    ): Boolean {
        if (hasBundledAssets) {
            for ((assetName, _) in BUNDLED_ASSETS) {
                val f = File(optDshn, assetName)
                if (!f.isFile || f.length() <= 0L) return false
                val expected = expectedHashes[assetName]
                if (expected.isNullOrEmpty()) return false
                val actual = runCatching { sha256Hex(f.readBytes()) }.getOrNull() ?: return false
                if (actual != expected) return false
            }
        }
        if (nativeRelaySrc != null && nativeRelaySrc.isFile) {
            val relay = File(optDshn, "dshn-mcp-relay")
            if (!relay.isFile || relay.length() != nativeRelaySrc.length()) return false
            val expected = expectedHashes["dshn-mcp-relay"]
            if (expected.isNullOrEmpty()) return false
            val actual = runCatching { sha256Hex(relay.readBytes()) }.getOrNull() ?: return false
            if (actual != expected) return false
        }
        val resolv = File(rootfs, "etc/resolv.conf")
        if (!resolv.isFile || resolv.length() <= 0L) return false
        val hosts = File(rootfs, "etc/hosts")
        if (!hosts.isFile || hosts.length() <= 0L) return false
        return true
    }

    private fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    /**
     * Migrates pre-release flat `/root/.dsh/.credentials.yaml` (and terminal `/root/.dsh-terminal/.credentials.yaml`)
     * to DSH 0.2.2-rc.5+ `version: 1` + `refs:` schema so `credentials` / `authorization` / `deepseek-account`
     * services activate cleanly without warnings.
     */
    internal fun migrateLegacyCredentialsYaml(targetRootfs: File): Boolean {
        var anyMigrated = false
        for (rel in listOf("root/.dsh/.credentials.yaml", "root/.dsh-terminal/.credentials.yaml")) {
            val credFile = File(targetRootfs, rel)
            if (!credFile.isFile) continue
            val raw = runCatching { credFile.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            val migrated = migrateLegacyCredentialsYamlText(raw) ?: continue
            writeFsyncAtomic(credFile, migrated.toByteArray(Charsets.UTF_8))
            credFile.setReadable(false, false); credFile.setReadable(true, true)
            credFile.setWritable(false, false); credFile.setWritable(true, true)
            credFile.setExecutable(false, false)
            anyMigrated = true
        }
        return anyMigrated
    }

    /**
     * Applies the MIT-licensed DSH Sugar `profile-resolution` startup optimization to
     * `@deepseek-ai/dsh-app-boot` (`index.js` and `profile-resolution-bootstrap.js`).
     * Eliminates ~46% of redundant `lstat`/`realpathSync` calls across installed packages on boot.
     * Safe and idempotent: leaves files untouched if already patched or if upstream layout differs.
     */
    internal fun applyDshProfileResolutionOptimization(targetRootfs: File): Boolean {
        val candidates = listOf(
            "opt/node24/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-app-boot/lib/index.js",
            "opt/node24/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-app-boot/lib/worker/profile-resolution-bootstrap.js",
            "opt/node24/lib/node_modules/@deepseek-ai/dsh-app-boot/lib/index.js",
            "opt/node24/lib/node_modules/@deepseek-ai/dsh-app-boot/lib/worker/profile-resolution-bootstrap.js"
        )
        var modifiedAny = false
        for (rel in candidates) {
            val file = File(targetRootfs, rel)
            if (!file.isFile) continue
            val original = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            if (original.contains(PROFILE_RES_OPT_MARKER)) continue
            val patched = patchDshBootResolutionSource(original) ?: continue
            writeFsyncAtomic(file, patched.toByteArray(Charsets.UTF_8))
            modifiedAny = true
        }
        return modifiedAny
    }

    fun readNodePackageVersion(): String {
        val nodeLink = File(rootfs, "opt/node24")
        if (!nodeLink.exists()) return ""
        val canonicalName = runCatching { nodeLink.canonicalFile.name }.getOrDefault("")
        Regex("""v\d+\.\d+\.\d+""").find(canonicalName)?.value?.let { return it }
        val header = File(rootfs, "opt/node24/include/node/node_version.h")
        if (header.exists()) {
            val text = runCatching { header.readText(Charsets.UTF_8) }.getOrDefault("")
            val maj = Regex("""NODE_MAJOR_VERSION\s+(\d+)""").find(text)?.groupValues?.get(1)
            val min = Regex("""NODE_MINOR_VERSION\s+(\d+)""").find(text)?.groupValues?.get(1)
            val pat = Regex("""NODE_PATCH_VERSION\s+(\d+)""").find(text)?.groupValues?.get(1)
            if (maj != null && min != null && pat != null) return "v$maj.$min.$pat"
        }
        return ""
    }

    fun readDshPackageVersion(): String {
        val pkg = File(rootfs, "opt/node24/lib/node_modules/@deepseek-ai/dsh/package.json")
        if (!pkg.exists()) return ""
        return runCatching {
            json.parseToJsonElement(pkg.readText(Charsets.UTF_8)).jsonObject["version"]?.jsonPrimitive?.content.orEmpty()
        }.getOrDefault("")
    }

    fun createSnapshot(label: String = "manual"): Result<EnvSnapshotInfo> = runCatching {
        ensureEnvInitialized()
        recoverInterruptedTransaction()
        if (!dshStateDir.exists()) dshStateDir.mkdirs()

        val ts = System.currentTimeMillis()
        val cleanLabel = label.replace(Regex("""[^A-Za-z0-9_-]"""), "_").take(24).ifEmpty { "snap" }
        val id = "${ts}_$cleanLabel"
        val staging = File(snapshotsDir, "$id.staging")
        val finalDir = File(snapshotsDir, id)
        if (staging.exists()) staging.deleteRecursively()
        staging.mkdirs()

        val dataCopy = File(staging, "dsh-data")
        copyDirectoryExcludingSecrets(dshStateDir, dataCopy)

        val sessionsDir = File(dataCopy, "sessions")
        val sessionCount = sessionsDir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
        val meta = EnvSnapshotInfo(
            id = id,
            createdAtMs = ts,
            dshVersion = readDshPackageVersion(),
            sessionCount = sessionCount,
            path = finalDir.absolutePath
        )
        writeFsyncAtomic(File(staging, "snapshot.meta.json"), json.encodeToString(meta).toByteArray(Charsets.UTF_8))
        check(staging.renameTo(finalDir)) { "Failed to commit snapshot directory $id" }
        meta
    }

    fun listSnapshots(): List<EnvSnapshotInfo> {
        ensureEnvInitialized()
        val dirs = snapshotsDir.listFiles() ?: return emptyList()
        return dirs.mapNotNull { dir ->
            if (!dir.isDirectory || dir.name.endsWith(".staging")) return@mapNotNull null
            val metaFile = File(dir, "snapshot.meta.json")
            if (!metaFile.exists()) return@mapNotNull null
            runCatching {
                json.decodeFromString<EnvSnapshotInfo>(metaFile.readText(Charsets.UTF_8)).copy(path = dir.absolutePath)
            }.getOrNull()
        }.sortedByDescending { it.createdAtMs }
    }

    /**
     * Transactional snapshot restore with pre-swap compatibility verification (`session.vN` check)
     * and two-phase rename + crash recovery journal in env-manifest.json.
     */
    fun restoreSnapshot(snapshotId: String): Result<EnvSnapshotInfo> = runCatching {
        ensureEnvInitialized()
        recoverInterruptedTransaction()
        requireSafeSnapshotId(snapshotId)
        val snapDir = File(snapshotsDir, snapshotId)
        val snapData = File(snapDir, "dsh-data")
        require(snapData.exists() && snapData.isDirectory) { "Snapshot not found: $snapshotId" }

        val meta = json.decodeFromString<EnvSnapshotInfo>(File(snapDir, "snapshot.meta.json").readText(Charsets.UTF_8))
        replaceDshStateAtomically(snapData).getOrThrow()
        meta
    }

    /**
     * Replaces live `/root/.dsh` with [sourceDataDir] using pre-swap compatibility verification,
     * credential preservation (`api_key`, `.credentials.yaml`, `dshn-providers.patch.yml`), and a
     * two-phase rename backed by `env-manifest.json`'s crash-recovery journal.
     *
     * Returns the count of top-level session entries in the restored directory.
     */
    fun replaceDshStateAtomically(sourceDataDir: File): Result<Int> = runCatching {
        ensureEnvInitialized()
        recoverInterruptedTransaction()
        require(sourceDataDir.exists() && sourceDataDir.isDirectory) {
            "Source data directory does not exist: ${sourceDataDir.absolutePath}"
        }
        validateSnapshotCompatibility(sourceDataDir)

        // Preserve existing api_key, .credentials.yaml, and dshn-providers.patch.yml on live root/.dsh during restore
        val preservedSecretFiles = listOf("api_key", ".credentials.yaml", "dshn-providers.patch.yml")
            .mapNotNull { name ->
                val f = File(dshStateDir, name)
                if (f.exists() && f.isFile) name to f.readBytes() else null
            }

        val stagedRestore = File(rootfs, "root/.dsh.restore-${System.currentTimeMillis()}")
        val backupDir = File(rootfs, "root/.dsh.bak-${System.currentTimeMillis()}")
        if (stagedRestore.exists()) stagedRestore.deleteRecursively()
        copyDirectoryExcludingSecrets(sourceDataDir, stagedRestore)
        for ((name, bytes) in preservedSecretFiles) {
            val restored = File(stagedRestore, name)
            writeFsyncAtomic(restored, bytes)
            restored.setReadable(false, false); restored.setReadable(true, true)
            restored.setWritable(false, false); restored.setWritable(true, true)
        }

        val currentManifest = loadManifest()
        saveManifest(
            currentManifest.copy(
                pendingSnapshotRestore = stagedRestore.absolutePath,
                pendingBackupDir = backupDir.absolutePath
            )
        )

        if (dshStateDir.exists()) {
            check(dshStateDir.renameTo(backupDir)) { "Failed to move live .dsh to backup" }
        }
        if (!stagedRestore.renameTo(dshStateDir)) {
            if (backupDir.exists()) backupDir.renameTo(dshStateDir)
            saveManifest(currentManifest.copy(pendingSnapshotRestore = null, pendingBackupDir = null))
            error("Failed to swap restored .dsh into place; rolled back")
        }
        backupDir.deleteRecursively()
        saveManifest(currentManifest.copy(pendingSnapshotRestore = null, pendingBackupDir = null))
        val sessionsDir = File(dshStateDir, "sessions")
        sessionsDir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
    }

    /** Deletes a single stored snapshot directory and returns freed bytes. */
    fun deleteSnapshot(snapshotId: String): Result<Long> = runCatching {
        ensureEnvInitialized()
        requireSafeSnapshotId(snapshotId)
        val snapDir = File(snapshotsDir, snapshotId)
        require(snapDir.exists() && snapDir.isDirectory) { "Snapshot not found: $snapshotId" }
        val canonicalParent = snapshotsDir.canonicalFile
        val canonicalSnap = snapDir.canonicalFile
        require(canonicalSnap.path.startsWith(canonicalParent.path + File.separator)) {
            "Snapshot path escaped snapshots directory"
        }
        val bytes = computeSizeNoFollow(snapDir)
        check(snapDir.deleteRecursively()) { "Failed to delete snapshot: $snapshotId" }
        bytes
    }

    /** Deletes older snapshots keeping the newest [keepLatest] snapshots. Returns `(removedCount, freedBytes)`. */
    fun pruneSnapshots(keepLatest: Int = 1): Result<Pair<Int, Long>> = runCatching {
        ensureEnvInitialized()
        val keep = keepLatest.coerceAtLeast(0)
        val all = listSnapshots()
        if (all.size <= keep) return@runCatching 0 to 0L
        var removed = 0
        var freed = 0L
        for (snap in all.drop(keep)) {
            val res = deleteSnapshot(snap.id)
            res.onSuccess { bytes ->
                removed++
                freed += bytes
            }
        }
        removed to freed
    }

    private fun requireSafeSnapshotId(snapshotId: String) {
        val clean = snapshotId.trim()
        require(
            clean.isNotEmpty() &&
                !clean.contains('/') &&
                !clean.contains('\\') &&
                !clean.contains("..") &&
                !clean.endsWith(".staging")
        ) { "Invalid snapshot id: $snapshotId" }
    }

    private fun computeSizeNoFollow(file: File): Long {
        val path = file.toPath()
        if (java.nio.file.Files.isSymbolicLink(path)) return 0L
        if (java.nio.file.Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return file.listFiles()?.sumOf { computeSizeNoFollow(it) } ?: 0L
        }
        return if (file.isFile) file.length() else 0L
    }

    /**
     * Rejects snapshots containing unsupported future/incompatible session schema formats
     * (both uncompressed `.jsonl` headers and compressed `session.vN.jsonl.zstd` generations)
     * without altering any files.
     */
    fun validateSnapshotCompatibility(dataDir: File) {
        val sessionsDir = File(dataDir, "sessions")
        if (!sessionsDir.exists() || !sessionsDir.isDirectory) return
        val versionedNameRegex = Regex("""^session\.v(\d+)\.jsonl(?:\.zstd)?$""")
        sessionsDir.walkTopDown().filter { it.isFile }.forEach { file ->
            // 1. Check compressed/uncompressed versioned generation filenames (e.g. session.v4.jsonl.zstd)
            versionedNameRegex.matchEntire(file.name)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { gen ->
                if (gen > MAX_SUPPORTED_SESSION_FORMAT_VERSION) {
                    throw IllegalStateException(
                        "Incompatible session generation v$gen in ${file.name} (max supported v$MAX_SUPPORTED_SESSION_FORMAT_VERSION)"
                    )
                }
            }
            // 2. Inspect JSON header line for uncompressed .json / .jsonl files
            if (file.name.endsWith(".json") || file.name.endsWith(".jsonl")) {
                val firstLine = file.bufferedReader(Charsets.UTF_8).use { it.readLine() }?.trim() ?: return@forEach
                if (firstLine.isEmpty()) return@forEach
                val obj = runCatching { json.parseToJsonElement(firstLine).jsonObject }.getOrNull()
                    ?: throw IllegalStateException("Corrupt session header in snapshot: ${file.name}")
                val formatVersion = obj["formatVersion"]?.jsonPrimitive?.content?.toIntOrNull()
                    ?: obj["version"]?.jsonPrimitive?.content?.toIntOrNull()
                if (formatVersion != null && formatVersion > MAX_SUPPORTED_SESSION_FORMAT_VERSION) {
                    throw IllegalStateException(
                        "Incompatible session format version v$formatVersion in ${file.name} (max supported v$MAX_SUPPORTED_SESSION_FORMAT_VERSION)"
                    )
                }
            }
        }
    }

    fun recoverInterruptedTransaction() {
        val manifest = loadManifest()
        val stagedPath = manifest.pendingSnapshotRestore
        val backupPath = manifest.pendingBackupDir
        if (stagedPath == null && backupPath == null) return

        val backupDir = backupPath?.let { File(it) }
        val stagedDir = stagedPath?.let { File(it) }
        if (!dshStateDir.exists() && backupDir != null && backupDir.exists()) {
            backupDir.renameTo(dshStateDir)
        }
        if (stagedDir != null && stagedDir.exists()) stagedDir.deleteRecursively()
        if (backupDir != null && backupDir.exists() && dshStateDir.exists()) backupDir.deleteRecursively()
        saveManifest(manifest.copy(pendingSnapshotRestore = null, pendingBackupDir = null))
    }

    fun runSelfTest(): SelfTestReport {
        val runner = commandRunner ?: return SelfTestReport(
            timestampMs = System.currentTimeMillis(),
            allPassed = false,
            checks = listOf(SelfTestCheck("runner", false, "No container runner configured"))
        )
        val checks = mutableListOf<SelfTestCheck>()

        checks += SelfTestCheck(
            name = "rootfs_layout",
            passed = isRootfsReady() && File(rootfs, "opt/dshn/dshn-session-bridge.mjs").exists(),
            detail = if (isRootfsReady()) "ubuntu rootfs + opt/dshn ready" else "rootfs or opt/dshn missing"
        )

        val nodeRes = runner("/opt/node24/bin/node", arrayOf("-v"))
        val nodeVer = nodeRes.stdout.lines().firstOrNull { it.startsWith("v") }?.trim().orEmpty()
        val nodeCompat = isNodeVersionCompatible(nodeVer)
        checks += SelfTestCheck(
            name = "node_runtime",
            passed = nodeRes.exitCode == 0 && nodeVer.isNotEmpty() && nodeCompat,
            detail = when {
                nodeVer.isNotEmpty() && nodeCompat -> "$nodeVer (^$MIN_NODE_VERSION || >=26.13.1)"
                nodeVer.isNotEmpty() -> "$nodeVer (requires ^$MIN_NODE_VERSION || >=26.13.1 for DSH $TARGET_DSH_VERSION)"
                else -> "exit=${nodeRes.exitCode} ${nodeRes.stderr.take(120)}"
            }
        )

        val dshRes = runner("/opt/node24/bin/node", arrayOf(
            "--check", "/opt/dshn/dshn-session-bridge.mjs"
        ))
        val dshPkgVer = readDshPackageVersion()
        checks += SelfTestCheck(
            name = "dsh_and_bridge_syntax",
            passed = dshRes.exitCode == 0 && dshPkgVer.isNotEmpty(),
            detail = if (dshRes.exitCode == 0) {
                "dsh=$dshPkgVer (target $TARGET_DSH_VERSION), bridge syntax OK"
            } else {
                formatSelfTestExitFailure(dshRes.exitCode, dshRes.stderr)
            }
        )

        val ptyProbeScript = """
            import fs from 'node:fs';
            import { createRequire } from 'node:module';
            const c = [
              '/opt/node24/lib/node_modules/@deepseek-ai/dsh/node_modules/node-pty/lib/index.js',
              '/opt/node24/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-subprocess-local/node_modules/node-pty/lib/index.js',
              '/opt/node24/lib/node_modules/node-pty/lib/index.js'
            ];
            let pty = null;
            for (const p of c) {
              if (fs.existsSync(p)) { const m = await import(p); pty = m.default || m; break; }
            }
            if (!pty && fs.existsSync('/opt/node24/lib/node_modules/@deepseek-ai/dsh/package.json')) {
              pty = createRequire('/opt/node24/lib/node_modules/@deepseek-ai/dsh/package.json')('node-pty');
            }
            if (!pty || typeof pty.spawn !== 'function') process.exit(2);
            console.log('PTY_LOAD_OK');
        """.trimIndent().replace("\n", " ")
        val ptyRes = runner("/opt/node24/bin/node", arrayOf("--input-type=module", "-e", ptyProbeScript))
        checks += SelfTestCheck(
            name = "node_pty",
            passed = ptyRes.exitCode == 0 && ptyRes.stdout.contains("PTY_LOAD_OK"),
            detail = if (ptyRes.stdout.contains("PTY_LOAD_OK")) "node-pty spawn available" else formatSelfTestExitFailure(ptyRes.exitCode, ptyRes.stderr)
        )

        ensureResolvConf()

        val hostsFile = File(rootfs, "etc/hosts")
        val hostsText = runCatching { hostsFile.readText(Charsets.UTF_8) }.getOrDefault("")
        val hostsOk = hostsText.contains("127.0.0.1") && hostsText.contains("::1") && hostsText.contains("localhost")
        checks += SelfTestCheck(
            name = "etc_hosts_localhost",
            passed = hostsOk,
            detail = if (hostsOk) "127.0.0.1 + ::1 localhost ready" else "etc/hosts missing dual-stack localhost"
        )

        val dnsSnap = runCatching { networkDnsSnapshotProvider() }.getOrElse { NetworkDnsSnapshot() }
        val dnsRes = runner("/opt/node24/bin/node", arrayOf(
            "-e",
            "const t=Date.now();import('node:dns/promises').then(d=>d.lookup('api.deepseek.com')).then(r=>{console.log(r.address+' ('+(Date.now()-t)+'ms)')}).catch(e=>{console.error((e.code||'')+' '+e.message);process.exit(1)})"
        ))
        val dnsModeHint = buildString {
            append(dnsSnap.transportLabel)
            if (dnsSnap.vpnActive) append("+vpn")
            if (dnsSnap.privateDnsActive) append("+dot")
            if (dnsSnap.systemServers.isNotEmpty()) append(" [" + dnsSnap.systemServers.take(2).joinToString(",") + "]")
        }
        checks += SelfTestCheck(
            name = "dns_deepseek_api",
            passed = dnsRes.exitCode == 0,
            detail = if (dnsRes.exitCode == 0) {
                "resolved ${dnsRes.stdout.trim()} · $dnsModeHint"
            } else {
                "exit=${dnsRes.exitCode} ${dnsRes.stderr.take(120)} · $dnsModeHint"
            }
        )

        val allOk = checks.all { it.passed }
        val updated = loadManifest().copy(
            nodeVersion = nodeVer.ifEmpty { loadManifest().nodeVersion },
            dshVersion = dshPkgVer.ifEmpty { loadManifest().dshVersion },
            lastSelfTestEpochMs = System.currentTimeMillis(),
            lastSelfTestPassed = allOk
        )
        saveManifest(updated)
        return SelfTestReport(
            timestampMs = updated.lastSelfTestEpochMs,
            allPassed = allOk,
            checks = checks
        )
    }

    /**
     * Transactionally upgrades `@deepseek-ai/dsh` inside the container:
     * 1. Creates a pre-upgrade `~/.dsh` state snapshot (excluding secrets).
     * 2. Installs `@deepseek-ai/dsh@<targetVersion>` via npm with required `--allow-scripts`.
     * 3. Re-syncs DSHN bridge assets & runs container self-test to verify `node-pty` and syntax.
     */
    fun upgradeDshToVersion(targetVersion: String = TARGET_DSH_VERSION): Result<DshUpgradeReport> = runCatching {
        require(isRootfsReady()) { "Container rootfs or Node 24 runtime is not ready" }
        val exec = longCommandRunner ?: commandRunner?.let { r -> { exe, args, _ -> r(exe, args) } }
            ?: error("No container runner configured")
        val cleanTarget = targetVersion.trim().ifEmpty { TARGET_DSH_VERSION }
        require(Regex("""^[A-Za-z0-9._-]+$""").matches(cleanTarget)) { "Invalid DSH version specifier: $cleanTarget" }

        val prevVer = readDshPackageVersion()
        val snapId = createSnapshot("pre-dsh-$cleanTarget").getOrNull()?.id

        val npmBin = "/opt/node24/bin/npm"
        val installRes = exec(
            npmBin,
            arrayOf(
                "install", "-g",
                "--allow-scripts=$REQUIRED_ALLOW_SCRIPTS",
                "@deepseek-ai/dsh@$cleanTarget"
            ),
            300L
        )
        val combinedTail = (installRes.stdout + "\n" + installRes.stderr)
            .lines()
            .filter { it.isNotBlank() }
            .takeLast(25)
            .joinToString("\n")
        if (installRes.exitCode != 0) {
            error("npm install @deepseek-ai/dsh@$cleanTarget failed (exit=${installRes.exitCode}): $combinedTail")
        }

        ensureRuntimeAssets()
        val installedVer = readDshPackageVersion()
        val selfTest = runSelfTest()
        DshUpgradeReport(
            targetVersion = cleanTarget,
            previousVersion = prevVer,
            installedVersion = installedVer,
            snapshotId = snapId,
            selfTestPassed = selfTest.allPassed,
            logTail = combinedTail
        )
    }

    private fun ensureResolvConf() {
        ContainerDnsConfig.ensureHostsFile(File(rootfs, "etc/hosts"))
        ensureContainerProfile(File(rootfs, "root/.bashrc"))
        ensureContainerProfile(File(rootfs, "root/.profile"))

        val resolv = File(rootfs, "etc/resolv.conf")
        val currentText = runCatching { resolv.readText(Charsets.UTF_8) }.getOrDefault("")
        val isLegacyStaticDefault = currentText.trim() == "nameserver 223.5.5.5\nnameserver 119.29.29.29\nnameserver 8.8.8.8"
        val isManaged = currentText.startsWith("# Managed by DSHN")
        val needsRepair = !resolv.exists() ||
            currentText.isBlank() ||
            isManaged ||
            isLegacyStaticDefault ||
            (currentText.contains("127.0.0.53") && !currentText.contains("223.5.5.5"))
        if (needsRepair) {
            val snap = runCatching { networkDnsSnapshotProvider() }.getOrElse { NetworkDnsSnapshot() }
            val nextContent = ContainerDnsConfig.buildResolvConf(snap)
            ContainerDnsConfig.writeResolvConfIfChanged(resolv, nextContent)
        }
    }

    private fun copyDirectoryExcludingSecrets(src: File, dst: File) {
        if (!src.exists()) return
        dst.mkdirs()
        val children = src.listFiles() ?: return
        for (child in children) {
            if (child.name == "api_key" ||
                child.name == ".credentials.yaml" ||
                child.name == "dshn-providers.patch.yml" ||
                child.name.endsWith(".lock") ||
                child.name.endsWith(".sock")
            ) {
                continue
            }
            val target = File(dst, child.name)
            val childPath = child.toPath()
            if (java.nio.file.Files.isSymbolicLink(childPath)) {
                val linkTarget = runCatching { java.nio.file.Files.readSymbolicLink(childPath).toString() }.getOrNull()
                if (linkTarget != null && !linkTarget.startsWith("/")) {
                    runCatching { posixOps.symlink(linkTarget, target) }
                }
                continue
            }
            if (java.nio.file.Files.isDirectory(childPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                copyDirectoryExcludingSecrets(child, target)
            } else if (java.nio.file.Files.isRegularFile(childPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                child.inputStream().use { input ->
                    FileOutputStream(target).use { out ->
                        input.copyTo(out)
                        out.fd.sync()
                    }
                }
            }
        }
    }

    private fun writeFsyncAtomic(target: File, data: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(data)
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            target.writeBytes(data)
            tmp.delete()
        }
    }

    private fun saveManifest(manifest: EnvManifest) {
        writeFsyncAtomic(manifestFile, json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val BUNDLED_ENV_MANIFEST_ASSET = "env/bundle-manifest.json"
        const val TARGET_DSH_VERSION = "0.3.0-rc.4"
        const val MIN_NODE_VERSION = "24.22.3"
        const val CURRENT_SESSION_FORMAT_VERSION = 4
        const val MAX_SUPPORTED_SESSION_FORMAT_VERSION = 10
        const val REQUIRED_ALLOW_SCRIPTS =
            "@deepseek-ai/dsh-subprocess-local,koffi,node-pty,protobufjs"
        private const val PROFILE_RES_OPT_MARKER = "/* dshn-profile-resolution-opt-v1 */"

        /**
         * Wraps pre-release flat `.credentials.yaml` entries under `version: 1` + `refs:`.
         * Handles optional UTF-8 BOM, YAML document markers (`---`/`...`), indented nested keys,
         * flow mappings (`{KEY: val}`), and missing `version: 1` above `refs:`/`records:`.
         * Returns `null` if already versioned, empty, comment-only, or `{}`.
         */
        internal fun migrateLegacyCredentialsYamlText(raw: String): String? {
            val cleaned = raw.removePrefix("\uFEFF").replace("\r\n", "\n")
            val rawLines = cleaned.lines()
            val bodyLines = rawLines.filterNot { ln ->
                val t = ln.trim()
                t == "---" || t == "..."
            }
            val meaningful = bodyLines.filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
            if (meaningful.isEmpty()) return null

            val joinedTrimmed = meaningful.joinToString("\n").trim()
            if (joinedTrimmed == "{}") return null

            // Single-line or multi-line JSON/YAML flow mapping without top-level `version`
            if (joinedTrimmed.startsWith("{") && joinedTrimmed.endsWith("}")) {
                val hasVersionKey = Regex("""["']?version["']?\s*:""").containsMatchIn(joinedTrimmed)
                if (hasVersionKey) return null
                return "version: 1\nrefs: $joinedTrimmed\n"
            }

            // Inspect ONLY unindented (top-level) YAML keys
            val topLevelKeys = meaningful
                .filter { !it.startsWith(" ") && !it.startsWith("\t") }
                .mapNotNull { line ->
                    val colon = line.indexOf(':')
                    if (colon <= 0) null else line.substring(0, colon).trim().trim('"', '\'')
                }
            if (topLevelKeys.isEmpty()) return null
            if (topLevelKeys.any { it == "version" }) return null

            // If top-level already uses structured `refs:`/`records:` sections, only prepend `version: 1`
            val structuredOnly = topLevelKeys.all { it == "refs" || it == "records" } &&
                bodyLines.any { it.startsWith("  ") || it.startsWith("\t") }
            if (structuredOnly) {
                val content = bodyLines.joinToString("\n").trimEnd('\n')
                return "version: 1\n$content\n"
            }

            return buildString {
                append("version: 1\n")
                append("refs:\n")
                val trimmedBody = bodyLines.dropLastWhile { it.isBlank() }
                for (line in trimmedBody) {
                    if (line.isBlank()) {
                        append("\n")
                    } else {
                        append("  ").append(line).append("\n")
                    }
                }
            }
        }

        /**
         * Pure transformation implementing DSH Sugar's MIT `profile-resolution.patch`.
         * Returns the patched source text or `null` if the target pattern is not present.
         */
        internal fun patchDshBootResolutionSource(src: String): String? {
            if (src.contains(PROFILE_RES_OPT_MARKER)) return null
            val targetHunk1V023 = """function prefixes(path) {
	const configured = resolve(path) + sep;
	const canonical = canonicalPath(path) + sep;
	return canonical === configured ? [configured] : [configured, canonical];
}
function compileResolution(resolution) {
	return {
		entries: new Map(resolution.entries.map((entry) => [entry.name, {
			...entry,
			realDir: canonicalPath(entry.packageDir)
		}])),
		bundlePlugins: new Map((resolution.bundlePlugins ?? []).map((plugin) => [plugin.name, plugin.bundleDir])),
		profilesDir: resolution.profilesDir,
		profileDir: resolution.profileDir,
		profilePaths: prefixes(resolution.profilesDir),
		profile: resolution.profileDir === void 0 ? [] : prefixes(resolution.profileDir),
		installationPaths: [...new Set(resolution.entries.filter((entry) => entry.scope === "installation").flatMap((entry) => prefixes(entry.packageDir)))],"""
            val replacementHunk1V023 = """$PROFILE_RES_OPT_MARKER
function prefixes(path, realDir = canonicalPath(path)) {
	const configured = resolve(path) + sep;
	const canonical = realDir + sep;
	return canonical === configured ? [configured] : [configured, canonical];
}
function compileResolution(resolution) {
	const linked = resolution.linkedRoots.length !== 0;
	const entries = resolution.entries.map((entry) => ({
		...entry,
		realDir: entry.scope === "installation" && !linked ? void 0 : canonicalPath(entry.packageDir)
	}));
	return {
		entries: new Map(entries.map((entry) => [entry.name, entry])),
		bundlePlugins: new Map((resolution.bundlePlugins ?? []).map((plugin) => [plugin.name, plugin.bundleDir])),
		profilesDir: resolution.profilesDir,
		profileDir: resolution.profileDir,
		profilePaths: prefixes(resolution.profilesDir),
		profile: resolution.profileDir === void 0 ? [] : prefixes(resolution.profileDir),
		installationPaths: linked ? [...new Set(entries.filter((entry) => entry.scope === "installation").flatMap((entry) => prefixes(entry.packageDir, entry.realDir)))] : [],"""
            val targetHunk1Legacy = """function prefixes(path) {
	const configured = resolve(path) + sep;
	const canonical = canonicalPath(path) + sep;
	return canonical === configured ? [configured] : [configured, canonical];
}
function compileResolution(resolution) {
	return {
		entries: new Map(resolution.entries.map((entry) => [entry.name, {
			...entry,
			realDir: canonicalPath(entry.packageDir)
		}])),
		profilesDir: resolution.profilesDir,
		profileDir: resolution.profileDir,
		profilePaths: prefixes(resolution.profilesDir),
		profile: resolution.profileDir === void 0 ? [] : prefixes(resolution.profileDir),
		installationPaths: [...new Set(resolution.entries.filter((entry) => entry.scope === "installation").flatMap((entry) => prefixes(entry.packageDir)))],"""
            val replacementHunk1Legacy = """$PROFILE_RES_OPT_MARKER
function prefixes(path, realDir = canonicalPath(path)) {
	const configured = resolve(path) + sep;
	const canonical = realDir + sep;
	return canonical === configured ? [configured] : [configured, canonical];
}
function compileResolution(resolution) {
	const linked = resolution.linkedRoots.length !== 0;
	const entries = resolution.entries.map((entry) => ({
		...entry,
		realDir: entry.scope === "installation" && !linked ? void 0 : canonicalPath(entry.packageDir)
	}));
	return {
		entries: new Map(entries.map((entry) => [entry.name, entry])),
		profilesDir: resolution.profilesDir,
		profileDir: resolution.profileDir,
		profilePaths: prefixes(resolution.profilesDir),
		profile: resolution.profileDir === void 0 ? [] : prefixes(resolution.profileDir),
		installationPaths: linked ? [...new Set(entries.filter((entry) => entry.scope === "installation").flatMap((entry) => prefixes(entry.packageDir, entry.realDir)))] : [],"""
            val targetHunk2 = """		const current = [];
		for (const entry of next.entries.values()) current.push(entry.realDir);
		for (const root of successor.linkedRoots) current.push(root.realPath);
		this.moved.forget(current);"""
            val replacementHunk2 = """		if (this.moved.targets.size !== 0) {
			const current = [];
			for (const entry of next.entries.values()) current.push(entry.realDir ?? canonicalPath(entry.packageDir));
			for (const root of successor.linkedRoots) current.push(root.realPath);
			this.moved.forget(current);
		}"""
            if (!src.contains(targetHunk2)) return null
            val patchedHunk1 = when {
                src.contains(targetHunk1V023) -> src.replaceFirst(targetHunk1V023, replacementHunk1V023)
                src.contains(targetHunk1Legacy) -> src.replaceFirst(targetHunk1Legacy, replacementHunk1Legacy)
                else -> return null
            }
            return patchedHunk1.replaceFirst(targetHunk2, replacementHunk2)
        }

        internal const val BRIDGE_PATCH_ASSET_NAME = "dshn-bridge.patch.yml"

        private val BUNDLED_ASSETS = listOf(
            BRIDGE_PATCH_ASSET_NAME to false,
            "dshn-dns-preload.cjs" to false,
            "dshn-session-bridge.mjs" to true,
            "dshn-mcp-relay.mjs" to true,
            "dshn-pty-runner.mjs" to true
        )

        /**
         * Drops every `- id: ...` insert entry in `dshn-bridge.patch.yml` whose `name:` is an
         * absolute container path (e.g. `/opt/node24/lib/node_modules/.../lib/index.js`) that
         * [pathExists] reports as missing from the DSH tree the patch is about to be staged onto.
         * Relative entries (e.g. `./dshn-session-bridge.mjs`) and header/comment lines are always
         * kept untouched. Pure text transform: entry blocks are delimited by lines matching
         * `^\s*- id:`, so this never depends on a YAML parser and is safe to unit test directly.
         *
         * This keeps the staged patch always consistent with whatever DSH package tree is
         * actually on disk (old or new), instead of referencing optional voice-plugin modules that
         * only exist in a newer bundle than the one currently installed - the direct cause of the
         * `ERR_MODULE_NOT_FOUND` errors seen when a new patch lands on an old, not-yet-upgraded rootfs.
         */
        internal fun filterBridgePatchEntries(patchText: String, pathExists: (String) -> Boolean): String {
            val lines = patchText.lines()
            val entryStartRegex = Regex("""^\s*- id:\s*\S""")
            val entryStarts = lines.indices.filter { entryStartRegex.containsMatchIn(lines[it]) }
            if (entryStarts.isEmpty()) return patchText

            val header = lines.subList(0, entryStarts.first())
            val blocks = entryStarts.mapIndexed { i, start ->
                val end = entryStarts.getOrElse(i + 1) { lines.size }
                lines.subList(start, end)
            }
            val keptBlocks = blocks.filter { block ->
                val namePath = block.firstOrNull { it.trimStart().startsWith("name:") }
                    ?.substringAfter("name:")
                    ?.trim()
                namePath == null || !namePath.startsWith("/") || pathExists(namePath)
            }
            return (header + keptBlocks.flatten()).joinToString("\n")
        }

        /**
         * Formats container self-test exit failures with explicit Android seccomp SIGSYS guidance.
         */
        internal fun formatSelfTestExitFailure(exitCode: Int, stderr: String): String {
            val snippet = stderr.trim().take(120)
            return if (exitCode == RuntimeSupervisor.EXIT_CODE_SIGSYS) {
                val base = "exit=159 (SIGSYS: 被 Android seccomp 拦截)"
                if (snippet.isEmpty()) base else "$base $snippet"
            } else {
                if (snippet.isEmpty()) "exit=$exitCode" else "exit=$exitCode $snippet"
            }
        }

        /**
         * Matches `@deepseek-ai/dsh@0.3.0-rc.1` engine floor: `^24.22.3 || >=26.13.1`.
         */
        fun isNodeVersionCompatible(versionText: String): Boolean {
            val m = Regex("""v?(\d+)\.(\d+)\.(\d+)""").find(versionText) ?: return false
            val maj = m.groupValues[1].toIntOrNull() ?: return false
            val min = m.groupValues[2].toIntOrNull() ?: return false
            val pat = m.groupValues[3].toIntOrNull() ?: return false
            return when {
                maj == 24 -> min > 22 || (min == 22 && pat >= 3)
                maj == 26 -> min > 13 || (min == 13 && pat >= 1)
                maj > 26 -> true
                else -> false
            }
        }

        fun isDshVersionAtTarget(installed: String, target: String = TARGET_DSH_VERSION): Boolean {
            if (installed.isBlank()) return false
            return compareDshVersions(installed, target) >= 0
        }

        fun compareDshVersions(a: String, b: String): Int {
            fun parse(v: String): List<Int> {
                val mainAndPre = v.trim().removePrefix("v").split('-', limit = 2)
                val core = mainAndPre[0].split('.').map { it.toIntOrNull() ?: 0 }
                val pre = mainAndPre.getOrNull(1).orEmpty()
                val preRank = when {
                    pre.isEmpty() -> 3
                    pre.startsWith("rc.") -> 2
                    pre.startsWith("beta.") -> 1
                    else -> 0
                }
                val preNum = Regex("""(\d+)$""").find(pre)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                return listOf(
                    core.getOrElse(0) { 0 },
                    core.getOrElse(1) { 0 },
                    core.getOrElse(2) { 0 },
                    preRank,
                    preNum
                )
            }
            val pa = parse(a)
            val pb = parse(b)
            for (i in pa.indices) {
                if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
            }
            return 0
        }
    }
}
