package dev.dshn.app.runtime

import java.io.File

/**
 * Pure-JVM helpers for running the bundled Ubuntu 24.04 rootfs via real Linux `chroot`
 * on Rooted Android devices (KernelSU / Magisk / APatch / standard `su`).
 *
 * Security invariants:
 * - Every path, env entry, and argument interpolated into the `su -c` script is strictly
 *   POSIX single-quoted ([shellSingleQuote]).
 * - Bind sources are limited to `/dev`, `/dev/pts`, `/proc`, `/sys`, the app-private bridge
 *   directory, and an optional explicit user workspace; `files/security` and `/data/adb` are
 *   always rejected.
 * - Unmount runs strictly in reverse order on exact `/proc/mounts` prefix matches before
 *   any rootfs replacement or cleanup.
 */
object RootChrootSupport {
    val STANDARD_SU_PATHS: List<String> = listOf(
        "/data/adb/ksu/bin/su",
        "/data/adb/magisk/su",
        "/data/adb/ap/bin/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su"
    )

    val STANDARD_CHROOT_CANDIDATES: List<List<String>> = listOf(
        listOf("/system/bin/chroot"),
        listOf("/system/xbin/chroot"),
        listOf("/vendor/bin/chroot"),
        listOf("/sbin/chroot"),
        listOf("/data/adb/ksu/bin/busybox", "chroot"),
        listOf("/data/adb/magisk/busybox", "chroot")
    )

    private val BLOCKED_BIND_MARKERS = listOf(
        "files/security",
        "/data/adb",
        "secrets.enc",
        "adb_identity.enc",
        "agent_secrets.enc",
        "third_party_keys.enc",
        "deepseek_account.enc"
    )

    data class ChrootProbeResult(
        val ok: Boolean,
        val suBinary: String? = null,
        val chrootCommand: List<String> = emptyList(),
        val uidOutput: String = "",
        val seccompMode: String = "",
        val nodeVersion: String = "",
        val error: String? = null
    )

    fun detectSuBinary(
        customPath: String? = null,
        fileExists: (String) -> Boolean = { path -> File(path).let { it.exists() && it.isFile } },
        pathEnv: String = System.getenv("PATH").orEmpty()
    ): String? {
        val trimmed = customPath?.trim()
        if (!trimmed.isNullOrEmpty() && fileExists(trimmed)) return trimmed
        for (candidate in STANDARD_SU_PATHS) {
            if (fileExists(candidate)) return candidate
        }
        for (dir in pathEnv.split(':')) {
            if (dir.isBlank()) continue
            val candidate = "${dir.trimEnd('/')}/su"
            if (fileExists(candidate)) return candidate
        }
        return null
    }

    fun detectChrootCommand(
        fileExists: (String) -> Boolean = { path -> File(path).let { it.exists() && it.isFile } },
        pathEnv: String = System.getenv("PATH").orEmpty()
    ): List<String>? {
        for (candidate in STANDARD_CHROOT_CANDIDATES) {
            if (fileExists(candidate[0])) return candidate
        }
        for (dir in pathEnv.split(':')) {
            if (dir.isBlank()) continue
            val candidate = "${dir.trimEnd('/')}/chroot"
            if (fileExists(candidate)) return listOf(candidate)
        }
        return null
    }

    fun shellSingleQuote(value: String): String =
        "'" + value.replace("'", "'\"'\"'") + "'"

    fun isSafeBindSource(path: String?): Boolean {
        val raw = path?.trim().orEmpty()
        if (raw.isEmpty() || !raw.startsWith("/") || raw.indexOf('\u0000') >= 0) return false
        val norm = raw.replace('\\', '/').lowercase()
        if (norm.split('/').any { it == ".." }) return false
        return BLOCKED_BIND_MARKERS.none { norm.contains(it) }
    }

    fun hasActiveChrootMount(rootfsPath: String, procMountsText: String): Boolean {
        val prefix = rootfsPath.trimEnd('/') + "/"
        return procMountsText.lineSequence().any { line ->
            val cols = line.split(' ')
            cols.size >= 2 && cols[1].startsWith(prefix)
        }
    }

