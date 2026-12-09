package dev.dshn.core.ui.motion

import android.view.HapticFeedbackConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** API levels checked against the SDK's api-versions.xml: CONFIRM, REJECT and GESTURE_START/END need 30; TOGGLE_ON/OFF and SEGMENT_TICK need 34. */
class DshnHapticsTest {

    @Test
    fun android11To13FallBackToClockTick() {
        for (sdk in 30..33) {
            assertEquals(HapticFeedbackConstants.CLOCK_TICK, DshnHaptics.constantFor(DshnHaptic.ToggleOn, sdk))
            assertEquals(HapticFeedbackConstants.CLOCK_TICK, DshnHaptics.constantFor(DshnHaptic.ToggleOff, sdk))
            assertEquals(HapticFeedbackConstants.CLOCK_TICK, DshnHaptics.constantFor(DshnHaptic.Tick, sdk))
        }
    }

    @Test
    fun android14AndUpUseTheNewConstants() {
        for (sdk in listOf(34, 35, 36)) {
            assertEquals(HapticFeedbackConstants.TOGGLE_ON, DshnHaptics.constantFor(DshnHaptic.ToggleOn, sdk))
            assertEquals(HapticFeedbackConstants.TOGGLE_OFF, DshnHaptics.constantFor(DshnHaptic.ToggleOff, sdk))
            assertEquals(HapticFeedbackConstants.SEGMENT_TICK, DshnHaptics.constantFor(DshnHaptic.Tick, sdk))
        }
    }

    @Test
    fun constantsAvailableSinceAndroid11NeverFallBack() {
        assertEquals(HapticFeedbackConstants.CONFIRM, DshnHaptics.constantFor(DshnHaptic.Confirm, 30))
        assertEquals(HapticFeedbackConstants.REJECT, DshnHaptics.constantFor(DshnHaptic.Reject, 30))
        assertEquals(HapticFeedbackConstants.GESTURE_START, DshnHaptics.constantFor(DshnHaptic.GestureStart, 30))
        assertEquals(HapticFeedbackConstants.GESTURE_END, DshnHaptics.constantFor(DshnHaptic.GestureEnd, 30))
        assertEquals(HapticFeedbackConstants.KEYBOARD_TAP, DshnHaptics.constantFor(DshnHaptic.KeyTap, 30))
        assertEquals(HapticFeedbackConstants.LONG_PRESS, DshnHaptics.constantFor(DshnHaptic.LongPress, 30))
    }

    @Test
    fun platformValuesAreTheOnesVerifiedInTheSdk() {
        assertEquals(16, DshnHaptics.constantFor(DshnHaptic.Confirm, 34))
        assertEquals(17, DshnHaptics.constantFor(DshnHaptic.Reject, 34))
        assertEquals(21, DshnHaptics.constantFor(DshnHaptic.ToggleOn, 34))
        assertEquals(22, DshnHaptics.constantFor(DshnHaptic.ToggleOff, 34))
        assertEquals(26, DshnHaptics.constantFor(DshnHaptic.Tick, 34))
        assertEquals(4, DshnHaptics.constantFor(DshnHaptic.Tick, 30))
    }

    @Test
    fun everyEventHasAReadableName() {
        DshnHaptic.entries.forEach { event ->
            listOf(30, 34).forEach { sdk ->
                assertNotEquals("$event on $sdk", "?", DshnHaptics.constantName(event, sdk))
            }
        }
        assertEquals("CLOCK_TICK", DshnHaptics.constantName(DshnHaptic.ToggleOn, 31))
        assertEquals("TOGGLE_ON", DshnHaptics.constantName(DshnHaptic.ToggleOn, 34))
    }
}
