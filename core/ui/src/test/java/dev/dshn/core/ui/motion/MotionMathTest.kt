package dev.dshn.core.ui.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MotionMathTest {

    @Test
    fun breathRisesToFullAtHalfCycleAndFallsBack() {
        val cycle = DshnMotion.BreathCycle
        assertEquals(0f, MotionMath.breathLevel(0L, cycle), 1e-4f)
        assertEquals(1f, MotionMath.breathLevel(cycle / 2L, cycle), 1e-4f)
        assertEquals(0f, MotionMath.breathLevel(cycle.toLong(), cycle), 1e-4f)
        for (t in 0L..cycle step 50) {
            val level = MotionMath.breathLevel(t, cycle)
            assertTrue(level in -1e-4f..1.0001f)
        }
    }

    @Test
    fun breathPhaseComesFromAbsoluteTimeSoEveryElementSharesTheBeat() {
        val cycle = DshnMotion.BreathCycle
        val t = 987_654L
        assertEquals(MotionMath.breathLevel(t, cycle), MotionMath.breathLevel(t + cycle * 7L, cycle), 1e-5f)
    }

    @Test
    fun breathWithoutACycleHoldsFull() {
        assertEquals(1f, MotionMath.breathLevel(1234L, 0), 0f)
    }

    @Test
    fun shakeStartsAndEndsAtRestAndStaysWithinOneAmplitude() {
        assertEquals(0f, MotionMath.shakeOffset(0f), 0f)
        assertEquals(0f, MotionMath.shakeOffset(1f), 0f)
        var maxAbs = 0f
        var crossings = 0
        var previous = 0f
        for (i in 1..999) {
            val x = MotionMath.shakeOffset(i / 1000f)
            assertTrue(abs(x) <= 1f)
            maxAbs = maxOf(maxAbs, abs(x))
            if (previous != 0f && (previous < 0f) != (x < 0f)) crossings++
            previous = x
        }
        assertTrue("shake too weak: $maxAbs", maxAbs > 0.8f)
        assertTrue("expected several swings, got $crossings crossings", crossings in 3..5)
    }

    @Test
    fun advanceWrapsAroundOneLap() {
        assertEquals(0.25f, MotionMath.advance(0f, 600L, 2400), 1e-5f)
        assertEquals(0.125f, MotionMath.advance(0.875f, 600L, 2400), 1e-5f)
        assertEquals(0.5f, MotionMath.advance(0.5f, 0L, 2400), 0f)
        assertEquals(0.5f, MotionMath.advance(0.5f, 100L, 0), 0f)
    }
}
