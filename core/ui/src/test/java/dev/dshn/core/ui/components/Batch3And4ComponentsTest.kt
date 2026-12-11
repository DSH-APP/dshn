package dev.dshn.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Batch3And4ComponentsTest {

    @Test
    fun resolveConfigTestStatusCoversAllTransitions() {
        assertEquals(ConfigTestStatus.Testing, resolveConfigTestStatus(running = true, hasReport = false, passed = false))
        assertEquals(ConfigTestStatus.Testing, resolveConfigTestStatus(running = true, hasReport = true, passed = true))
        assertEquals(ConfigTestStatus.Idle, resolveConfigTestStatus(running = false, hasReport = false, passed = false))
        assertEquals(ConfigTestStatus.Success, resolveConfigTestStatus(running = false, hasReport = true, passed = true))
        assertEquals(ConfigTestStatus.Failed, resolveConfigTestStatus(running = false, hasReport = true, passed = false))
    }

    @Test
    fun secretFlipStaggerCapsAt24Chars() {
        assertEquals(0, secretFlipDelayMillis(0))
        assertEquals(8, secretFlipDelayMillis(1))
        assertEquals(8 * 23, secretFlipDelayMillis(23))
        assertEquals(8 * 23, secretFlipDelayMillis(40))
        assertEquals(0, secretFlipTotalDurationMillis(0))
        assertEquals(180, secretFlipTotalDurationMillis(1))
        assertEquals(8 * 23 + 180, secretFlipTotalDurationMillis(50))
    }

    @Test
    fun voiceOrbTargetScaleRespondsToAmplitudeAndRespectsReduceMotion() {
        assertEquals(1f, voiceOrbTargetScale(recording = false, amplitude = 0.8f, reduceMotion = false), 1e-5f)
        assertEquals(1f, voiceOrbTargetScale(recording = true, amplitude = 0.8f, reduceMotion = true), 1e-5f)
        assertEquals(1f, voiceOrbTargetScale(recording = true, amplitude = 0f, reduceMotion = false), 1e-5f)
        assertEquals(1.11f, voiceOrbTargetScale(recording = true, amplitude = 0.5f, reduceMotion = false), 1e-5f)
        assertEquals(1.22f, voiceOrbTargetScale(recording = true, amplitude = 2.0f, reduceMotion = false), 1e-5f)
    }

    @Test
    fun setupProgressSegmentStateHandlesDeterminateAndIndeterminate() {
        assertEquals(SetupSegmentState.Head, setupProgressSegmentState(0, 20, 0f))
        assertEquals(SetupSegmentState.Empty, setupProgressSegmentState(1, 20, 0f))

        assertEquals(SetupSegmentState.Filled, setupProgressSegmentState(9, 20, 0.5f))
        assertEquals(SetupSegmentState.Head, setupProgressSegmentState(10, 20, 0.5f))
        assertEquals(SetupSegmentState.Empty, setupProgressSegmentState(11, 20, 0.5f))

        for (i in 0 until 20) {
            assertEquals(SetupSegmentState.Filled, setupProgressSegmentState(i, 20, 1f))
        }

        assertEquals(
            SetupSegmentState.Head,
            setupProgressSegmentState(3, 20, 0f, indeterminate = true, indeterminateHeadIndex = 23)
        )
        assertEquals(
            SetupSegmentState.Empty,
            setupProgressSegmentState(4, 20, 0f, indeterminate = true, indeterminateHeadIndex = 23)
        )
    }

    @Test
    fun extractSelfCheckExitCodeParsesStandardFormats() {
        assertEquals(159, extractSelfCheckExitCode("dsh_and_bridge_syntax failed: exit=159"))
        assertEquals(127, extractSelfCheckExitCode("node_pty exited (exit_code: 127)"))
        assertEquals(1, extractSelfCheckExitCode("Exit Code = 1"))
        assertNull(extractSelfCheckExitCode("ubuntu rootfs + opt/dshn ready"))
    }

    @Test
    fun sanitizePairingCodeInputKeepsOnlyDigitsUpToLimit() {
        assertEquals("482913", sanitizePairingCodeInput("482-913"))
        assertEquals("123456", sanitizePairingCodeInput("12a34b56789"))
        assertEquals("", sanitizePairingCodeInput("abc"))
    }
}
