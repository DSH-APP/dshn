package dev.dshn.app.security

import org.junit.Assert.assertTrue
import org.junit.Test

class AdbArgvPolicyTest {

    @Test
    fun allowsBroadStandardAdbCommandsAndTransparentPipelines() {
        val allowedCases = listOf(
            listOf("pm", "list", "packages", "-3"),
            listOf("pm", "path", "dev.dshn.app"),
            listOf("pm", "grant", "com.example.demo", "android.permission.CAMERA"),
            listOf("pm", "clear", "com.example.demo"),
            listOf("dumpsys", "display"),
            listOf("dumpsys", "wifi"),
            listOf("dumpsys", "meminfo", "dev.dshn.app"),
            listOf("cmd", "display", "get-displays"),
            listOf("cmd", "package", "resolve-activity", "--brief", "com.android.settings"),
            listOf("cmd", "statusbar", "expand-notifications"),
            listOf("wm", "size"),
            listOf("wm", "density", "reset"),
            listOf("settings", "get", "global", "overlay_display_devices"),
            listOf("settings", "put", "global", "overlay_display_devices", "720x1280/240"),
            listOf("settings", "put", "global", "animator_duration_scale", "0.5"),
            listOf("settings", "put", "global", "adb_enabled", "1"),
            listOf("am", "start", "-n", "dev.dshn.app/.MainActivity"),
            listOf("am", "start", "-a", "android.intent.action.VIEW", "-d", "https://www.deepseek.com/?q=1&lang=zh"),
            listOf("am", "force-stop", "com.example.demo"),
            listOf("input", "tap", "540", "1200"),
            listOf("input", "keyevent", "123", "67", "67"),
            listOf("input", "text", "hello_world 你好"),
            listOf("screencap", "-p"),
            listOf("screencap", "-p", "/sdcard/dshn_capture.png"),
            listOf("uiautomator", "dump", "/sdcard/window_dump.xml"),
            listOf("getprop", "ro.product.model"),
            listOf("ls", "-la", "/sdcard/Download"),
            listOf("ps", "-A"),
            listOf("top", "-b", "-n", "1"),
            listOf("df", "-h"),
            listOf("logcat", "-d", "-t", "30", "*:E"),
            listOf("/system/bin/device_config", "get", "activity_manager", "max_phantom_processes"),
            listOf("svc", "wifi", "enable"),
            listOf("rm", "-f", "/sdcard/dshn_capture.png"),
            listOf("rm", "-rf", "/data/local/tmp/dshn_test_dir"),
            listOf("toybox", "ls", "/sdcard"),
            listOf("sh", "-c", "dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity'"),
            listOf("sh", "-c", "logcat -d -t 50 2>&1 | tail -n 20"),
            listOf("pm list packages | grep vivo")
        )
        for (argv in allowedCases) {
            val res = AdbArgvPolicy.evaluate(argv)
            assertTrue("Expected Allowed for $argv but got $res", res is AdbArgvPolicy.PolicyDecision.Allowed)
        }
    }

