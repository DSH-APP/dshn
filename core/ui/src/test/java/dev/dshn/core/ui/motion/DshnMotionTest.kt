package dev.dshn.core.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Spec values from the UI standard (§5). Settle references come from an independent RK4 simulation. */
class DshnMotionTest {

    @Test
    fun durationsMatchTheStandard() {
        assertEquals(100, DshnMotion.Micro)
        assertEquals(180, DshnMotion.Short)
        assertEquals(260, DshnMotion.Medium)
        assertEquals(380, DshnMotion.Long)
        assertEquals(1200, DshnMotion.Beat)
        assertEquals(120, DshnMotion.ReducedFade)
    }

    @Test
    fun exitsTakeEightTenthsOfTheEntrance() {
        assertEquals(304, DshnMotion.exitOf(DshnMotion.Long))
        assertEquals(208, DshnMotion.exitOf(DshnMotion.Medium))
        assertEquals(144, DshnMotion.exitOf(DshnMotion.Short))
        assertEquals(80, DshnMotion.exitOf(DshnMotion.Micro))
    }

    @Test
    fun easingsMatchTheStandard() {
        assertEquals(CubicBezierEasing(0.2f, 0f, 0f, 1f), DshnMotion.Standard)
        assertEquals(CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f), DshnMotion.Enter)
        assertEquals(CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f), DshnMotion.Exit)
        assertEquals(CubicBezierEasing(0.37f, 0f, 0.63f, 1f), DshnMotion.Breath)
    }

    @Test
    fun easingsStartAtZeroEndAtOneAndNeverGoBack() {
        listOf(DshnMotion.Standard, DshnMotion.Enter, DshnMotion.Exit, DshnMotion.Breath).forEach { easing ->
            assertEquals(0f, easing.transform(0f), 1e-4f)
            assertEquals(1f, easing.transform(1f), 1e-4f)
            var previous = easing.transform(0f)
            for (i in 1..100) {
                val y = easing.transform(i / 100f)
                assertTrue("easing went backwards at ${i / 100f}", y >= previous - 1e-4f)
                previous = y
            }
        }
    }

    @Test
    fun springParametersMatchTheStandard() {
        assertSpring(DshnMotion.Snappy, 0.9f, 1400f)
        assertSpring(DshnMotion.Bouncy, 0.62f, 700f)
        assertSpring(DshnMotion.Gentle, 1f, 380f)
        assertSpring(DshnMotion.Firm, 1f, 1600f)
    }

    @Test
    fun springSettleTimesMatchTheTable() {
        // Independent RK4 reference (scratch/spring_check.py): 155.0 / 372.6 / 434.1 / 211.5 ms.
        assertNear(155, DshnMotion.Snappy.settleMillis(), 3)
        assertNear(373, DshnMotion.Bouncy.settleMillis(), 3)
        assertNear(434, DshnMotion.Gentle.settleMillis(), 3)
        assertNear(212, DshnMotion.Firm.settleMillis(), 3)
        // The rounded numbers printed in the standard's table stay within 10 ms.
        assertNear(160, DshnMotion.Snappy.settleMillis(), 10)
        assertNear(370, DshnMotion.Bouncy.settleMillis(), 10)
        assertNear(430, DshnMotion.Gentle.settleMillis(), 10)
        assertNear(210, DshnMotion.Firm.settleMillis(), 10)
    }

    @Test
    fun overshootMatchesTheTable() {
        assertTrue(DshnMotion.Snappy.overshoot() < 0.005)
        assertEquals(0.0835, DshnMotion.Bouncy.overshoot(), 0.002)
        assertEquals(0.0, DshnMotion.Gentle.overshoot(), 0.0)
        assertEquals(0.0, DshnMotion.Firm.overshoot(), 0.0)
    }

    @Test
    fun slowMotionStretchesSpringsFourTimes() {
        val slow = DshnMotion.Gentle.spec<Float>(timeScale = 4f)
        assertEquals(380f / 16f, slow.stiffness, 1e-4f)
        assertEquals(1f, slow.dampingRatio, 0f)
        assertNear(DshnMotion.Gentle.settleMillis() * 4, DshnMotion.Gentle.settleMillis(timeScale = 4f), 4)
        assertNear(DshnMotion.Bouncy.settleMillis() * 4, DshnMotion.Bouncy.settleMillis(timeScale = 4f), 4)
    }

    @Test
    fun loopsAreWholeOrSimpleFractionsOfTheBeat() {
        assertEquals(2400, DshnMotion.BreathCycle)
        assertEquals(1600, DshnMotion.ShimmerCycle)
        assertEquals(2400, DshnMotion.SweepCycle)
        assertEquals(1200, DshnMotion.DotsCycle)
        assertEquals(180, DshnMotion.DotsStagger)
        assertEquals(900, DshnMotion.SpinnerCycle)
        assertEquals(4800, DshnMotion.OrbCycle)
        assertEquals(4800, DshnMotion.CalmCycle)
        assertEquals(20_000L, DshnMotion.CalmAfterMillis)
    }

    @Test
    fun staggerGivesTheFirstSixItemsTheirOwnStart() {
        assertEquals(listOf(0, 30, 60, 90, 120, 150), (0..5).map(DshnMotion::staggerDelay))
        assertEquals(150, DshnMotion.staggerDelay(6))
        assertEquals(150, DshnMotion.staggerDelay(40))
        assertEquals(0, DshnMotion.staggerDelay(-3))
    }

    @Test
    fun safetyAndFeedbackTimings() {
        assertEquals(900, DshnMotion.HoldToConfirm)
        assertEquals(3000, DshnMotion.TwoStepWindow)
        assertEquals(900, DshnMotion.DoneFlash)
        assertEquals(420, DshnMotion.Shake)
        assertEquals(0.92f, DshnMotion.PressScale, 0f)
        assertEquals(0.98f, DshnMotion.PressScaleLarge, 0f)
    }

    private fun assertSpring(spring: DshnSpring, damping: Float, stiffness: Float) {
        val spec = spring.spec<Float>()
        assertEquals(damping, spec.dampingRatio, 0f)
        assertEquals(stiffness, spec.stiffness, 0f)
    }

    private fun assertNear(expected: Int, actual: Int, tolerance: Int) {
        assertTrue("expected $expected ± $tolerance, was $actual", abs(expected - actual) <= tolerance)
    }
}