    private fun busyboxMountHelper(): String = """
        BB_MOUNT=""
        for bb in /data/adb/ksu/bin/busybox /data/adb/magisk/busybox /data/adb/ap/busybox; do
          if [ -x "${'$'}bb" ]; then BB_MOUNT="${'$'}bb mount"; break; fi
        done
        make_private() {
          target="${'$'}1"
          if [ -n "${'$'}BB_MOUNT" ]; then
            ${'$'}BB_MOUNT --make-rprivate "${'$'}target" 2>/dev/null || ${'$'}BB_MOUNT --make-rslave "${'$'}target" 2>/dev/null || true
          else
            mount --make-rprivate "${'$'}target" 2>/dev/null || mount --make-rslave "${'$'}target" 2>/dev/null || true
          fi
        }
    """.trimIndent()

    fun buildMountScript(
        rootfsPath: String,
        bridgeDirPath: String,
        extraWorkspaceBind: String? = null
    ): String {
        val r = shellSingleQuote(rootfsPath.trimEnd('/'))
        val b = shellSingleQuote(bridgeDirPath.trimEnd('/'))
        val safeWs = extraWorkspaceBind?.trim()?.takeIf { isSafeBindSource(it) }
        val wsBlock = if (safeWs != null) {
            val w = shellSingleQuote(safeWs.trimEnd('/'))
            """
            if [ -d $w ]; then
              mkdir -p "${'$'}ROOTFS/mnt/workspace"
              if ! is_mounted "${'$'}ROOTFS/mnt/workspace"; then
                mount --bind $w "${'$'}ROOTFS/mnt/workspace" || exit 114
                make_private "${'$'}ROOTFS/mnt/workspace"
              fi
            fi
            """.trimIndent()
        } else {
            ""
        }

        return """
            ROOTFS=$r
            BRIDGE=$b
            if [ ! -x "${'$'}ROOTFS/bin/sh" ]; then
              echo "DSHN_CHROOT_ERR: rootfs missing /bin/sh" >&2
              exit 111
            fi
            is_mounted() {
              awk -v target="${'$'}1" '${'$'}2 == target { found=1 } END { exit (found ? 0 : 1) }' /proc/mounts
            }
            ${busyboxMountHelper()}
            mkdir -p "${'$'}ROOTFS/dev" "${'$'}ROOTFS/proc" "${'$'}ROOTFS/sys" "${'$'}ROOTFS/run/dshn-bridge" "${'$'}ROOTFS/tmp" "${'$'}ROOTFS/root"
            chmod 1777 "${'$'}ROOTFS/tmp" 2>/dev/null || true
            if ! is_mounted "${'$'}ROOTFS/dev"; then
              mount --bind /dev "${'$'}ROOTFS/dev" || exit 112
              make_private "${'$'}ROOTFS/dev"
            fi
            if [ -d "${'$'}ROOTFS/dev/pts" ] && ! is_mounted "${'$'}ROOTFS/dev/pts"; then
              mount --bind /dev/pts "${'$'}ROOTFS/dev/pts" || exit 112
              make_private "${'$'}ROOTFS/dev/pts"
            fi
            # Only mount tmpfs on /dev/shm if it already exists (never mkdir inside shared host /dev).
            if [ -d "${'$'}ROOTFS/dev/shm" ] && ! is_mounted "${'$'}ROOTFS/dev/shm"; then
              mount -t tmpfs -o mode=1777,nosuid,nodev tmpfs "${'$'}ROOTFS/dev/shm" || true
              make_private "${'$'}ROOTFS/dev/shm"
            fi
            if ! is_mounted "${'$'}ROOTFS/proc"; then
              mount -t proc proc "${'$'}ROOTFS/proc" || mount --bind /proc "${'$'}ROOTFS/proc" || exit 112
              make_private "${'$'}ROOTFS/proc"
            fi
            if ! is_mounted "${'$'}ROOTFS/sys"; then
              mount --bind /sys "${'$'}ROOTFS/sys" || exit 112
              make_private "${'$'}ROOTFS/sys"
            fi
            if [ -d "${'$'}BRIDGE" ] && ! is_mounted "${'$'}ROOTFS/run/dshn-bridge"; then
              mount --bind "${'$'}BRIDGE" "${'$'}ROOTFS/run/dshn-bridge" || exit 113
              make_private "${'$'}ROOTFS/run/dshn-bridge"
            fi
            $wsBlock
        """.trimIndent()
    }

