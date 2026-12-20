package dev.dshn.app.security

/**
 * Denylist-based (blacklist) security policy for Wireless ADB bridge commands (`device_adb_exec`).
 *
 * Design philosophy:
 * - Permits standard Android shell commands, framework tools (`pm`, `am`, `dumpsys`, `cmd`, `wm`,
 *   `settings`, `input`, `uiautomator`, `screencap`, `screenrecord`, `logcat`, `svc`, `appops`,
 *   `device_config`, `content`, `ime`, POSIX utilities, etc.), and transparent `sh -c` pipelines
 *   (`dumpsys ... | grep ...`) out of the box.
 * - Hard-blocks privilege escalation (`su`/`magisk`/`ksud`), power/bootloader disruption (`reboot`,
 *   `shutdown`, `fastboot`, `stop`), partition/filesystem destruction (`mkfs`, `mount`, `dd of=/dev/block`),
 *   catastrophic or user-media bulk deletion (`rm -rf /`, `/sdcard`, `/sdcard/DCIM`, etc.), lockscreen
 *   credential tampering (`locksettings`), ADB self-lockout (`adb_enabled 0`), killing/wiping DSHN or
 *   critical Android system services, and access to DSHN's encrypted security/audit files.
 */
object AdbArgvPolicy {
    sealed interface PolicyDecision {
        data class Allowed(val argv: List<String>, val shellCommand: String) : PolicyDecision
        data class Blocked(val reason: String) : PolicyDecision
    }

    private const val MAX_ARGV_SIZE = 64
    private const val MAX_COMMAND_CHARS = 8192

    private val SHELL_BINARIES = setOf("sh", "mksh", "ash", "dash", "bash", "zsh", "ksh")

    private val TRANSPARENT_WRAPPERS = setOf(
        "toybox", "busybox", "env", "nohup", "nice", "time", "stdbuf"
    )

    private val PRIVILEGE_ESCALATION_BINARIES = setOf(
        "su", "sudo", "magisk", "magiskpolicy", "supolicy", "ksud", "apd",
        "chroot", "nsenter", "unshare"
    )

    private val DYNAMIC_EVAL_BINARIES = setOf("eval", "exec", "source", ".")

    private val POWER_AND_BOOT_BINARIES = setOf(
        "reboot", "poweroff", "halt", "shutdown", "fastboot", "recovery", "stop", "restart"
    )

    private val PARTITION_AND_SYSTEM_MUTATION_BINARIES = setOf(
        "mkfs", "mke2fs", "mkfs.ext4", "mkfs.f2fs", "mkfs.vfat", "mkfs.exfat", "newfs_msdos",
        "fsck", "e2fsck", "fsck.f2fs", "flash_image", "erase_image", "wipe", "format",
        "fdisk", "sfdisk", "sgdisk", "gdisk", "parted", "blockdev", "losetup",
        "mount", "umount", "remount", "insmod", "rmmod", "modprobe", "setenforce",
        "locksettings"
    )

    private val PROTECTED_DSHN_MARKERS = listOf(
        "dev.dshn.app/files/security",
        "dev.dshn.app.alpha/files/security",
        "secrets.enc",
        "adb_identity.enc",
        "audit.jsonl",
        ".credentials.yaml"
    )

    private val RAW_DEVICE_PATH_MARKERS = listOf(
        "/dev/block",
        "/dev/mtd",
        "/dev/mem",
        "/dev/kmem"
    )

    private val FACTORY_RESET_MARKERS = listOf(
        "android.intent.action.master_clear",
        "android.intent.action.factory_reset",
        "master_clear_notification",
        "--wipe_data",
        "--wipe_cache"
    )

    private val POWER_INTENT_MARKERS = listOf(
        "android.intent.action.reboot",
        "android.intent.action.action_request_shutdown",
        "com.android.internal.intent.action.request_shutdown",
        "android.intent.action.action_shutdown"
    )

    private val PROTECTED_PACKAGES = setOf(
        "dev.dshn.app",
        "dev.dshn.app.alpha",
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.shell",
        "com.android.phone",
        "com.android.nfc",
        "com.android.bluetooth"
    )

