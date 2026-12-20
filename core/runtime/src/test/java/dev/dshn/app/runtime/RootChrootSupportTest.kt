package dev.dshn.app.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootChrootSupportTest {

    @Test
    fun detectsSuAndChrootBinariesInStandardLocations() {
        val fakeFs = setOf("/data/adb/ksu/bin/su", "/system/bin/chroot")
        assertEquals(
            "/data/adb/ksu/bin/su",
            RootChrootSupport.detectSuBinary(null, fileExists = { it in fakeFs }, pathEnv = "")
        )
        assertEquals(
            listOf("/system/bin/chroot"),
            RootChrootSupport.detectChrootCommand(fileExists = { it in fakeFs }, pathEnv = "")
        )

        val busyboxOnly = setOf("/data/adb/ksu/bin/busybox")
        assertEquals(
            listOf("/data/adb/ksu/bin/busybox", "chroot"),
            RootChrootSupport.detectChrootCommand(fileExists = { it in busyboxOnly }, pathEnv = "")
        )
        assertNull(RootChrootSupport.detectSuBinary(null, fileExists = { false }, pathEnv = ""))
        assertNull(RootChrootSupport.detectChrootCommand(fileExists = { false }, pathEnv = ""))
    }

    @Test
    fun shellSingleQuoteEscapesQuotesAndMetacharacters() {
        assertEquals("'hello world'", RootChrootSupport.shellSingleQuote("hello world"))
        assertEquals("'a'\"'\"'b'", RootChrootSupport.shellSingleQuote("a'b"))
        assertEquals("'\$(rm -rf /)'", RootChrootSupport.shellSingleQuote("\$(rm -rf /)"))
    }

    @Test
    fun blocksSensitiveOrTraversalBindSources() {
        assertTrue(RootChrootSupport.isSafeBindSource("/sdcard/Projects/demo"))
        assertFalse(RootChrootSupport.isSafeBindSource("relative/path"))
        assertFalse(RootChrootSupport.isSafeBindSource("/data/data/dev.dshn.app/files/security"))
        assertFalse(RootChrootSupport.isSafeBindSource("/data/adb/ksu"))
        assertFalse(RootChrootSupport.isSafeBindSource("/sdcard/../data/adb"))
    }

    @Test
    fun buildsSafeChrootExecUnmountAndOwnershipScripts() {
        val script = RootChrootSupport.buildChrootExecScript(
            rootfsPath = "/data/data/dev.dshn.app/files/linux/ubuntu",
            bridgeDirPath = "/data/data/dev.dshn.app/files/bridge",
            chrootCommand = listOf("/system/bin/chroot"),
            guestExe = "/opt/node24/bin/dsh",
            guestArgs = listOf("--profile", "acp", "--note", "it's ok"),
            cwd = "/root",
            env = mapOf("HOME" to "/root", "DSHN_APP_UID" to "10352"),
            extraWorkspaceBind = "/data/data/dev.dshn.app/files/security" // must be ignored!
        )
        assertTrue(script.contains("mount --bind /dev"))
        assertTrue(script.contains("make_private"))
        assertTrue(script.contains("--make-rprivate"))
        assertTrue(script.contains("mount --bind /dev/pts"))
        assertTrue(script.contains("mount -t proc proc"))
        assertTrue(script.contains("mount --bind /sys"))
        assertTrue(script.contains("run/dshn-bridge"))
        assertFalse(script.contains("mkdir -p \"\$ROOTFS/dev\" \"\$ROOTFS/dev/pts\""))
        assertFalse(script.contains("files/security"))
        assertTrue(script.contains("exec '/system/bin/chroot'"))
        assertTrue(script.contains("/usr/bin/env -i"))
        assertTrue(script.contains("'DSHN_APP_UID=10352'"))
        assertTrue(script.contains("'it'\"'\"'s ok'"))

        val umount = RootChrootSupport.buildUnmountScript("/data/data/dev.dshn.app/files/linux/ubuntu")
        assertTrue(umount.indexOf("run/dshn-bridge") < umount.indexOf("dev/pts"))
        assertTrue(umount.indexOf(" sys ") < umount.indexOf(" proc "))

        assertEquals("exit 0", RootChrootSupport.buildFixOwnershipScript("/tmp/u", 0))
        val fix = RootChrootSupport.buildFixOwnershipScript("/data/data/dev.dshn.app/files/linux/ubuntu", 10352)
        assertTrue(fix.contains("chown -hR 10352:10352"))
        assertTrue(fix.contains("for rel in root tmp opt/dshn; do"))
        assertTrue(fix.contains("! is_mounted"))
        assertTrue(fix.contains("opt/node24"))

        val mounts = "tmpfs /dev tmpfs rw 0 0\ntmpfs /data/data/dev.dshn.app/files/linux/ubuntu/dev tmpfs rw 0 0\n"
        assertTrue(RootChrootSupport.hasActiveChrootMount("/data/data/dev.dshn.app/files/linux/ubuntu", mounts))
        assertFalse(RootChrootSupport.hasActiveChrootMount("/data/data/dev.dshn.app.alpha/files/linux/ubuntu", mounts))
    }

    @Test
    fun parsesProbeOutputCorrectly() {
        val ok = RootChrootSupport.parseProbeOutput(
            exitCode = 0,
            stdout = "ID=uid=0(root) gid=0(root)\nSECCOMP=0\nNODE=v24.22.3\n",
            stderr = "",
            suBinary = "/system/bin/su",
            chrootCommand = listOf("/system/bin/chroot")
        )
        assertTrue(ok.ok)
        assertEquals("0", ok.seccompMode)
        assertEquals("v24.22.3", ok.nodeVersion)

        val fail = RootChrootSupport.parseProbeOutput(
            exitCode = 1,
            stdout = "",
            stderr = "Permission denied",
            suBinary = "/system/bin/su",
            chrootCommand = listOf("/system/bin/chroot")
        )
        assertFalse(fail.ok)
        assertNotNull(fail.error)
        assertTrue(fail.error!!.contains("权限不足"))
    }
}
