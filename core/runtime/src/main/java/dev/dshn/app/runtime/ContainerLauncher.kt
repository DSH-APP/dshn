package dev.dshn.app.runtime

import android.content.Context
import android.os.Build
import android.os.Process as AndroidProcess
import android.util.Log
import dev.dshn.app.data.ContainerBackendMode
import dev.dshn.app.data.SettingsStore
import dev.dshn.app.data.mergeLoopbackNoProxy
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Container launcher supporting both:
 * - [ContainerBackendMode.BXROOT]: default rootless user-space compatibility layer (`LD_PRELOAD`)
 * - [ContainerBackendMode.ROOT_CHROOT]: real Linux `chroot` via authorized host `su` (full `uid=0`,
 *   no app seccomp filter, native `/dev`, `/dev/pts`, `/proc`, `/sys`, and `/run/dshn-bridge` binds)
 *
 * Paths are canonicalized to `/data/data/<pkg>/...` so both bxroot and chroot operate on the same rootfs.
 * Minimum bind set only (`/dev`, `/dev/pts`, `/proc`, `/sys`, plus app-private bridge socket dir and optional explicit workspace).
 */
class ContainerLauncher(
    private val context: Context,
    private val settingsStore: SettingsStore = SettingsStore(context)
) {

    val nativeLibDir: File = File(context.applicationInfo.nativeLibraryDir)
    private val launcher: File = File(nativeLibDir, "libbxroot.so")

    val rootFilesDir: File = File(
        context.filesDir.absolutePath.replaceFirst("/data/user/0/", "/data/data/")
    )

    val rootfs: File = File(rootFilesDir, "linux/ubuntu")
    val bridgeDir: File = File(rootFilesDir, "bridge")
    private val tmpDir: File = File(context.cacheDir, "bxroot-tmp")

    @Volatile
    private var dirsPrepared: Boolean = false

    fun ensureDirs() {
        if (dirsPrepared) return
        synchronized(this) {
            if (dirsPrepared) return
            if (!bridgeDir.exists()) bridgeDir.mkdirs()
            bridgeDir.setReadable(false, false); bridgeDir.setReadable(true, true)
            bridgeDir.setWritable(false, false); bridgeDir.setWritable(true, true)
            bridgeDir.setExecutable(false, false); bridgeDir.setExecutable(true, true)
            if (!tmpDir.exists()) tmpDir.mkdirs()
            dirsPrepared = true
        }
    }

    /** Reads the latest persisted backend preference directly from disk for cross-process consistency. */
    fun requestedBackendMode(): ContainerBackendMode =
        settingsStore.readFreshSettings().containerBackend

    private fun readCustomSuPath(): String? =
        settingsStore.readFreshSettings().customSuBinaryPath

    fun detectSuBinary(): String? =
        RootChrootSupport.detectSuBinary(readCustomSuPath())

    fun detectChrootCommand(): List<String>? =
        RootChrootSupport.detectChrootCommand()

    /**
     * Returns the backend actually usable right now. If [ContainerBackendMode.ROOT_CHROOT] is
     * selected and both `su` and `chroot` exist, uses `ROOT_CHROOT`; otherwise falls back to `BXROOT`.
     */
    fun effectiveBackendMode(): ContainerBackendMode {
        if (requestedBackendMode() == ContainerBackendMode.ROOT_CHROOT &&
            detectSuBinary() != null &&
            detectChrootCommand() != null
        ) {
            return ContainerBackendMode.ROOT_CHROOT
        }
        return ContainerBackendMode.BXROOT
    }

    /**
     * Checks whether Node 24's persistent V8 compile cache can be enabled safely.
     * Guards against the `pwritev` zero-byte cache file pitfall documented by DSH Sugar:
     * if a prior run produced >= 5 cache files and ALL of them are 0 bytes, disable the cache.
     */
    private fun resolveNodeCompileCacheDir(): String? {
        val cacheDir = File(rootfs, "root/.cache/dshn-v8")
        if (cacheDir.exists() && cacheDir.isDirectory) {
            val files = cacheDir.listFiles()?.filter { it.isFile } ?: emptyList()
            if (files.size >= 5 && files.all { it.length() == 0L }) {
                Log.w(TAG, "Disabling NODE_COMPILE_CACHE: detected ${files.size} zero-byte cache files")
                return null
            }
        } else {
            runCatching { cacheDir.mkdirs() }
        }
        return "/root/.cache/dshn-v8"
    }

    private fun binds(extraWorkspaceBind: String? = null): List<String> = buildList {
        add("/dev:/dev")
        add("/proc:/proc")
        add("/sys:/sys")
        add("${bridgeDir.absolutePath}:/run/dshn-bridge")
        if (!extraWorkspaceBind.isNullOrBlank()) {
            val host = File(extraWorkspaceBind)
            if (host.exists() && host.isDirectory && RootChrootSupport.isSafeBindSource(host.absolutePath)) {
                add("${host.absolutePath}:/mnt/workspace")
            }
        }
    }

    fun isReady(mode: ContainerBackendMode = effectiveBackendMode()): Boolean {
        val hasShell = File(rootfs, "bin/sh").exists()
        if (!hasShell) return false
        return when (mode) {
            ContainerBackendMode.BXROOT -> launcher.canExecute()
            ContainerBackendMode.ROOT_CHROOT -> detectSuBinary() != null && detectChrootCommand() != null
        }
    }

    private fun bxrootCommand(
        guestExe: String,
        args: List<String>,
        cwd: String = "/root",
        extraWorkspaceBind: String? = null
    ): List<String> = buildList {
        add(launcher.absolutePath)
        add("-r"); add(rootfs.absolutePath)
        add("-0")
        add("-l")
        add("-w"); add(cwd)
        for (b in binds(extraWorkspaceBind)) {
            add("-b"); add(b)
        }
        add(guestExe)
        addAll(args)
    }

    private fun guestEnvironment(
        mode: ContainerBackendMode,
        permissionMode: String = "workspace-write",
        deepseekBaseUrl: String? = null,
        deepseekSearchBaseUrl: String? = null,
        webSearchProvider: String? = null,
        extraEnv: Map<String, String> = emptyMap()
    ): Map<String, String> = buildMap {
        put("PATH", "/opt/node24/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
        put("HOME", "/root")
        put("TMPDIR", "/tmp")
        put("TERM", "xterm-256color")
        put("LANG", "en_US.UTF-8")
        put("LC_ALL", "en_US.UTF-8")
        put("DSH_PERMISSION_MODE", permissionMode)
        put("DSHN_CONTAINER_BACKEND", mode.envValue)
        put("DSHN_SESSION_BRIDGE_SOCK", "/run/dshn-bridge/session-bridge.sock")
        put("DSHN_DEVICE_MCP_SOCK", "/run/dshn-bridge/device-mcp.sock")
        put("DSHN_DNS_BRIDGE_DIR", "/run/dshn-bridge")

        if (mode == ContainerBackendMode.ROOT_CHROOT) {
            val uid = AndroidProcess.myUid()
            if (uid >= 10_000) {
                put("DSHN_APP_UID", uid.toString())
                put("DSHN_APP_GID", uid.toString())
            }
        }

        val caBundle = File(rootfs, "etc/ssl/certs/ca-certificates.crt")
        if (caBundle.exists()) {
            put("SSL_CERT_FILE", "/etc/ssl/certs/ca-certificates.crt")
        }

        if (!deepseekBaseUrl.isNullOrBlank()) {
            put("DEEPSEEK_BASE_URL", deepseekBaseUrl.trim())
        }
        if (!deepseekSearchBaseUrl.isNullOrBlank()) {
            put("DEEPSEEK_SEARCH_BASE_URL", deepseekSearchBaseUrl.trim())
        }
        if (!webSearchProvider.isNullOrBlank()) {
            put("DSH_WEB_SEARCH_PROVIDER", webSearchProvider.trim())
        }

        val keyFile = File(rootfs, "root/.dsh/api_key")
        if (keyFile.exists()) {
            val key = runCatching { keyFile.readText().trim() }.getOrDefault("")
            if (key.isNotEmpty()) put("DEEPSEEK_API_KEY", key)
        }
        // Defensive belt-and-suspenders alongside bxroot syscall_guard: avoid libuv io_uring probes on Android.
        put("UV_USE_IO_URING", "0")
        putAll(extraEnv)

        // Ensure local loopback targets (e.g. on-device third-party OpenAI servers) always bypass
        // any inherited proxy environment variables inside the container.
        val mergedNoProxy = mergeLoopbackNoProxy(this["NO_PROXY"] ?: this["no_proxy"])
        put("NO_PROXY", mergedNoProxy)
        put("no_proxy", mergedNoProxy)

        val dnsPreload = File(rootfs, "opt/dshn/dshn-dns-preload.cjs")
        if (dnsPreload.exists()) {
            val flag = "--require=/opt/dshn/dshn-dns-preload.cjs"
            val cur = this["NODE_OPTIONS"].orEmpty().trim()
            put("NODE_OPTIONS", if (cur.contains(flag)) cur else "$flag $cur".trim())
        }

        if (!containsKey("NODE_COMPILE_CACHE") && !containsKey("NODE_DISABLE_COMPILE_CACHE")) {
            resolveNodeCompileCacheDir()?.let { cachePath ->
                put("NODE_COMPILE_CACHE", cachePath)
            }
        }
    }

    private fun bxrootOnlyEnvironment(): Map<String, String> = buildMap {
        put("BXROOT_LIB_PATH", File(nativeLibDir, "libbxroot-runtime.so").absolutePath)
        put("BXROOT_LINKER_PATH", File(nativeLibDir, "libbxroot-ulx.so").absolutePath)
        put("BXROOT_STUB_LOADER", File(nativeLibDir, "libbxroot-stub-loader.so").absolutePath)
        put("BXROOT_TMP_DIR", tmpDir.absolutePath)
        put("BXROOT_L2S_DIR", File(rootfs, ".l2s").absolutePath)
        if (shouldPatchClone3ForSdk(Build.VERSION.SDK_INT)) {
            put("BXROOT_PATCH_CLONE3", "1")
        }
    }

    private fun buildInvocation(
        mode: ContainerBackendMode,
        guestExe: String,
        args: List<String>,
        cwd: String,
        permissionMode: String,
        extraWorkspaceBind: String?,
        deepseekBaseUrl: String?,
        deepseekSearchBaseUrl: String?,
        webSearchProvider: String?,
        extraEnv: Map<String, String>
    ): Pair<List<String>, Map<String, String>> {
        val guestEnv = guestEnvironment(
            mode = mode,
            permissionMode = permissionMode,
            deepseekBaseUrl = deepseekBaseUrl,
            deepseekSearchBaseUrl = deepseekSearchBaseUrl,
            webSearchProvider = webSearchProvider,
            extraEnv = extraEnv
        )
        return when (mode) {
            ContainerBackendMode.ROOT_CHROOT -> {
                val su = detectSuBinary()
                    ?: error("未检测到 su（请确认已安装 Magisk / KernelSU / APatch）")
                val chrootCmd = detectChrootCommand()
                    ?: error("未检测到 chroot 命令")
                val script = RootChrootSupport.buildChrootExecScript(
                    rootfsPath = rootfs.absolutePath,
                    bridgeDirPath = bridgeDir.absolutePath,
                    chrootCommand = chrootCmd,
                    guestExe = guestExe,
                    guestArgs = args,
                    cwd = cwd,
                    env = guestEnv,
                    extraWorkspaceBind = extraWorkspaceBind
                )
                listOf(su, "-c", script) to emptyMap()
            }
            ContainerBackendMode.BXROOT -> {
                val fullEnv = LinkedHashMap<String, String>(guestEnv)
                fullEnv.putAll(bxrootOnlyEnvironment())
                bxrootCommand(guestExe, args, cwd = cwd, extraWorkspaceBind = extraWorkspaceBind) to fullEnv
            }
        }
    }

    fun prepareDirectExecSpec(
        guestExe: String,
        vararg args: String,
        cwd: String = "/root",
        permissionMode: String = "workspace-write",
        extraWorkspaceBind: String? = null,
        extraEnv: Map<String, String> = emptyMap()
    ): Pair<List<String>, Map<String, String>> {
        ensureDirs()
        val mode = effectiveBackendMode()
        if (mode == ContainerBackendMode.BXROOT && isRootfsChrootMounted()) {
            unmountChrootQuietly()
        }
        val (cmd, envOverlay) = buildInvocation(
            mode = mode,
            guestExe = guestExe,
            args = args.toList(),
            cwd = cwd,
            permissionMode = permissionMode,
            extraWorkspaceBind = extraWorkspaceBind,
            deepseekBaseUrl = null,
            deepseekSearchBaseUrl = null,
            webSearchProvider = null,
            extraEnv = extraEnv
        )
        val mergedEnv = LinkedHashMap<String, String>(System.getenv())
        mergedEnv.putAll(envOverlay)
        return cmd to mergedEnv
    }

    fun start(
        guestExe: String,
        vararg args: String,
        cwd: String = "/root",
        permissionMode: String = "workspace-write",
        extraWorkspaceBind: String? = null,
        deepseekBaseUrl: String? = null,
        deepseekSearchBaseUrl: String? = null,
        webSearchProvider: String? = null,
        extraEnv: Map<String, String> = emptyMap(),
        backendOverride: ContainerBackendMode? = null
    ): Process {
        ensureDirs()
        val mode = backendOverride ?: effectiveBackendMode()
        if (mode == ContainerBackendMode.BXROOT && isRootfsChrootMounted()) {
            unmountChrootQuietly()
        }
        val (cmd, envOverlay) = buildInvocation(
            mode = mode,
            guestExe = guestExe,
            args = args.toList(),
            cwd = cwd,
            permissionMode = permissionMode,
            extraWorkspaceBind = extraWorkspaceBind,
            deepseekBaseUrl = deepseekBaseUrl,
            deepseekSearchBaseUrl = deepseekSearchBaseUrl,
            webSearchProvider = webSearchProvider,
            extraEnv = extraEnv
        )
        val pb = ProcessBuilder(cmd)
        if (envOverlay.isNotEmpty()) {
            pb.environment().putAll(envOverlay)
        }
        pb.redirectErrorStream(false)
        Log.i(TAG, "launch [$mode]: $guestExe ${args.joinToString(" ")}")
        return pb.start()
    }

    fun runCapture(
        guestExe: String,
        vararg args: String,
        timeoutSec: Long = 60,
        permissionMode: String = "workspace-write",
        extraEnv: Map<String, String> = emptyMap()
    ): Result {
        val proc = start(guestExe, *args, permissionMode = permissionMode, extraEnv = extraEnv)
        return captureProcess(proc, timeoutSec)
    }

    fun isRootfsChrootMounted(): Boolean {
        val mounts = runCatching { File("/proc/mounts").readText(Charsets.UTF_8) }.getOrNull() ?: return false
        return RootChrootSupport.hasActiveChrootMount(rootfs.absolutePath, mounts)
    }

    /**
     * Explicitly tests whether `su` + `chroot` works right now and reports uid/seccomp/node status.
     * When [unmountAfter] is `true` (or whenever verification fails), detaches chroot mounts cleanly.
     */
    fun verifyRootChroot(
        timeoutSec: Long = 15,
        unmountAfter: Boolean = true
    ): RootChrootSupport.ChrootProbeResult {
        ensureDirs()
        val su = detectSuBinary()
            ?: return RootChrootSupport.ChrootProbeResult(
                ok = false,
                error = "未检测到 su（请确认已安装 Magisk / KernelSU / APatch）"
            )
        val chrootCmd = detectChrootCommand()
            ?: return RootChrootSupport.ChrootProbeResult(
                ok = false,
                suBinary = su,
                error = "未检测到 chroot 命令（需要 toybox 或 busybox）"
            )
        if (!File(rootfs, "bin/sh").exists()) {
            return RootChrootSupport.ChrootProbeResult(
                ok = false,
                suBinary = su,
                chrootCommand = chrootCmd,
                error = "尚未安装 Ubuntu 运行环境，请先安装内置运行环境"
            )
        }
        val script = RootChrootSupport.buildProbeScript(rootfs.absolutePath, bridgeDir.absolutePath, chrootCmd)
        val res = runCatching {
            val proc = ProcessBuilder(listOf(su, "-c", script)).redirectErrorStream(false).start()
            captureProcess(proc, timeoutSec)
        }.getOrElse { err ->
            unmountChrootQuietly()
            return RootChrootSupport.ChrootProbeResult(
                ok = false,
                suBinary = su,
                chrootCommand = chrootCmd,
                error = ErrorLocalizer.localize(err.message ?: err.javaClass.simpleName, isZh = true)
            )
        }
        val parsed = RootChrootSupport.parseProbeOutput(res.exitCode, res.stdout, res.stderr, su, chrootCmd)
        if (unmountAfter || !parsed.ok) {
            unmountChrootQuietly()
        }
        return parsed
    }

    fun killChrootProcessQuietly(hostPid: Int) {
        val su = detectSuBinary() ?: return
        val script = RootChrootSupport.buildKillRootfsProcessScript(rootfs.absolutePath, hostPid)
        runCatching {
            val proc = ProcessBuilder(listOf(su, "-c", script)).redirectErrorStream(false).start()
            captureProcess(proc, timeoutSec = 5)
        }
    }

    fun fixChrootOwnershipQuietly() {
        val su = detectSuBinary() ?: return
        val uid = AndroidProcess.myUid()
        if (uid < 10_000) return
        val script = RootChrootSupport.buildFixOwnershipScript(rootfs.absolutePath, uid)
        runCatching {
            val proc = ProcessBuilder(listOf(su, "-c", script)).redirectErrorStream(false).start()
            captureProcess(proc, timeoutSec = 5)
        }
    }

    fun unmountChrootQuietly() {
        val su = detectSuBinary() ?: return
        val script = RootChrootSupport.buildUnmountScript(rootfs.absolutePath)
        runCatching {
            val proc = ProcessBuilder(listOf(su, "-c", script)).redirectErrorStream(false).start()
            captureProcess(proc, timeoutSec = 8)
        }
    }

    private fun captureProcess(proc: Process, timeoutSec: Long): Result {
        val out = StringBuilder()
        val err = StringBuilder()
        val tOut = Thread { runCatching { proc.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } }
        val tErr = Thread { runCatching { proc.errorStream.bufferedReader().forEachLine { err.appendLine(it) } } }
        tOut.start(); tErr.start()
        val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
        }
        tOut.join(2000); tErr.join(2000)
        val code = if (finished) proc.exitValue() else -1
        return Result(code, out.toString(), err.toString())
    }

    data class Result(val exitCode: Int, val stdout: String, val stderr: String)

    companion object {
        private const val TAG = "DSHN-Container"

        /**
         * AOSP added `clone3(435)` to `SECCOMP_ALLOWLIST_COMMON.TXT` starting in Android 15 (API 35).
         * On Android 11–14 (API 30–34), `SECCOMP_RET_TRAP` kills glibc `pthread_create()` with
         * `SIGSYS` (`exit=159`) while signals are masked; opt into `bxroot`'s `MOV_X0_ENOSYS`
         * livepatch so glibc falls back cleanly to allowlisted `clone(2)`.
         */
        internal fun shouldPatchClone3ForSdk(sdkInt: Int): Boolean =
            sdkInt in 1 until 35
    }
}