    private val PROTECTED_PROCESS_NAMES = setOf(
        "adbd",
        "zygote",
        "zygote64",
        "system_server",
        "surfaceflinger",
        "servicemanager",
        "init",
        "dev.dshn.app",
        "dev.dshn.app.alpha",
        "dev.dshn.app:runtime",
        "dev.dshn.app.alpha:runtime"
    )

    private val PROTECTED_DELETE_EXACT_DIRS = setOf(
        "/",
        "/system", "/vendor", "/product", "/apex", "/boot", "/odm", "/oem",
        "/etc", "/proc", "/sys", "/dev", "/mnt", "/data", "/data/local", "/data/local/tmp",
        "/storage", "/storage/emulated", "/storage/emulated/0", "/sdcard",
        "/sdcard/dcim", "/sdcard/pictures", "/sdcard/movies", "/sdcard/music",
        "/sdcard/documents", "/sdcard/download", "/sdcard/android",
        "/storage/emulated/0/dcim", "/storage/emulated/0/pictures", "/storage/emulated/0/movies",
        "/storage/emulated/0/music", "/storage/emulated/0/documents", "/storage/emulated/0/download",
        "/storage/emulated/0/android"
    )

    private val PROTECTED_DELETE_PREFIXES = listOf(
        "/system/", "/vendor/", "/product/", "/apex/", "/boot/", "/odm/",
        "/proc/", "/sys/", "/dev/",
        "/data/data/", "/data/user/", "/data/user_de/", "/data/app/", "/data/system/", "/data/misc/"
    )

    private val ENV_ASSIGNMENT_REGEX = Regex("""^[A-Za-z_][A-Za-z0-9_]*=.*$""")
    private val SHELL_OPERATOR_HINT_REGEX = Regex("""[|;&<>`\n]""")

    fun evaluate(rawArgv: List<String>): PolicyDecision {
        if (rawArgv.isEmpty() || rawArgv[0].isBlank()) {
            return blocked("Empty argv")
        }
        if (rawArgv.size > MAX_ARGV_SIZE) {
            return blocked("Too many arguments (${rawArgv.size} > $MAX_ARGV_SIZE)")
        }
        var totalChars = 0
        for (arg in rawArgv) {
            if (arg.indexOf('\u0000') >= 0) {
                return blocked("Disallowed NUL control character in argument")
            }
            totalChars += arg.length
            if (totalChars > MAX_COMMAND_CHARS) {
                return blocked("Command exceeds maximum length ($MAX_COMMAND_CHARS chars)")
            }
            checkGlobalMarkers(arg)?.let { return blocked(it) }
        }

        val firstBin = rawArgv[0].trim().substringAfterLast('/')

        // Mode A1: Explicit `sh -c "<script>"`
        if (firstBin in SHELL_BINARIES) {
            if (rawArgv.size != 3 || rawArgv[1] != "-c" || rawArgv[2].isBlank()) {
                return blocked("Shell invocation '$firstBin' only permits '$firstBin -c <command>' (interactive stdin shells are blocked)")
            }
            val script = rawArgv[2].trim()
            val err = validateShellScript(script)
            return if (err == null) {
                PolicyDecision.Allowed(rawArgv, script)
            } else {
                blocked(err)
            }
        }

        // Mode A2: Single-string command line passed as a 1-element argv (e.g. ["dumpsys window | grep mCurrentFocus"])
        if (rawArgv.size == 1 && (rawArgv[0].any { it.isWhitespace() } || SHELL_OPERATOR_HINT_REGEX.containsMatchIn(rawArgv[0]))) {
            val script = rawArgv[0].trim()
            val err = validateShellScript(script)
            return if (err == null) {
                PolicyDecision.Allowed(rawArgv, script)
            } else {
                blocked(err)
            }
        }

        // Mode B: Structured argv array (every argument is POSIX single-quoted on the wire)
        if (rawArgv[0].indexOf('\n') >= 0 || rawArgv[0].indexOf('\r') >= 0) {
            return blocked("Disallowed newline in command binary name")
        }
        val err = validateSingleCommand(rawArgv)
        return if (err == null) {
            PolicyDecision.Allowed(rawArgv, formatShellCommand(rawArgv))
        } else {
            blocked(err)
        }
    }

