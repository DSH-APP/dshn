package dev.dshn.core.ui.motion

import android.annotation.SuppressLint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Haptic events (UI standard §7). Only for things the user did and results the user must know about;
 * the agent's own progress never vibrates.
 */
enum class DshnHaptic {
    /** Approve, pairing succeeded, configuration works. */
    Confirm,

    /** Reject, error, validation failed. */
    Reject,

    /** Switch turned on / off. */
    ToggleOn,
    ToggleOff,

    /** Hold progress reaching 1/3 and 2/3. */
    Tick,

    /** Sending a message. */
    KeyTap,

    /** Start / end voice recording. */
    GestureStart,
    GestureEnd,

    /** Long-pressing a message. */
    LongPress
}

/**
 * Haptics through `View.performHapticFeedback`, because Compose 1.7.6 only knows two feedback types.
 * Never passes FLAG_IGNORE_GLOBAL_SETTING, so the system "touch feedback" switch is respected.
 */
object DshnHaptics {

    /** Platform constant for [event] on [sdkInt]; below Android 14 the toggle and tick fall back to CLOCK_TICK. */
    @SuppressLint("InlinedApi")
    fun constantFor(event: DshnHaptic, sdkInt: Int = Build.VERSION.SDK_INT): Int {
        val modern = sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        return when (event) {
            DshnHaptic.Confirm -> HapticFeedbackConstants.CONFIRM
            DshnHaptic.Reject -> HapticFeedbackConstants.REJECT
            DshnHaptic.ToggleOn -> if (modern) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CLOCK_TICK
            DshnHaptic.ToggleOff -> if (modern) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CLOCK_TICK
            DshnHaptic.Tick -> if (modern) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
            DshnHaptic.KeyTap -> HapticFeedbackConstants.KEYBOARD_TAP
            DshnHaptic.GestureStart -> HapticFeedbackConstants.GESTURE_START
            DshnHaptic.GestureEnd -> HapticFeedbackConstants.GESTURE_END
            DshnHaptic.LongPress -> HapticFeedbackConstants.LONG_PRESS
        }
    }

    /** Readable name of the constant used on this device, for the catalog. */
    fun constantName(event: DshnHaptic, sdkInt: Int = Build.VERSION.SDK_INT): String =
        when (constantFor(event, sdkInt)) {
            HapticFeedbackConstants.CONFIRM -> "CONFIRM"
            HapticFeedbackConstants.REJECT -> "REJECT"
            HapticFeedbackConstants.TOGGLE_ON -> "TOGGLE_ON"
            HapticFeedbackConstants.TOGGLE_OFF -> "TOGGLE_OFF"
            HapticFeedbackConstants.SEGMENT_TICK -> "SEGMENT_TICK"
            HapticFeedbackConstants.CLOCK_TICK -> "CLOCK_TICK"
            HapticFeedbackConstants.KEYBOARD_TAP -> "KEYBOARD_TAP"
            HapticFeedbackConstants.GESTURE_START -> "GESTURE_START"
            HapticFeedbackConstants.GESTURE_END -> "GESTURE_END"
            HapticFeedbackConstants.LONG_PRESS -> "LONG_PRESS"
            else -> "?"
        }

    fun perform(view: View, event: DshnHaptic): Boolean = view.performHapticFeedback(constantFor(event))

    fun confirm(view: View) = perform(view, DshnHaptic.Confirm)
    fun reject(view: View) = perform(view, DshnHaptic.Reject)
    fun toggle(view: View, on: Boolean) = perform(view, if (on) DshnHaptic.ToggleOn else DshnHaptic.ToggleOff)
    fun tick(view: View) = perform(view, DshnHaptic.Tick)
    fun keyTap(view: View) = perform(view, DshnHaptic.KeyTap)
}

/** `haptics(DshnHaptic.Confirm)` from composables; bound to the current view. */
@Composable
fun rememberHaptics(): (DshnHaptic) -> Unit {
    val view = LocalView.current
    return remember(view) { { event: DshnHaptic -> DshnHaptics.perform(view, event) } }
}
