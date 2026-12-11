package dev.dshn.app.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeSupervisorErrorMatchTest {
    @Test
    fun recognizesAlreadyActiveSessionErrors() {
        assertTrue(RuntimeSupervisor.isSessionAlreadyActiveError("session is already active: sess-123"))
        assertTrue(RuntimeSupervisor.isSessionAlreadyActiveError("Session already open"))
        assertTrue(RuntimeSupervisor.isSessionAlreadyActiveError("SessionAlreadyOwnedError: already owned"))
        assertFalse(RuntimeSupervisor.isSessionAlreadyActiveError("session cwd does not match: /root"))
        assertFalse(RuntimeSupervisor.isSessionAlreadyActiveError(null))
    }

    @Test
    fun recognizesSessionNotActiveErrorsForIdempotentClose() {
        assertTrue(RuntimeSupervisor.isSessionNotActiveError("unknown session: sess-123"))
        assertTrue(RuntimeSupervisor.isSessionNotActiveError("Session not found"))
        assertTrue(RuntimeSupervisor.isSessionNotActiveError("session is not active"))
        assertFalse(RuntimeSupervisor.isSessionNotActiveError("permission denied"))
        assertFalse(RuntimeSupervisor.isSessionNotActiveError(""))
    }

    @Test
    fun clone3PatchOnlyEnabledOnAndroid11Through14() {
        assertFalse(ContainerLauncher.shouldPatchClone3ForSdk(0))
        assertTrue(ContainerLauncher.shouldPatchClone3ForSdk(30))
        assertTrue(ContainerLauncher.shouldPatchClone3ForSdk(31))
        assertTrue(ContainerLauncher.shouldPatchClone3ForSdk(32))
        assertTrue(ContainerLauncher.shouldPatchClone3ForSdk(33))
        assertTrue(ContainerLauncher.shouldPatchClone3ForSdk(34))
        assertFalse(ContainerLauncher.shouldPatchClone3ForSdk(35))
        assertFalse(ContainerLauncher.shouldPatchClone3ForSdk(36))
        assertFalse(ContainerLauncher.shouldPatchClone3ForSdk(37))
    }

    @Test
    fun sigsysExit159IsDetectedAndFormattedClearly() {
        assertTrue(RuntimeSupervisor.isSeccompSigsysExit(159))
        assertFalse(RuntimeSupervisor.isSeccompSigsysExit(0))
        assertFalse(RuntimeSupervisor.isSeccompSigsysExit(137))
        assertFalse(RuntimeSupervisor.isSeccompSigsysExit(null))

        val initMsg = RuntimeSupervisor.formatInitFailure("Job was cancelled", 159)
        assertTrue(initMsg.contains("159"))
        assertTrue(initMsg.contains("SIGSYS"))
        assertTrue(initMsg.contains("seccomp"))

        assertEquals("Job was cancelled (exit=1)", RuntimeSupervisor.formatInitFailure("Job was cancelled", 1))
        assertEquals("timeout", RuntimeSupervisor.formatInitFailure("timeout", null))

        val selfTestSigsys = EnvManager.formatSelfTestExitFailure(159, "")
        assertTrue(selfTestSigsys.contains("exit=159"))
        assertTrue(selfTestSigsys.contains("SIGSYS"))
        assertEquals("exit=2 boom", EnvManager.formatSelfTestExitFailure(2, "boom"))
    }
}