    fun formatShellCommand(argv: List<String>): String =
        argv.joinToString(" ") { arg ->
            "'" + arg.replace("'", "'\"'\"'") + "'"
        }

    private fun checkGlobalMarkers(text: String): String? {
        val lower = text.lowercase()
        for (marker in PROTECTED_DSHN_MARKERS) {
            if (lower.contains(marker)) {
                return "Access to DSHN protected security/credential path '$marker' is blocked"
            }
        }
        for (devMarker in RAW_DEVICE_PATH_MARKERS) {
            if (lower.contains(devMarker)) {
                return "Direct access to raw device node '$devMarker' is blocked"
            }
        }
        for (resetMarker in FACTORY_RESET_MARKERS) {
            if (lower.contains(resetMarker)) {
                return "Factory-reset / data-wipe marker '$resetMarker' is blocked"
            }
        }
        for (powerMarker in POWER_INTENT_MARKERS) {
            if (lower.contains(powerMarker)) {
                return "Power/shutdown intent marker '$powerMarker' is blocked"
            }
        }
        return null
    }

    /**
     * Parses a shell command line / pipeline into unquoted segments, rejects dynamic command
     * substitution (`$(...)`, `` `...` ``, `${...}`, `$'...'`, `<(...)`), blocks nested shell
     * execution inside pipelines (e.g. `base64 -d | sh`), checks redirection targets, and runs
     * every command segment through [validateSingleCommand].
     */
    private fun validateShellScript(script: String): String? {
        checkGlobalMarkers(script)?.let { return it }
        val segments = splitShellSegments(script)
            .getOrElse { return it.message ?: "Malformed shell syntax" }
        if (segments.isEmpty()) {
            return "Empty shell command"
        }
        for (seg in segments) {
            if (seg.tokens.isEmpty()) continue
            for (redirTarget in seg.redirectionTargets) {
                val cleanTarget = redirTarget.trim()
                if (cleanTarget.startsWith("/dev/") && cleanTarget != "/dev/null" && cleanTarget != "/dev/stdout" && cleanTarget != "/dev/stderr") {
                    return "Redirection to device node '$cleanTarget' is blocked"
                }
                if (isProtectedSystemWritePath(cleanTarget)) {
                    return "Redirection write to protected path '$cleanTarget' is blocked"
                }
            }
            val headBin = unwrapCommandTokens(seg.tokens).firstOrNull()?.substringAfterLast('/') ?: continue
            if (headBin in SHELL_BINARIES) {
                return "Nested shell '$headBin' inside shell pipeline is blocked"
            }
            validateSingleCommand(seg.tokens)?.let { return it }
        }
        return null
    }

    private fun isProtectedSystemWritePath(path: String): Boolean {
        val norm = normalizePath(path).lowercase()
        return PROTECTED_DELETE_PREFIXES.any { norm.startsWith(it) } ||
            norm == "/system" || norm == "/vendor" || norm == "/boot" || norm == "/product"
    }

    private fun unwrapCommandTokens(tokens: List<String>): List<String> {
        var idx = 0
        while (idx < tokens.size) {
            val tok = tokens[idx]
            if (ENV_ASSIGNMENT_REGEX.matches(tok) && idx + 1 < tokens.size) {
                idx++
                continue
            }
            val bin = tok.substringAfterLast('/')
            if (bin == "timeout") {
                idx++
                while (idx < tokens.size && tokens[idx].startsWith("-")) {
                    // flags like -k 5 or -s TERM or --preserve-status
                    val flag = tokens[idx]
                    idx++
                    if ((flag == "-k" || flag == "-s") && idx < tokens.size) idx++
                }
                if (idx < tokens.size) idx++ // duration token
                continue
            }
            if (bin in TRANSPARENT_WRAPPERS) {
                idx++
                while (idx < tokens.size && tokens[idx].startsWith("-")) {
                    val flag = tokens[idx]
                    idx++
                    if (bin == "nice" && flag == "-n" && idx < tokens.size) idx++
                }
                continue
            }
            break
        }
        return if (idx < tokens.size) tokens.subList(idx, tokens.size) else emptyList()
    }