    fun buildUnmountScript(rootfsPath: String): String {
        val r = shellSingleQuote(rootfsPath.trimEnd('/'))
        return """
            ROOTFS=$r
            is_mounted() {
              awk -v target="${'$'}1" '${'$'}2 == target { found=1 } END { exit (found ? 0 : 1) }' /proc/mounts
            }
            for rel in mnt/workspace run/dshn-bridge sys proc dev/shm dev/pts dev; do
              t="${'$'}ROOTFS/${'$'}rel"
              if is_mounted "${'$'}t"; then
                umount "${'$'}t" 2>/dev/null || umount -l "${'$'}t" 2>/dev/null || true
              fi
            done
        """.trimIndent()
    }

    fun buildChrootExecScript(
        rootfsPath: String,
        bridgeDirPath: String,
        chrootCommand: List<String>,
        guestExe: String,
        guestArgs: List<String>,
        cwd: String,
        env: Map<String, String>,
        extraWorkspaceBind: String? = null
    ): String {
        require(chrootCommand.isNotEmpty()) { "chrootCommand must not be empty" }
        val mountPart = buildMountScript(rootfsPath, bridgeDirPath, extraWorkspaceBind)
        val chrootPart = chrootCommand.joinToString(" ") { shellSingleQuote(it) }
        val envParts = env.entries.joinToString(" ") { (k, v) ->
            shellSingleQuote("$k=$v")
        }
        val safeCwd = cwd.trim().takeIf { it.startsWith("/") && !it.contains('\u0000') } ?: "/root"
        val execArgs = buildList {
            add("/bin/sh")
            add("-c")
            add("cd ${shellSingleQuote(safeCwd)} 2>/dev/null || cd /root; exec \"\$@\"")
            add("--")
            add(guestExe)
            addAll(guestArgs)
        }.joinToString(" ") { shellSingleQuote(it) }

        return buildString {
            append(mountPart)
            append('\n')
            append("exec ")
            append(chrootPart)
            append(' ')
            append(shellSingleQuote(rootfsPath.trimEnd('/')))
            append(" /usr/bin/env -i ")
            if (envParts.isNotEmpty()) {
                append(envParts)
                append(' ')
            }
            append(execArgs)
        }
    }

    /**
     * Restores ownership of app-shared DSH config/session dirs back to the Android app UID
     * after a `uid=0` chroot run so switching back to `bxroot` or syncing keys never hits EACCES.
     */
    fun buildFixOwnershipScript(rootfsPath: String, appUid: Int): String {
        if (appUid < 10_000) return "exit 0"
        val r = shellSingleQuote(rootfsPath.trimEnd('/'))
        return """
            ROOTFS=$r
            is_mounted() {
              awk -v target="${'$'}1" '${'$'}2 == target { found=1 } END { exit (found ? 0 : 1) }' /proc/mounts
            }
            for rel in root tmp opt/dshn; do
              d="${'$'}ROOTFS/${'$'}rel"
              if [ -d "${'$'}d" ] && ! is_mounted "${'$'}d"; then
                chown -hR $appUid:$appUid "${'$'}d" 2>/dev/null || true
              fi
            done
            if [ -f "${'$'}ROOTFS/etc/resolv.conf" ] && ! is_mounted "${'$'}ROOTFS/etc/resolv.conf"; then
              chown -h $appUid:$appUid "${'$'}ROOTFS/etc/resolv.conf" 2>/dev/null || true
            fi
            if [ -d "${'$'}ROOTFS/opt/node24" ] && ! is_mounted "${'$'}ROOTFS/opt/node24"; then
              BB_FIND=""
              for bb in /data/adb/ksu/bin/busybox /data/adb/magisk/busybox /data/adb/ap/busybox; do
                if [ -x "${'$'}bb" ]; then BB_FIND="${'$'}bb find"; break; fi
              done
              if [ -n "${'$'}BB_FIND" ]; then
                ${'$'}BB_FIND "${'$'}ROOTFS/opt/node24" -xdev ! -user $appUid -exec chown -h $appUid:$appUid {} + 2>/dev/null || true
              else
                find "${'$'}ROOTFS/opt/node24" ! -user $appUid -exec chown -h $appUid:$appUid {} + 2>/dev/null || true
              fi
            fi
        """.trimIndent()
    }