    @Test
    fun blocksBlacklistedDestructiveEscalationAndSelfLockoutCommands() {
        val blockedCases = listOf(
            emptyList(),
            // Privilege escalation / root managers
            listOf("su", "-c", "id"),
            listOf("/system/xbin/su", "-c", "whoami"),
            listOf("magisk", "--version"),
            listOf("ksud", "debug"),
            listOf("toybox", "su"),
            listOf("sh", "-c", "id; su -c whoami"),
            // Reboot / shutdown / bootloader / init stop
            listOf("reboot"),
            listOf("reboot", "bootloader"),
            listOf("/system/bin/reboot"),
            listOf("poweroff"),
            listOf("shutdown"),
            listOf("fastboot", "devices"),
            listOf("stop"),
            listOf("svc", "power", "reboot"),
            listOf("svc", "power", "shutdown"),
            listOf("cmd", "power", "reboot"),
            listOf("setprop", "sys.powerctl", "reboot"),
            listOf("setprop", "ctl.stop", "zygote"),
            // Partition / raw device / filesystem / lockscreen
            listOf("mkfs.ext4", "/dev/zero"),
            listOf("mount", "-o", "remount,rw", "/"),
            listOf("umount", "/sdcard"),
            listOf("setenforce", "0"),
            listOf("locksettings", "clear", "--old", "1234"),
            listOf("cmd", "lock_settings", "set-pin", "0000"),
            listOf("dd", "if=/dev/zero", "of=/dev/block/by-name/boot"),
            listOf("cat", "/dev/block/mmcblk0"),
            // Catastrophic or top-level user media deletion
            listOf("rm", "-rf", "/"),
            listOf("rm", "-rf", "/*"),
            listOf("rm", "-rf", "/sdcard"),
            listOf("rm", "-rf", "/sdcard/*"),
            listOf("rm", "-rf", "/sdcard/DCIM"),
            listOf("rm", "-rf", "/sdcard/DCIM/*"),
            listOf("rm", "-rf", "/storage/emulated/0"),
            listOf("rm", "-rf", "/data/local/tmp"),
            listOf("find", "/sdcard", "-delete"),
            listOf("am", "broadcast", "-a", "android.intent.action.MASTER_CLEAR"),
            // DSHN self-protection & core Android system protection
            listOf("pm", "uninstall", "dev.dshn.app"),
            listOf("pm", "clear", "dev.dshn.app"),
            listOf("pm", "disable-user", "com.android.systemui"),
            listOf("cmd", "package", "clear", "dev.dshn.app"),
            listOf("am", "force-stop", "dev.dshn.app"),
            listOf("killall", "adbd"),
            listOf("kill", "-9", "-1"),
            listOf("cat", "/data/data/dev.dshn.app/files/security/secrets.enc"),
            listOf("cat", "/data/user/0/dev.dshn.app/files/security/audit.jsonl"),
            // ADB self-lockout
            listOf("settings", "put", "global", "adb_enabled", "0"),
            listOf("settings", "put", "global", "adb_wifi_enabled", "0"),
            listOf("settings", "delete", "global", "adb_enabled"),
            // Shell obfuscation / nested shell bypasses
            listOf("sh"),
            listOf("sh", "-c", "$(echo reboot)"),
            listOf("sh", "-c", "`reboot`"),
            listOf("sh", "-c", "echo cmVib290 | base64 -d | sh"),
            listOf("getprop", "ro.build.id\u0000id"),
            // P1 fixes: input redirection shift, framework self-lockout, destructive CLIs, run-as, pkill -f
            listOf("sh", "-c", "< /etc/hosts reboot"),
            listOf("settings", "put", "--user", "0", "global", "adb_enabled", "0"),
            listOf("settings", "put", "global", "adb_enabled", "false"),
            listOf("settings", "reset", "global", "adb_enabled"),
            listOf("settings", "put", "secure", "enabled_accessibility_services", ""),
            listOf("content", "delete", "--uri", "content://settings/global", "--where", "name='adb_enabled'"),
            listOf("content", "update", "--uri", "content://settings/global", "--bind", "value:i:0", "--where", "name='adb_enabled'"),
            listOf("setprop", "sys.usb.config", "mtp"),
            listOf("setprop", "service.adb.tcp.port", "-1"),
            listOf("cmd", "package", "hide", "dev.dshn.app"),
            listOf("cmd", "activity", "stop-app", "dev.dshn.app"),
            listOf("kill", "-9", "0"),
            listOf("pkill", "-f", "dshn"),
            listOf("run-as", "dev.dshn.app", "ls"),
            listOf("sm", "format", "public:179,64"),
            listOf("vdc", "cryptfs", "enablecrypto"),
            listOf("am", "broadcast", "-a", "android.intent.action.REBOOT")
        )
        for (argv in blockedCases) {
            val res = AdbArgvPolicy.evaluate(argv)
            assertTrue("Expected Blocked for $argv but got $res", res is AdbArgvPolicy.PolicyDecision.Blocked)
            val msg = (res as AdbArgvPolicy.PolicyDecision.Blocked).reason
            assertTrue("Missing [POLICY_BLOCKED] prefix in $msg", msg.startsWith("[POLICY_BLOCKED]"))
        }
    }
}