    private fun validateSingleCommand(rawTokens: List<String>): String? {
        val tokens = unwrapCommandTokens(rawTokens)
        if (tokens.isEmpty()) {
            val fallback = rawTokens.lastOrNull()?.substringAfterLast('/').orEmpty()
            if (fallback in DYNAMIC_EVAL_BINARIES || fallback in PRIVILEGE_ESCALATION_BINARIES) {
                return "Command '$fallback' is in ADB blacklist"
            }
            return null
        }

        val rawBin = tokens[0].trim()
        if (rawBin.isEmpty()) return "Empty command binary"
        if (rawBin.contains('$') || rawBin.contains('`')) {
            return "Dynamic variable/command substitution in binary name '$rawBin' is blocked"
        }

        val cmd = rawBin.substringAfterLast('/')
        val lowerCmd = cmd.lowercase()

        if (lowerCmd in PRIVILEGE_ESCALATION_BINARIES) {
            return "Privilege-escalation command '$cmd' is in ADB blacklist (use Root Bridge if authorized)"
        }
        if (lowerCmd in DYNAMIC_EVAL_BINARIES) {
            return "Dynamic shell evaluation '$cmd' is in ADB blacklist"
        }
        if (lowerCmd in POWER_AND_BOOT_BINARIES) {
            return "Power/bootloader disruption command '$cmd' is in ADB blacklist"
        }
        if (lowerCmd in PARTITION_AND_SYSTEM_MUTATION_BINARIES) {
            return "Partition/system mutation command '$cmd' is in ADB blacklist"
        }

        return when (lowerCmd) {
            "svc" -> validateSvc(tokens)
            "setprop" -> validateSetprop(tokens)
            "dd" -> validateDd(tokens)
            "rm", "rmdir", "unlink" -> validateRm(tokens)
            "find" -> validateFind(tokens)
            "pm" -> validatePm(tokens)
            "am" -> validateAm(tokens)
            "cmd" -> validateCmd(tokens)
            "settings" -> validateSettings(tokens)
            "content" -> validateContent(tokens)
            "kill", "killall", "pkill" -> validateKill(lowerCmd, tokens)
            "run-as" -> validateRunAs(tokens)
            "dpm" -> validateDpm(tokens)
            "sm" -> validateSm(tokens)
            "vdc" -> validateVdc(tokens)
            else -> null
        }
    }

    private fun validateSvc(tokens: List<String>): String? {
        val domain = tokens.getOrNull(1)?.lowercase()
        val action = tokens.getOrNull(2)?.lowercase()
        if (domain == "power" && (action == "reboot" || action == "shutdown")) {
            return "'svc power $action' is in ADB blacklist"
        }
        return null
    }

    private fun validateSetprop(tokens: List<String>): String? {
        val prop = tokens.getOrNull(1)?.lowercase() ?: return null
        val value = tokens.getOrNull(2)?.lowercase().orEmpty()
        if (prop.startsWith("sys.powerctl") || prop.startsWith("ctl.stop") || prop.startsWith("ctl.restart")) {
            return "'setprop $prop' is in ADB blacklist"
        }
        if (prop == "persist.sys.usb.config" && !value.contains("adb")) {
            return "Removing 'adb' from persist.sys.usb.config is blocked to prevent self-lockout"
        }
        if (prop == "sys.usb.config" && !value.contains("adb")) {
            return "Removing 'adb' from sys.usb.config is blocked to prevent self-lockout"
        }
        if ((prop == "service.adb.tcp.port" || prop == "persist.adb.tcp.port") && value == "-1") {
            return "Disabling ADB TCP port via '$prop=$value' is blocked to prevent self-lockout"
        }
        return null
    }