    fun buildKillRootfsProcessScript(rootfsPath: String, rootPid: Int): String {
        val r = shellSingleQuote(rootfsPath.trimEnd('/'))
        val pidClause = if (rootPid > 1) {
            """
            kill_tree() {
              p="${'$'}1"
              for c in $(awk -v pp="${'$'}p" '${'$'}4 == pp { print ${'$'}1 }' /proc/[0-9]*/stat 2>/dev/null); do
                kill_tree "${'$'}c"
              done
              kill -9 "${'$'}p" 2>/dev/null || true
            }
            if [ -d "/proc/$rootPid" ]; then
              kill_tree $rootPid
            fi
            """.trimIndent()
        } else {
            ""
        }
        return """
            $pidClause
            ROOTFS=$r
            for pdir in /proc/[0-9]*; do
              pid="${'$'}{pdir#/proc/}"
              rt=$(readlink "${'$'}pdir/root" 2>/dev/null || true)
              if [ "${'$'}rt" = "${'$'}ROOTFS" ]; then
                kill -TERM "${'$'}pid" 2>/dev/null || true
              fi
            done
            sleep 0.2
            for pdir in /proc/[0-9]*; do
              pid="${'$'}{pdir#/proc/}"
              rt=$(readlink "${'$'}pdir/root" 2>/dev/null || true)
              if [ "${'$'}rt" = "${'$'}ROOTFS" ]; then
                kill -9 "${'$'}pid" 2>/dev/null || true
              fi
            done
        """.trimIndent()
    }

    fun buildProbeScript(
        rootfsPath: String,
        bridgeDirPath: String,
        chrootCommand: List<String>
    ): String = buildChrootExecScript(
        rootfsPath = rootfsPath,
        bridgeDirPath = bridgeDirPath,
        chrootCommand = chrootCommand,
        guestExe = "/bin/sh",
        guestArgs = listOf(
            "-c",
            "echo ID=\$(id); echo SECCOMP=\$(awk '/^Seccomp:/{print \$2}' /proc/self/status 2>/dev/null || echo ?); echo NODE=\$(/opt/node24/bin/node --version 2>/dev/null || echo missing)"
        ),
        cwd = "/root",
        env = mapOf(
            "PATH" to "/opt/node24/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "HOME" to "/root"
        )
    )

    fun parseProbeOutput(
        exitCode: Int,
        stdout: String,
        stderr: String,
        suBinary: String,
        chrootCommand: List<String>
    ): ChrootProbeResult {
        val idLine = stdout.lineSequence().firstOrNull { it.startsWith("ID=") }?.removePrefix("ID=")?.trim().orEmpty()
        val seccomp = stdout.lineSequence().firstOrNull { it.startsWith("SECCOMP=") }?.removePrefix("SECCOMP=")?.trim().orEmpty()
        val node = stdout.lineSequence().firstOrNull { it.startsWith("NODE=") }?.removePrefix("NODE=")?.trim().orEmpty()
        val isRoot = Regex("""\buid=0\b""").containsMatchIn(idLine)
        return if (exitCode == 0 && isRoot) {
            ChrootProbeResult(
                ok = true,
                suBinary = suBinary,
                chrootCommand = chrootCommand,
                uidOutput = idLine,
                seccompMode = seccomp,
                nodeVersion = node,
                error = null
            )
        } else {
            val detail = stderr.trim().ifBlank { stdout.trim() }.ifBlank { "exit=$exitCode" }.take(300)
            ChrootProbeResult(
                ok = false,
                suBinary = suBinary,
                chrootCommand = chrootCommand,
                uidOutput = idLine,
                seccompMode = seccomp,
                nodeVersion = node,
                error = ErrorLocalizer.localize(detail, isZh = true)
            )
        }
    }
}
