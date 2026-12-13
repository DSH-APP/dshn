package dev.dshn.core.ui.motion

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.delay
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/** Pure motion curves shared by the modifiers and components (and unit-tested on the JVM). */
internal object MotionMath {

    const val NANOS_PER_MS_LONG = 1_000_000L
    const val NANOS_PER_MS = 1_000_000.0

    /**
     * Sub-millisecond breathing level 0 → 1 → 0 over [cycleMillis], shaped by [DshnMotion.Breath].
     * Using raw choreographer nanoseconds avoids integer-millisecond quantization jitter at 90 / 120 / 144 Hz
     * (where 120 Hz frames are 8.333 ms and truncating to ms causes 8 / 8 / 9 ms velocity steps).
     */
    fun breathLevelNanos(frameTimeNanos: Long, cycleMillis: Int): Float {
        if (cycleMillis <= 0) return 1f
        val cycleNanos = cycleMillis.toLong() * NANOS_PER_MS_LONG
        val phase = (Math.floorMod(frameTimeNanos, cycleNanos).toDouble() / cycleNanos.toDouble()).toFloat()
        val triangle = if (phase < 0.5f) phase * 2f else (1f - phase) * 2f
        return DshnMotion.Breath.transform(triangle.coerceIn(0f, 1f))
    }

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

    /**
     * Advances a 0..1 phase by [elapsedNanos] for a loop of [cycleMillis], wrapping at 1.
     * Double precision guarantees zero 120 Hz step jitter and zero cumulative drift.
     */
    fun advanceNanos(phase: Float, elapsedNanos: Long, cycleMillis: Int): Float {
        if (cycleMillis <= 0 || elapsedNanos <= 0L) return phase
        val next = phase.toDouble() + elapsedNanos.toDouble() / (cycleMillis.toDouble() * NANOS_PER_MS)
        return (next - floor(next)).toFloat()
    }

    /** Advances a 0..1 phase by [elapsedMillis] for a loop of [cycleMillis], wrapping at 1. */
    fun advance(phase: Float, elapsedMillis: Long, cycleMillis: Int): Float {
        if (cycleMillis <= 0 || elapsedMillis <= 0) return phase
        val next = phase + elapsedMillis.toFloat() / cycleMillis
        return next - floor(next)
    }
}

private const val SYSTEM_PAUSE_POLL_MS = 500L

/**
 * Calls [onFrame] with raw choreographer frame nanoseconds on every vsync until cancelled.
 * Works identically at 60 Hz (16.67 ms), 90 Hz (11.11 ms), 120 Hz (8.33 ms) and LTPO variable rates
 * with zero sub-millisecond truncation jitter.
 */
internal suspend fun loopFramesNanos(onFrame: (frameTimeNanos: Long) -> Unit): Nothing {
    val context = coroutineContext
    while (true) {
        while ((context[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) delay(SYSTEM_PAUSE_POLL_MS)
        withInfiniteAnimationFrameNanos { frameTimeNanos -> onFrame(frameTimeNanos) }
    }
}

/**
 * Calls [onFrame] with the frame time (ms) on every frame until cancelled.
 * Prefer [loopFramesNanos] for smooth 120 Hz phase progression.
 */
internal suspend fun loopFrames(onFrame: (frameTimeMillis: Long) -> Unit): Nothing =
    loopFramesNanos { nanos -> onFrame(nanos / MotionMath.NANOS_PER_MS_LONG) }