    private fun validateDd(tokens: List<String>): String? {
        for (arg in tokens.drop(1)) {
            val lower = arg.lowercase()
            if (lower.startsWith("of=/dev/") && lower != "of=/dev/null" && lower != "of=/dev/stdout" && lower != "of=/dev/stderr") {
                return "Writing to device node '$arg' via dd is in ADB blacklist"
            }
            if (lower.startsWith("of=/system") || lower.startsWith("of=/vendor") || lower.startsWith("of=/boot")) {
                return "Writing to system partition '$arg' via dd is in ADB blacklist"
            }
        }
        return null
    }

    private fun validateRm(tokens: List<String>): String? {
        val targets = tokens.drop(1).filter { !it.startsWith("-") || it == "--" }
            .filter { it != "--" }
        if (targets.isEmpty()) return null
        for (target in targets) {
            if (isCatastrophicDeleteTarget(target)) {
                return "Deleting protected or top-level storage path '$target' is in ADB blacklist"
            }
        }
        return null
    }

    private fun validateFind(tokens: List<String>): String? {
        val lowerTokens = tokens.map { it.lowercase() }
        val deletes = "-delete" in lowerTokens ||
            (lowerTokens.contains("-exec") && lowerTokens.contains("rm"))
        if (!deletes) return null
        val searchRoots = tokens.drop(1).takeWhile { !it.startsWith("-") }
        if (searchRoots.isEmpty()) {
            return "'find . -delete' without explicit safe subdirectory is in ADB blacklist"
        }
        for (root in searchRoots) {
            if (isCatastrophicDeleteTarget(root)) {
                return "Bulk 'find $root -delete' on protected or top-level path is in ADB blacklist"
            }
        }
        return null
    }

