package dev.dshn.core.ui.motion

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlin.math.max

/**
 * Snapshot of the active display's refresh capabilities so DSHN motion stays silky across both
 * 60 Hz and high-refresh (90 / 120 / 144 Hz) panels without fighting LTPO idle power savings.
 */
@Immutable
data class DisplayRefreshInfo(
    val currentHz: Float = 60f,
    val maxSupportedHz: Float = 60f
) {
    /** True when the panel is currently running at high refresh rate (90 / 120 Hz+). */
    val isHighRefreshRate: Boolean get() = currentHz >= 85f

    /** Nominal frame budget in milliseconds (≈16.67 ms at 60 Hz, ≈8.33 ms at 120 Hz). */
    val frameBudgetMs: Float get() = if (currentHz > 1f) 1000f / currentHz else 16.67f
}

/** Active display refresh rate observed via [DisplayManager.DisplayListener]. */
val LocalDisplayRefreshInfo = staticCompositionLocalOf { DisplayRefreshInfo() }

/**
 * Reference-counted high-refresh-rate vote for active motion loops on Android 15+ (API 35+) ARR/LTPO
 * displays. Compose 1.7.6 predates automatic ARR category voting, so live loops acquire a vote while
 * animating and release it the instant they stop (keeping idle GPU/LTPO overhead at zero, §9.5).
 */
class HighFrameRateVoteController(private val hostView: View) {
    private var activeVotes = 0

    fun acquire() {
        activeVotes++
        if (activeVotes == 1) applyVote(high = true)
    }

    fun release() {
        if (activeVotes <= 0) return
        activeVotes--
        if (activeVotes == 0) applyVote(high = false)
    }

    fun reset() {
        if (activeVotes > 0) {
            activeVotes = 0
            applyVote(high = false)
        }
    }

    private fun applyVote(high: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            Api35FrameRateVote.setHighPreferred(hostView, high)
        }
    }
}

val LocalHighFrameRateController = staticCompositionLocalOf<HighFrameRateVoteController?> { null }

/**
 * Holds a high-frame-rate vote while [active] is true and reduced motion is off.
 * On 60 Hz panels Android stays smoothly at 60 Hz; on 120 Hz LTPO panels (Android 15+)
 * SurfaceFlinger stays at 120 Hz for the entire animation and drops back to idle Hz once released.
 */
@Composable
fun HighFrameRateEffect(active: Boolean) {
    val controller = LocalHighFrameRateController.current ?: return
    val reduced = LocalReduceMotion.current
    val wantHigh = active && !reduced
    DisposableEffect(controller, wantHigh) {
        if (wantHigh) controller.acquire()
        onDispose {
            if (wantHigh) controller.release()
        }
    }
}

/**
 * Configures the Activity [window] for silky 60 Hz & 120 Hz motion while respecting system
 * 60 Hz power-saving caps and LTPO idle down-clocking (never hard-pins `preferredDisplayModeId`).
 */
fun configureWindowRefreshRate(window: Window) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        Api35WindowRefresh.enableTouchBoost(window)
    }
}

/**
 * Pure helper computing [DisplayRefreshInfo] from current refresh rate and supported mode rates
 * matching the active physical resolution. Unit-tested on JVM.
 */
internal fun computeDisplayRefreshInfo(
    activeRefreshRate: Float,
    sameResolutionRates: List<Float>
): DisplayRefreshInfo {
    val safeActive = if (activeRefreshRate.isFinite() && activeRefreshRate >= 24f) activeRefreshRate else 60f
    val maxRate = sameResolutionRates
        .filter { it.isFinite() && it >= 24f }
        .fold(safeActive) { acc, rate -> max(acc, rate) }
    return DisplayRefreshInfo(currentHz = safeActive, maxSupportedHz = maxRate)
}

@Composable
fun rememberDisplayRefreshInfo(): DisplayRefreshInfo {
    val context = LocalContext.current
    val view = LocalView.current
    var info by remember(view) { mutableStateOf(readDisplayRefreshInfo(context, view)) }

    DisposableEffect(context, view) {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (dm == null) return@DisposableEffect onDispose {}
        val handler = Handler(Looper.getMainLooper())
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val activeDisplay = resolveDisplay(context, view)
                if (activeDisplay == null || activeDisplay.displayId == displayId) {
                    info = readDisplayRefreshInfo(context, view)
                }
            }
        }
        info = readDisplayRefreshInfo(context, view)
        dm.registerDisplayListener(listener, handler)
        onDispose { dm.unregisterDisplayListener(listener) }
    }
    return info
}

private fun resolveDisplay(context: Context, view: View): Display? {
    view.display?.let { return it }
    val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    return runCatching { context.display }.getOrNull() ?: dm?.getDisplay(Display.DEFAULT_DISPLAY)
}

private fun readDisplayRefreshInfo(context: Context, view: View): DisplayRefreshInfo {
    val display = resolveDisplay(context, view) ?: return DisplayRefreshInfo()
    val mode = display.mode
    val sameResRates = display.supportedModes
        .filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
        .map { it.refreshRate }
    return computeDisplayRefreshInfo(display.refreshRate, sameResRates)
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private object Api35WindowRefresh {
    fun enableTouchBoost(window: Window) {
        window.frameRateBoostOnTouchEnabled = true
        window.isFrameRatePowerSavingsBalanced = true
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private object Api35FrameRateVote {
    fun setHighPreferred(view: View, high: Boolean) {
        view.requestedFrameRate = if (high) {
            View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
        } else {
            View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE
        }
    }
}
