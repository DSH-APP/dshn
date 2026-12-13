package dev.dshn.core.ui.motion

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import dev.dshn.core.ui.components.typingDotHop
import dev.dshn.core.ui.components.typingDotHopNanos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RefreshRateAndMotionNanosTest {

    @Test
    fun advanceNanosHasZeroJitterAndZeroDriftAt60HzAnd120Hz() {
        val cycle = DshnMotion.SweepCycle // 2400 ms = 144 frames @ 60 Hz, 288 frames @ 120 Hz
        val rates = listOf(60 to 16_666_667L, 90 to 11_111_111L, 120 to 8_333_333L)
        for ((hz, frameNanos) in rates) {
            val framesPerLap = (cycle * hz) / 1000
            var phase = 0f
            val expectedStep = frameNanos.toDouble() / (cycle * 1_000_000.0)
            repeat(framesPerLap) {
                val next = MotionMath.advanceNanos(phase, frameNanos, cycle)
                val delta = if (next >= phase) next - phase else (1f - phase) + next
                assertEquals("step mismatch at ${hz}Hz", expectedStep, delta.toDouble(), 1e-5)
                phase = next
            }
            val wrapError = minOf(phase, 1f - phase)
            assertTrue("cumulative drift too high at ${hz}Hz: $wrapError", wrapError < 1e-3f)
        }
    }

    @Test
    fun breathLevelNanosMatchesExactMillisecondsAndSmoothAt120Hz() {
        val cycle = DshnMotion.BreathCycle
        assertEquals(0f, MotionMath.breathLevelNanos(0L, cycle), 1e-5f)
        assertEquals(1f, MotionMath.breathLevelNanos(cycle / 2L * 1_000_000L, cycle), 1e-5f)
        assertEquals(0f, MotionMath.breathLevelNanos(cycle.toLong() * 1_000_000L, cycle), 1e-5f)

        // Sub-millisecond frames at 120 Hz (8.333 ms) should be strictly monotonic on the rising half.
        var prev = -1f
        val stepNanos = 8_333_333L
        for (frame in 0..140) {
            val lv = MotionMath.breathLevelNanos(frame * stepNanos, cycle)
            assertTrue("non-monotonic breath at 120Hz frame $frame: $prev -> $lv", lv >= prev - 1e-6f)
            prev = lv
        }
    }

    @Test
    fun typingDotHopNanosAlignsWithMillisecondVersionAndSmoothAt120Hz() {
        for (dot in 0..2) {
            for (ms in 0L..1200L step 60L) {
                assertEquals(
                    typingDotHop(ms, dot),
                    typingDotHopNanos(ms * 1_000_000L, dot),
                    1e-5f
                )
            }
        }
        // Check mid-frame 120 Hz sample (8.333 ms) sits strictly between 8 ms and 9 ms on rising edge.
        val low = typingDotHopNanos(8_000_000L, 0)
        val mid = typingDotHopNanos(8_333_333L, 0)
        val high = typingDotHopNanos(9_000_000L, 0)
        assertTrue("expected $low <= $mid <= $high", mid in low..high)
    }

    @Test
    fun displayRefreshInfoAdaptsTo60HzAnd120HzPanels() {
        val panel60 = computeDisplayRefreshInfo(60f, listOf(60f))
        assertFalse(panel60.isHighRefreshRate)
        assertEquals(16.666f, panel60.frameBudgetMs, 0.05f)

        val panel120 = computeDisplayRefreshInfo(120f, listOf(60f, 90f, 120f))
        assertTrue(panel120.isHighRefreshRate)
        assertEquals(120f, panel120.maxSupportedHz, 0.01f)
        assertEquals(8.333f, panel120.frameBudgetMs, 0.05f)

        val capped60 = computeDisplayRefreshInfo(60f, listOf(60f, 120f))
        assertFalse(capped60.isHighRefreshRate)
        assertEquals(120f, capped60.maxSupportedHz, 0.01f)

        val fallback = computeDisplayRefreshInfo(Float.NaN, emptyList())
        assertEquals(60f, fallback.currentHz, 0.01f)
    }

    @Test
    fun unitSpringUses120HzVisibilityThresholdAndSnapsWhenReduced() {
        val activeSpec = MotionTiming.Default.unitSpring(DshnMotion.Snappy) as SpringSpec<Float>
        assertEquals(DshnMotion.UnitFloatVisibilityThreshold, activeSpec.visibilityThreshold)
        assertTrue(abs(activeSpec.stiffness - DshnMotion.Snappy.stiffness) < 1e-3f)

        val reducedSpec = MotionTiming(reduce = true).unitSpring(DshnMotion.Snappy)
        assertTrue(reducedSpec is SnapSpec)
    }
}