    private fun isCatastrophicDeleteTarget(rawPath: String): Boolean {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || trimmed == "*" || trimmed == "./*") {
            return true
        }
        if (trimmed.contains("/../") || trimmed.startsWith("../") || trimmed.endsWith("/..")) {
            return true
        }
        val norm = normalizePath(trimmed).lowercase()
        if (norm in PROTECTED_DELETE_EXACT_DIRS) return true
        // Block wildcard wipe directly inside protected top-level dirs (e.g. /sdcard/*, /sdcard/DCIM/*, /*)
        if (norm.endsWith("/*")) {
            val parent = norm.removeSuffix("/*").ifEmpty { "/" }
            if (parent in PROTECTED_DELETE_EXACT_DIRS) return true
        }
        if (PROTECTED_DELETE_PREFIXES.any { norm.startsWith(it) }) return true
        return false
    }

    private fun normalizePath(rawPath: String): String {
        val collapsed = rawPath.trim().replace(Regex("/+"), "/")
        return if (collapsed.length > 1) collapsed.trimEnd('/') else collapsed
    }

    private fun isProtectedPackage(pkg: String): Boolean {
        val clean = pkg.trim().lowercase()
        return clean in PROTECTED_PACKAGES || clean.startsWith("com.android.providers.")
    }

    private fun validatePm(tokens: List<String>): String? {
        val sub = tokens.getOrNull(1)?.lowercase() ?: return null
        val destructiveSubs = setOf(
            "uninstall", "clear", "disable", "disable-user", "disable-until-used", "suspend", "hide"
        )
        if (sub in destructiveSubs) {
            for (arg in tokens.drop(2)) {
                if (!arg.startsWith("-") && isProtectedPackage(arg)) {
                    return "'pm $sub $arg' targeting DSHN or core Android package is in ADB blacklist"
                }
            }
        }
        return null
    }

    private fun validateAm(tokens: List<String>): String? {
        val sub = tokens.getOrNull(1)?.lowercase() ?: return null
        if (sub == "force-stop" || sub == "kill" || sub == "crash" || sub == "stop-app") {
            for (arg in tokens.drop(2)) {
                if (!arg.startsWith("-") && isProtectedPackage(arg)) {
                    return "'am $sub $arg' targeting DSHN or core Android package is in ADB blacklist"
                }
            }
        }
        return null
    }

    private fun validateCmd(tokens: List<String>): String? {
        val service = tokens.getOrNull(1)?.lowercase() ?: return null
        val action = tokens.getOrNull(2)?.lowercase().orEmpty()
        if (service == "lock_settings") {
            return "'cmd lock_settings' is in ADB blacklist"
        }
        if (service == "recovery") {
            return "'cmd recovery' is in ADB blacklist"
        }
        if (service == "power" && (action == "reboot" || action == "shutdown")) {
            return "'cmd power $action' is in ADB blacklist"
        }
        if (service == "device_policy" && action in setOf("wipe-data", "reset-password", "clear-freeze-period")) {
            return "'cmd device_policy $action' is in ADB blacklist"
        }
        if (service == "package" && action in setOf("uninstall", "clear", "disable", "disable-user", "disable-until-used", "suspend", "hide")) {
            for (arg in tokens.drop(3)) {
                if (!arg.startsWith("-") && isProtectedPackage(arg)) {
                    return "'cmd package $action $arg' targeting protected package is in ADB blacklist"
                }
            }
        }
        if (service == "activity" && action in setOf("force-stop", "kill", "crash", "stop-app")) {
            for (arg in tokens.drop(3)) {
                if (!arg.startsWith("-") && isProtectedPackage(arg)) {
                    return "'cmd activity $action $arg' targeting protected package is in ADB blacklist"
                }
            }
        }
        return null
    }

    private fun validateSettings(tokens: List<String>): String? {
        val positional = extractSettingsPositionals(tokens.drop(1))
        val action = positional.getOrNull(0)?.lowercase() ?: return null
        val ns = positional.getOrNull(1)?.lowercase() ?: return null
        val key = positional.getOrNull(2)?.lowercase() ?: return null
        val value = positional.getOrNull(3)?.lowercase()

        val lockoutKeys = setOf("adb_enabled", "adb_wifi_enabled", "development_settings_enabled")
        if (ns == "global" && key in lockoutKeys) {
            val disables = value != null && (value == "0" || value == "false" || value.isBlank() || value == "null" || value.toIntOrNull() == 0)
            if (action == "delete" || action == "reset" || (action == "put" && disables)) {
                return "Disabling '$key' via ADB is blocked to prevent self-lockout"
            }
        }
        if (ns == "secure" && key == "enabled_accessibility_services") {
            if (action == "delete" || action == "reset" || (action == "put" && (value.isNullOrBlank() || value == "null"))) {
                return "Disabling '$key' via ADB is blocked to prevent accessibility self-lockout"
            }
        }
        return null
    }

    private fun extractSettingsPositionals(args: List<String>): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < args.size) {
            val a = args[i]
            if (a == "--user" && i + 1 < args.size) {
                i += 2
                continue
            }
            if (a.startsWith("--user=")) {
                i++
                continue
            }
            if (a == "--default" || a == "--tag") {
                i += if (a == "--tag" && i + 1 < args.size) 2 else 1
                continue
            }
            result.add(a)
            i++
        }
        return result
    }

    private fun validateContent(tokens: List<String>): String? {
        val action = tokens.getOrNull(1)?.lowercase() ?: return null
        if (action != "update" && action != "delete" && action != "insert") return null
        val joined = tokens.drop(2).joinToString(" ").lowercase()
        val targetsGlobalSettings = joined.contains("content://settings/global")
        val targetsSecureSettings = joined.contains("content://settings/secure")
        if (targetsGlobalSettings) {
            val lockoutKeys = listOf("adb_enabled", "adb_wifi_enabled", "development_settings_enabled")
            for (k in lockoutKeys) {
                if (joined.contains(k)) {
                    val setsOne = Regex("""value:[a-z]+:1(\s|$)""").containsMatchIn(joined)
                    if (action == "delete" || !setsOne) {
                        return "Mutating global setting '$k' via content provider is blocked to prevent self-lockout"
                    }
                }
            }
        }
        if (targetsSecureSettings && joined.contains("enabled_accessibility_services")) {
            if (action == "delete" || Regex("""value:[a-z]+:(\s|$|null)""").containsMatchIn(joined)) {
                return "Clearing 'enabled_accessibility_services' via content provider is blocked to prevent self-lockout"
            }
        }
        return null
    }

    private fun validateKill(cmd: String, tokens: List<String>): String? {
        val rawArgs = tokens.drop(1)
        val hasFullMatch = cmd == "pkill" && rawArgs.any { it == "-f" || (it.startsWith("-") && !it.startsWith("--") && 'f' in it) }
        val afterDoubleDash = rawArgs.indexOf("--")
        val targets = if (afterDoubleDash >= 0) {
            rawArgs.drop(afterDoubleDash + 1)
        } else {
            rawArgs.filter { !it.startsWith("-") || it == "-1" }
        }
        for (t in targets) {
            val lower = t.lowercase()
            if (t == "-1" || t == "1" || t == "0") {
                return "'$cmd $t' (killing init or all processes) is in ADB blacklist"
            }
            if (lower in PROTECTED_PROCESS_NAMES) {
                return "'$cmd $t' targeting critical process is in ADB blacklist"
            }
            if (cmd == "pkill" && hasFullMatch) {
                val protectedSubstrings = listOf("dshn", "adbd", "zygote", "system_server", "systemui", "surfaceflinger", "servicemanager", "init")
                if (protectedSubstrings.any { lower.contains(it) } || lower == "system") {
                    return "'pkill -f $t' matching critical process pattern is in ADB blacklist"
                }
            }
        }
        return null
    }

    private fun validateRunAs(tokens: List<String>): String? {
        val pkg = tokens.getOrNull(1)?.trim()?.lowercase() ?: return null
        if (pkg == "dev.dshn.app" || pkg == "dev.dshn.app.alpha") {
            return "'run-as $pkg' targeting DSHN app sandbox is in ADB blacklist"
        }
        return null
    }

    private fun validateDpm(tokens: List<String>): String? {
        val sub = tokens.getOrNull(1)?.lowercase() ?: return null
        if (sub in setOf("wipe-data", "reset-password", "clear-freeze-period")) {
            return "'dpm $sub' is in ADB blacklist"
        }
        return null
    }

    private fun validateSm(tokens: List<String>): String? {
        val sub = tokens.getOrNull(1)?.lowercase() ?: return null
        if (sub in setOf("format", "partition", "forget")) {
            return "'sm $sub' is in ADB blacklist"
        }
        return null
    }

    private fun validateVdc(tokens: List<String>): String? {
        val domain = tokens.getOrNull(1)?.lowercase() ?: return null
        val action = tokens.getOrNull(2)?.lowercase()
        if (domain == "cryptfs" || domain == "checkpoint" || (domain == "volume" && action == "format")) {
            return "'vdc $domain${if (action != null) " $action" else ""}' is in ADB blacklist"
        }
        return null
    }

    private data class ShellSegment(
        val tokens: List<String>,
        val redirectionTargets: List<String>
    )

    private fun splitShellSegments(script: String): Result<List<ShellSegment>> {
        val segments = mutableListOf<ShellSegment>()
        val curTokens = mutableListOf<String>()
        val curRedirs = mutableListOf<String>()
        val buf = StringBuilder()
        var tokenStarted = false
        var expectingRedirTarget = false
        var expectingInputRedirTarget = false
        var inSingle = false
        var inDouble = false
        var i = 0

        fun flushToken() {
            if (tokenStarted) {
                val tok = buf.toString()
                buf.setLength(0)
                tokenStarted = false
                if (expectingRedirTarget) {
                    curRedirs.add(tok)
                    expectingRedirTarget = false
                } else if (expectingInputRedirTarget) {
                    // Consume input redirection target without shifting it into command tokens[0]
                    expectingInputRedirTarget = false
                } else {
                    curTokens.add(tok)
                }
            }
        }

        fun flushSegment(): String? {
            flushToken()
            if (expectingRedirTarget || expectingInputRedirTarget) {
                return "Missing redirection target in shell command"
            }
            if (curTokens.isNotEmpty() || curRedirs.isNotEmpty()) {
                segments.add(ShellSegment(curTokens.toList(), curRedirs.toList()))
                curTokens.clear()
                curRedirs.clear()
            }
            return null
        }

        while (i < script.length) {
            val c = script[i]
            val next = script.getOrNull(i + 1)

            if (inSingle) {
                if (c == '\'') {
                    inSingle = false
                } else {
                    buf.append(c)
                }
                i++
                continue
            }

            if (inDouble) {
                when (c) {
                    '"' -> {
                        inDouble = false
                        i++
                    }
                    '`' -> return Result.failure(IllegalArgumentException("Backtick command substitution is blocked in ADB shell pipeline"))
                    '$' -> {
                        if (next == '(' || next == '{') {
                            return Result.failure(IllegalArgumentException("Command/parameter expansion '\$$next...' is blocked in ADB shell pipeline"))
                        }
                        buf.append(c)
                        i++
                    }
                    '\\' -> {
                        if (next != null) {
                            buf.append(next)
                            i += 2
                        } else {
                            return Result.failure(IllegalArgumentException("Trailing backslash in double-quoted string"))
                        }
                    }
                    else -> {
                        buf.append(c)
                        i++
                    }
                }
                continue
            }

            // Unquoted state
            when (c) {
                '\'' -> {
                    tokenStarted = true
                    inSingle = true
                    i++
                }
                '"' -> {
                    tokenStarted = true
                    inDouble = true
                    i++
                }
                '`' -> return Result.failure(IllegalArgumentException("Backtick command substitution is blocked in ADB shell pipeline"))
                '$' -> {
                    if (next == '(' || next == '{' || next == '\'') {
                        return Result.failure(IllegalArgumentException("Shell expansion '\$$next...' is blocked in ADB shell pipeline"))
                    }
                    tokenStarted = true
                    buf.append(c)
                    i++
                }
                '\\' -> {
                    if (next == null) {
                        return Result.failure(IllegalArgumentException("Trailing escape backslash in shell command"))
                    }
                    if (next == '\n') {
                        i += 2
                    } else {
                        tokenStarted = true
                        buf.append(next)
                        i += 2
                    }
                }
                '(', ')' -> {
                    return Result.failure(IllegalArgumentException("Subshell grouping '()' is blocked in ADB shell pipeline"))
                }
                ' ', '\t', '\r' -> {
                    flushToken()
                    i++
                }
                ';', '\n' -> {
                    flushSegment()?.let { return Result.failure(IllegalArgumentException(it)) }
                    i++
                }
                '|' -> {
                    flushSegment()?.let { return Result.failure(IllegalArgumentException(it)) }
                    i += if (next == '|' || next == '&') 2 else 1
                }
                '&' -> {
                    if (next == '&') {
                        flushSegment()?.let { return Result.failure(IllegalArgumentException(it)) }
                        i += 2
                    } else if (next == '>') {
                        flushToken()
                        expectingRedirTarget = true
                        i += if (script.getOrNull(i + 2) == '>') 3 else 2
                    } else {
                        // Backgrounding `&` at segment boundary splits segment cleanly
                        flushSegment()?.let { return Result.failure(IllegalArgumentException(it)) }
                        i++
                    }
                }
                '>' -> {
                    // Handle `2>&1` or `>&2` fd duplication vs file redirection `> path` / `>> path` / `2> path`
                    if (tokenStarted && buf.all { it.isDigit() }) {
                        buf.setLength(0)
                        tokenStarted = false
                    } else {
                        flushToken()
                    }
                    if (next == '&') {
                        i += 2
                        while (i < script.length && script[i].isDigit()) i++
                    } else {
                        expectingRedirTarget = true
                        i += if (next == '>') 2 else 1
                    }
                }
                '<' -> {
                    if (next == '(' || next == '<') {
                        return Result.failure(IllegalArgumentException("Heredoc / process substitution '<$next' is blocked in ADB shell pipeline"))
                    }
                    flushToken()
                    expectingInputRedirTarget = true
                    i++
                }
                else -> {
                    tokenStarted = true
                    buf.append(c)
                    i++
                }
            }
        }

        if (inSingle || inDouble) {
            return Result.failure(IllegalArgumentException("Unclosed quote in shell command"))
        }
        flushSegment()?.let { return Result.failure(IllegalArgumentException(it)) }
        return Result.success(segments)
    }

    private fun blocked(reason: String): PolicyDecision.Blocked =
        PolicyDecision.Blocked("[POLICY_BLOCKED] $reason")
}
