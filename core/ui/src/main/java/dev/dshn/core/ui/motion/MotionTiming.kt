package dev.dshn.core.ui.motion

import android.animation.ValueAnimator
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import androidx.compose.animation.core.tween as composeTween

/**
 * True when decorative motion should stop: the system's "remove animations" (animator duration scale 0)
 * or the in-app "reduce motion" switch. The value almost never changes, so it is a static local:
 * a change recomposes the subtree once, and everyday reads are free.
 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Debug slow motion: 1 = normal, 4 = the motion catalog's "slow ×4". */
val LocalMotionTimeScale = staticCompositionLocalOf { 1f }

/**
 * The motion policy applied to times and specs.
 *
 * - [anim]: decorative motion. Zero when [reduce] is on.
 * - [work]: content and safety time (agent work, hold-to-approve, progress, timers). Never removed,
 *   only stretched by slow motion.
 */
@Immutable
data class MotionTiming(val reduce: Boolean = false, val timeScale: Float = 1f) {

    init {
        require(timeScale > 0f) { "timeScale must be > 0, was $timeScale" }
    }

    fun anim(millis: Int): Int = if (reduce) 0 else (millis * timeScale).roundToInt()

    fun work(millis: Int): Int = (millis * timeScale).roundToInt()

    fun work(millis: Long): Long = (millis * timeScale).roundToLong()

    /** The short fade that replaces movement when motion is reduced. */
    fun reducedFade(): Int = work(DshnMotion.ReducedFade)

    /** Tween for decorative motion; a snap when reduced. */
    fun <T> tween(millis: Int, easing: Easing = DshnMotion.Standard, delayMillis: Int = 0): FiniteAnimationSpec<T> =
        if (reduce) snap() else composeTween(durationMillis = anim(millis), delayMillis = anim(delayMillis), easing = easing)

    /** Spring for decorative motion, stretched by slow motion; a snap when reduced. */
    fun <T> spring(spring: DshnSpring, visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        if (reduce) snap() else spring.spec(timeScale, visibilityThreshold)

    /**
     * Spring for unit-range Float values (scale, alpha, 0..1 progress) with a 120 Hz-calibrated
     * [DshnMotion.UnitFloatVisibilityThreshold] so the tail settles smoothly without snapping.
     */
    fun unitSpring(spring: DshnSpring): FiniteAnimationSpec<Float> =
        spring(spring, DshnMotion.UnitFloatVisibilityThreshold)

    /** Start delay of item [index] in a staggered list; zero when reduced. */
    fun staggerDelay(index: Int): Int = anim(DshnMotion.staggerDelay(index))

    companion object {
        val Default = MotionTiming()
    }
}

/** Timing for the current composition: reads [LocalReduceMotion] and [LocalMotionTimeScale]. */
@Composable
@ReadOnlyComposable
fun currentMotionTiming(): MotionTiming = MotionTiming(LocalReduceMotion.current, LocalMotionTimeScale.current)

/**
 * Whether the system lets animations run (`ValueAnimator.areAnimatorsEnabled()`).
 * Re-read on every resume; on Android 13+ also updated live through the duration scale listener.
 */
@Composable
fun rememberSystemAnimationsEnabled(): Boolean {
    var enabled by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled = ValueAnimator.areAnimatorsEnabled()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val token: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            DurationScaleApi33.register { scale -> enabled = scale > 0f }
        } else {
            null
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (token != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                DurationScaleApi33.unregister(token)
            }
        }
    }
    return enabled
}

/**
 * Provides the motion policy to [content]: reduced when the system removed animations or [reduceMotion]
 * (the in-app switch) is on. [timeScale] is for the motion catalog's slow motion only.
 */
@Composable
fun ProvideDshnMotion(
    reduceMotion: Boolean = false,
    timeScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val systemEnabled = rememberSystemAnimationsEnabled()
    val displayRefresh = rememberDisplayRefreshInfo()
    val view = LocalView.current
    val highFrameRateController = remember(view) { HighFrameRateVoteController(view) }
    DisposableEffect(highFrameRateController) {
        onDispose { highFrameRateController.reset() }
    }
    CompositionLocalProvider(
        LocalReduceMotion provides (reduceMotion || !systemEnabled),
        LocalMotionTimeScale provides timeScale.coerceIn(0.25f, 10f),
        LocalDisplayRefreshInfo provides displayRefresh,
        LocalHighFrameRateController provides highFrameRateController,
        content = content
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object DurationScaleApi33 {
    fun register(onChange: (Float) -> Unit): Any {
        val listener = ValueAnimator.DurationScaleChangeListener { scale -> onChange(scale) }
        ValueAnimator.registerDurationScaleChangeListener(listener)
        return listener
    }

    fun unregister(token: Any) {
        ValueAnimator.unregisterDurationScaleChangeListener(token as ValueAnimator.DurationScaleChangeListener)
    }
}
