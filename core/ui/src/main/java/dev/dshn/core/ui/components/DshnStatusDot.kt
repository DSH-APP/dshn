package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos

/**
 * Five visual states of the agent status dot (UI standard §9.4).
 *
 * - [Idle]: runtime stopped / unconfigured (muted static dot).
 * - [Booting]: runtime starting (brand-blue dot with rotating outer arc at 0.75 beat).
 * - [Ready]: runtime healthy and idle (calm green dot).
 * - [Busy]: agent actively streaming or running tools (brand-blue dot with 2-beat breathing halo).
 * - [Error]: runtime error (red dot that pings outward twice and stops — never loops red).
 */
enum class AgentDotState {
    Idle,
    Booting,
    Ready,
    Busy,
    Error
}

/**
 * Unified beat-synced status indicator (UI standard §5.4, §9.4).
 *
 * All animated phases are read in the draw phase only (zero per-frame recomposition).
 * Under reduced motion, loops stop completely and show clean static states.
 */
@Composable
fun DshnStatusDot(
    state: AgentDotState,
    modifier: Modifier = Modifier,
    dotSize: Dp = 8.dp,
    stateLabel: String? = null
) {
    val palette = DshnLight.colors
    val outlineColor = MaterialTheme.colorScheme.outline
    val timing = currentMotionTiming()

    val targetColor = when (state) {
        AgentDotState.Idle -> outlineColor
        AgentDotState.Booting -> palette.live
        AgentDotState.Ready -> palette.done
        AgentDotState.Busy -> palette.live
        AgentDotState.Error -> palette.failed
    }
    val dotColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = timing.tween(DshnMotion.Medium),
        label = "statusDotColor"
    )

    val spinAngle = remember { mutableFloatStateOf(0f) }
    val breathLevel = remember { mutableFloatStateOf(0.5f) }
    val errorPing = remember { Animatable(1f) }

    HighFrameRateEffect(active = state == AgentDotState.Booting || state == AgentDotState.Busy)
    LaunchedEffect(state, timing) {
        if (timing.reduce) {
            breathLevel.floatValue = 1f
            return@LaunchedEffect
        }
        when (state) {
            AgentDotState.Booting -> {
                val cycle = timing.work(DshnMotion.SpinnerCycle)
                var last = -1L
                loopFramesNanos { now ->
                    if (last >= 0L) {
                        spinAngle.floatValue = MotionMath.advanceNanos(spinAngle.floatValue / 360f, now - last, cycle) * 360f
                    }
                    last = now
                }
            }
            AgentDotState.Busy -> {
                val cycle = timing.work(DshnMotion.BreathCycle)
                loopFramesNanos { now ->
                    breathLevel.floatValue = MotionMath.breathLevelNanos(now, cycle)
                }
            }
            else -> breathLevel.floatValue = 0f
        }
    }

    // Error pings twice on entry and then settles silently (UI standard §1.4: never loop red).
    LaunchedEffect(state, timing.reduce) {
        if (state == AgentDotState.Error && !timing.reduce) {
            repeat(2) {
                errorPing.snapTo(0f)
                errorPing.animateTo(1f, tween(timing.work(DshnMotion.Beat), easing = DshnMotion.Exit))
            }
        } else {
            errorPing.snapTo(1f)
        }
    }

    val canvasSize = dotSize + 10.dp
    val semModifier = if (stateLabel != null) {
        Modifier.semantics { stateDescription = stateLabel }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(semModifier)
            .size(canvasSize)
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val coreRadius = dotSize.toPx() / 2f
                val arcStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                val arcRadius = coreRadius + 3.5.dp.toPx()
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

                onDrawBehind {
                    when (state) {
                        AgentDotState.Busy -> {
                            if (timing.reduce) {
                                drawCircle(
                                    color = dotColor,
                                    radius = coreRadius + 3.dp.toPx(),
                                    center = center,
                                    alpha = 0.25f
                                )
                            } else {
                                val lv = breathLevel.floatValue
                                val haloRadius = coreRadius * (1.1f + 1.0f * lv)
                                drawCircle(
                                    color = dotColor,
                                    radius = haloRadius,
                                    center = center,
                                    alpha = 0.34f * lv
                                )
                            }
                        }
                        AgentDotState.Booting -> {
                            drawArc(
                                color = dotColor,
                                startAngle = if (timing.reduce) -90f else spinAngle.floatValue - 90f,
                                sweepAngle = if (timing.reduce) 140f else 110f,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = arcStroke,
                                alpha = if (timing.reduce) 0.55f else 0.9f
                            )
                        }
                        AgentDotState.Error -> {
                            val p = errorPing.value
                            if (p < 0.999f) {
                                drawCircle(
                                    color = dotColor,
                                    radius = coreRadius * (1f + 1.4f * p),
                                    center = center,
                                    alpha = 0.5f * (1f - p)
                                )
                            }
                        }
                        AgentDotState.Idle, AgentDotState.Ready -> Unit
                    }
                    drawCircle(color = dotColor, radius = coreRadius, center = center)
                }
            }
    )
}
