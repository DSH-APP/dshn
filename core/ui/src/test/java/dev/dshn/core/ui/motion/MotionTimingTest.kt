package dev.dshn.core.ui.motion

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Reduce motion" removes decorative time but never content or safety time (UI standard §8). */
class MotionTimingTest {

    @Test
    fun reducedMotionZeroesDecorativeTime() {
        val t = MotionTiming(reduce = true)
        assertEquals(0, t.anim(DshnMotion.Long))
        assertEquals(0, t.anim(DshnMotion.Micro))
        assertEquals(0, t.staggerDelay(4))
        assertTrue(t.tween<Float>(DshnMotion.Medium) is SnapSpec<*>)
        assertTrue(t.spring<Float>(DshnMotion.Bouncy) is SnapSpec<*>)
    }

    @Test
    fun reducedMotionKeepsSafetyAndContentTime() {
        val t = MotionTiming(reduce = true)
        assertEquals(900, t.work(DshnMotion.HoldToConfirm))
        assertEquals(3000, t.work(DshnMotion.TwoStepWindow))
        assertEquals(20_000L, t.work(DshnMotion.CalmAfterMillis))
        assertEquals(120, t.reducedFade())
    }

    @Test
    fun slowMotionStretchesEverythingFourTimes() {
        val t = MotionTiming(timeScale = 4f)
        assertEquals(1040, t.anim(DshnMotion.Medium))
        assertEquals(3600, t.work(DshnMotion.HoldToConfirm))
        assertEquals(480, t.reducedFade())
        assertEquals(600, t.staggerDelay(5))
        val tween = t.tween<Float>(DshnMotion.Medium, delayMillis = 30) as TweenSpec<Float>
        assertEquals(1040, tween.durationMillis)
        assertEquals(120, tween.delay)
        assertEquals(DshnMotion.Standard, tween.easing)
        val spring = t.spring<Float>(DshnMotion.Gentle) as SpringSpec<Float>
        assertEquals(380f / 16f, spring.stiffness, 1e-4f)
    }

    @Test
    fun defaultTimingChangesNothing() {
        val t = MotionTiming.Default
        assertEquals(260, t.anim(260))
        assertEquals(900, t.work(900))
        val tween = t.tween<Float>(DshnMotion.Short, DshnMotion.Exit) as TweenSpec<Float>
        assertEquals(180, tween.durationMillis)
        assertEquals(DshnMotion.Exit, tween.easing)
        val spring = t.spring<Float>(DshnMotion.Snappy) as SpringSpec<Float>
        assertEquals(0.9f, spring.dampingRatio, 0f)
        assertEquals(1400f, spring.stiffness, 0f)
    }

    @Test
    fun equalPoliciesAreEqualSoEffectsDoNotRestart() {
        assertEquals(MotionTiming(reduce = false, timeScale = 1f), MotionTiming())
        assertEquals(MotionTiming(true, 4f).hashCode(), MotionTiming(true, 4f).hashCode())
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroTimeScaleIsRejected() {
        MotionTiming(timeScale = 0f)
    }
}
