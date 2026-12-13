package dev.dshn.core.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * DSHN motion tokens (UI standard §5). One beat = 1200 ms and every loop is a whole or simple fraction of a beat.
 *
 * Use durations through [MotionTiming] (see [currentMotionTiming]) so "reduce motion" and the catalog's
 * slow motion apply; reading the raw constants skips both.
 */
object DshnMotion {
    /** Press, icon colour change. */
    const val Micro = 100

    /** Switches, checks, chips, fades. */
    const val Short = 180

    /** Expand/collapse, menus, a new message rising. */
    const val Medium = 260

    /** Bottom sheets, a card growing into a sheet, page changes. */
    const val Long = 380

    /** The base of every loop. */
    const val Beat = 1200

    /** Exits take 0.8x the matching entrance. */
    const val ExitFactor = 0.8f

    /** Exit duration for an entrance of [enterMillis], e.g. 380 → 304. */
    fun exitOf(enterMillis: Int): Int = (enterMillis * ExitFactor).roundToInt()

    /** Under reduced motion, movement and shape changes become a fade of this length (§8). */
    const val ReducedFade = 120

    /** Most state changes. */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Things appearing or expanding. */
    val Enter: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Things leaving. */
    val Exit: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Breathing and blinking (sine-like). */
    val Breath: Easing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)

    /** Small state changes: switch thumb, chips, digits, press release. About 155 ms, almost no overshoot. */
    val Snappy = DshnSpring(dampingRatio = 0.9f, stiffness = 1400f)

    /** Icon morphs, menus popping, the success tick. About 373 ms, about 8% overshoot. */
    val Bouncy = DshnSpring(dampingRatio = 0.62f, stiffness = 700f)

    /** Height changes, expand/collapse, the task-rail dot moving. About 434 ms, no overshoot. */
    val Gentle = DshnSpring(dampingRatio = 1f, stiffness = 380f)

    /** Everything around high-risk actions. About 212 ms, no overshoot. */
    val Firm = DshnSpring(dampingRatio = 1f, stiffness = 1600f)

    /** Breathing: one breath per 2 beats. */
    const val BreathCycle = Beat * 2

    /** Thinking shimmer: one sweep per 1.33 beats. */
    const val ShimmerCycle = 1600

    /** Running border: one lap per 2 beats. */
    const val SweepCycle = Beat * 2

    /** Typing dots: 1 beat; dots start [DotsStagger] apart. */
    const val DotsCycle = Beat
    const val DotsStagger = Beat * 15 / 100

    /** Spinner: one turn per 0.75 beat. */
    const val SpinnerCycle = Beat * 3 / 4

    /** Voice orb: one cycle per 4 beats. */
    const val OrbCycle = Beat * 4

    /** After this long in one running/thinking state the glow fades and loops slow down to [CalmCycle]. */
    const val CalmAfterMillis = 20_000L
    const val CalmCycle = Beat * 4

    /** Lists and menus: each item starts 30 ms after the previous one. */
    const val StaggerStep = 30

    /** Only the first 6 items get their own start time; later items start with the 6th. */
    const val StaggerMaxItems = 6

    /** Success wave across cells. */
    const val SuccessWaveStep = 40

    /** Start delay of item [index] in a staggered list. */
    fun staggerDelay(index: Int): Int = min(index.coerceAtLeast(0), StaggerMaxItems - 1) * StaggerStep

    /** Hold-to-approve for high-risk actions. Content time: reduced motion does not shorten it. */
    const val HoldToConfirm = 900

    /** Assistive two-tap approval: the second tap must come within this window. */
    const val TwoStepWindow = 3000

    /** A finished tool stays green this long before the light fades. */
    const val DoneFlash = 900

    /** Error shake. */
    const val Shake = 420

    /** Pressed scale for buttons; [PressScaleLarge] for cards and whole rows. */
    const val PressScale = 0.92f
    const val PressScaleLarge = 0.98f

    /**
     * Visibility threshold for unit-range float springs (scale, alpha, 0..1 fraction).
     * Compose's default 0.01f stops a 0.98 → 1.00 press spring halfway through, which is visibly
     * abrupt on 120 Hz displays; 0.0005f lets the tail settle cleanly across every frame.
     */
    const val UnitFloatVisibilityThreshold = 0.0005f

    /** New content rises this far (dp) while fading in. */
    const val RiseOffsetDp = 14f
}

/**
 * A spring in Compose terms (`spring(dampingRatio, stiffness)`), with its settle time and overshoot
 * so the catalog and tests can show the real numbers.
 */
@Immutable
data class DshnSpring(val dampingRatio: Float, val stiffness: Float) {

    /** Compose spec. [timeScale] > 1 slows the spring down (stiffness / scale², same damping ratio). */
    fun <T> spec(timeScale: Float = 1f, visibilityThreshold: T? = null): SpringSpec<T> =
        spring(
            dampingRatio = dampingRatio,
            stiffness = stiffness / (timeScale * timeScale),
            visibilityThreshold = visibilityThreshold
        )

    /** Time (ms) for a unit step from rest to stay within ±[band] of the target (mass 1). */
    fun settleMillis(band: Double = 0.002, timeScale: Float = 1f): Int =
        SpringMath.settleMillis(
            zeta = dampingRatio.toDouble(),
            stiffness = stiffness.toDouble() / (timeScale * timeScale),
            band = band
        )

    /** Peak overshoot past the target for a unit step from rest, as a fraction (0.08 = 8%). */
    fun overshoot(): Double = SpringMath.overshoot(dampingRatio.toDouble())
}

/** Closed-form damped spring, unit mass, starting at displacement 1 with zero velocity. */
internal object SpringMath {
    private const val LIMIT_MS = 20_000

    fun displacement(zeta: Double, stiffness: Double, tSeconds: Double): Double {
        val w = sqrt(stiffness)
        return when {
            zeta < 1.0 -> {
                val wd = w * sqrt(1.0 - zeta * zeta)
                exp(-zeta * w * tSeconds) * (cos(wd * tSeconds) + (zeta * w / wd) * sin(wd * tSeconds))
            }
            zeta == 1.0 -> exp(-w * tSeconds) * (1.0 + w * tSeconds)
            else -> {
                val s = sqrt(zeta * zeta - 1.0)
                val r1 = -w * (zeta - s)
                val r2 = -w * (zeta + s)
                val c1 = r2 / (r2 - r1)
                val c2 = -r1 / (r2 - r1)
                c1 * exp(r1 * tSeconds) + c2 * exp(r2 * tSeconds)
            }
        }
    }

    fun settleMillis(zeta: Double, stiffness: Double, band: Double): Int {
        var lastOutside = -1
        for (ms in 0..LIMIT_MS) {
            if (abs(displacement(zeta, stiffness, ms / 1000.0)) > band) lastOutside = ms
        }
        return lastOutside + 1
    }

    fun overshoot(zeta: Double): Double =
        if (zeta >= 1.0) 0.0 else exp(-PI * zeta / sqrt(1.0 - zeta * zeta))
}
