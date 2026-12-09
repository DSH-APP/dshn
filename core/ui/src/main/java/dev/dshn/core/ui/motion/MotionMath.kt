package dev.dshn.core.ui.motion

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.delay
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.sin

/** Pure motion curves shared by the modifiers (and unit-tested on the JVM). */
internal object MotionMath {

    /**
     * Breathing level 0 → 1 → 0 over [cycleMillis], shaped by [DshnMotion.Breath].
     * The phase comes from the absolute frame time, so every breathing element on screen shares one beat.
     */
    fun breathLevel(frameTimeMillis: Long, cycleMillis: Int): Float {
        if (cycleMillis <= 0) return 1f
        val phase = Math.floorMod(frameTimeMillis, cycleMillis.toLong()).toFloat() / cycleMillis
        val triangle = if (phase < 0.5f) phase * 2f else (1f - phase) * 2f
        return DshnMotion.Breath.transform(triangle)
    }

    /** Horizontal error shake for progress 0..1: 2.5 swings, damped linearly, at rest at both ends. */
    fun shakeOffset(progress: Float): Float {
        if (progress <= 0f || progress >= 1f) return 0f
        return (1f - progress) * sin(2.0 * PI * 2.5 * progress).toFloat()
    }

    /** Advances a 0..1 phase by [elapsedMillis] for a loop of [cycleMillis], wrapping at 1. */
    fun advance(phase: Float, elapsedMillis: Long, cycleMillis: Int): Float {
        if (cycleMillis <= 0 || elapsedMillis <= 0) return phase
        val next = phase + elapsedMillis.toFloat() / cycleMillis
        return next - kotlin.math.floor(next)
    }
}

private const val SYSTEM_PAUSE_POLL_MS = 500L

/**
 * Calls [onFrame] with the frame time (ms) on every frame until cancelled.
 * While the system animation scale is 0 the loop pauses (it does not draw stale frames forever), which backs up
 * [LocalReduceMotion] when no [ProvideDshnMotion] is installed.
 */
internal suspend fun loopFrames(onFrame: (frameTimeMillis: Long) -> Unit): Nothing {
    val context = coroutineContext
    while (true) {
        while ((context[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) delay(SYSTEM_PAUSE_POLL_MS)
        withInfiniteAnimationFrameNanos { frameTimeNanos -> onFrame(frameTimeNanos / 1_000_000L) }
    }
}
