package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.motion.shakeOnce
import dev.dshn.core.ui.tr

/** Lifecycle state of [DshnConfigTestButton] (UI standard §9.4 P1). */
enum class ConfigTestStatus {
    Idle,
    Testing,
    Success,
    Failed
}

/**
 * Pure helper resolving the button's display status from running flag and test outcome.
 * Unit-tested on JVM.
 */
fun resolveConfigTestStatus(
    running: Boolean,
    hasReport: Boolean,
    passed: Boolean
): ConfigTestStatus = when {
    running -> ConfigTestStatus.Testing
    !hasReport -> ConfigTestStatus.Idle
    passed -> ConfigTestStatus.Success
    else -> ConfigTestStatus.Failed
}

/**
 * Morphing configuration-test button (UI standard §9.4 P1, prototype `gTest`).
 *
 * - [ConfigTestStatus.Idle]: brand text-blue pill (`#3D5AF1` light / `#7C93FF` dark).
 * - [ConfigTestStatus.Testing]: smoothly collapses width with [DshnMotion.Gentle] into a circular
 *   spinner rotating at 0.75 beat (900 ms) on the nanosecond frame clock.
 * - [ConfigTestStatus.Success]: expands to a WCAG-compliant green pill showing check + optional
 *   monospace latency (`312 ms`) and triggers [DshnHaptics.confirm].
 * - [ConfigTestStatus.Failed]: turns red, shakes once ([shakeOnce]), and triggers [DshnHaptics.reject].
 */
@Composable
fun DshnConfigTestButton(
    status: ConfigTestStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    idleLabel: String = tr("测试配置", "Test config"),
    successLabel: String = tr("可用", "OK"),
    failedLabel: String = tr("连接失败", "Failed"),
    latencyMs: Long? = null
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    var failShakeNonce by remember { mutableIntStateOf(0) }
    var lastStatus by remember { mutableIntStateOf(status.ordinal) }
    LaunchedEffect(status) {
        if (status.ordinal != lastStatus) {
            when (status) {
                ConfigTestStatus.Success -> DshnHaptics.confirm(view)
                ConfigTestStatus.Failed -> {
                    failShakeNonce++
                    DshnHaptics.reject(view)
                }
                else -> Unit
            }
            lastStatus = status.ordinal
        }
    }

    // Light success pill uses #15803D (>5.1:1 with white); dark uses #4ADE80 with deep green ink (>10:1).
    val successBg = if (semantic.isDark) palette.done else Color(0xFF15803D)
    val successFg = if (semantic.isDark) Color(0xFF052E16) else Color.White
    val primaryBg = if (enabled || status == ConfigTestStatus.Testing) palette.brandText else cs.surfaceVariant
    val primaryFg = when {
        !enabled && status == ConfigTestStatus.Idle -> cs.outline
        semantic.isDark -> cs.onPrimary
        else -> Color.White
    }

    val containerColor by animateColorAsState(
        targetValue = when (status) {
            ConfigTestStatus.Idle, ConfigTestStatus.Testing -> primaryBg
            ConfigTestStatus.Success -> successBg
            ConfigTestStatus.Failed -> cs.error
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "cfgTestBg"
    )
    val contentColor by animateColorAsState(
        targetValue = when (status) {
            ConfigTestStatus.Idle, ConfigTestStatus.Testing -> primaryFg
            ConfigTestStatus.Success -> successFg
            ConfigTestStatus.Failed -> cs.onError
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "cfgTestFg"
    )

    val spinAngle = remember { mutableFloatStateOf(0f) }
    HighFrameRateEffect(active = status == ConfigTestStatus.Testing)
    LaunchedEffect(status, timing) {
        if (status != ConfigTestStatus.Testing || timing.reduce) return@LaunchedEffect
        val cycle = timing.work(DshnMotion.SpinnerCycle)
        var last = -1L
        loopFramesNanos { now ->
            if (last >= 0L) {
                spinAngle.floatValue = MotionMath.advanceNanos(spinAngle.floatValue / 360f, now - last, cycle) * 360f
            }
            last = now
        }
    }

    val clickableEnabled = enabled && status != ConfigTestStatus.Testing

    Surface(
        onClick = onClick,
        enabled = clickableEnabled,
        shape = DshnShape.Full,
        color = containerColor,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 44.dp)
            .shakeOnce(trigger = failShakeNonce.takeIf { it > 0 })
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScale)
            .animateContentSize(animationSpec = timing.spring(DshnMotion.Gentle))
    ) {
        if (status == ConfigTestStatus.Testing) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .drawWithCache {
                            val strokePx = 2.2.dp.toPx()
                            val inset = strokePx / 2f
                            val arcSize = Size(size.width - strokePx, size.height - strokePx)
                            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                            onDrawBehind {
                                drawArc(
                                    color = contentColor.copy(alpha = 0.25f),
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = stroke
                                )
                                drawArc(
                                    color = contentColor,
                                    startAngle = if (timing.reduce) -90f else spinAngle.floatValue - 90f,
                                    sweepAngle = if (timing.reduce) 140f else 105f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = stroke
                                )
                            }
                        }
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = DshnSpace.X4, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                val icon = when (status) {
                    ConfigTestStatus.Idle -> Icons.Rounded.PlayArrow
                    ConfigTestStatus.Success -> Icons.Rounded.Check
                    ConfigTestStatus.Failed -> Icons.Rounded.ErrorOutline
                    ConfigTestStatus.Testing -> Icons.Rounded.PlayArrow
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                val label = when (status) {
                    ConfigTestStatus.Idle -> idleLabel
                    ConfigTestStatus.Success -> successLabel
                    ConfigTestStatus.Failed -> failedLabel
                    ConfigTestStatus.Testing -> idleLabel
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alignByBaseline()
                )
                if (status == ConfigTestStatus.Success && latencyMs != null && latencyMs > 0L) {
                    Text(
                        text = " · ",
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor.copy(alpha = 0.85f),
                        modifier = Modifier.alignByBaseline()
                    )
                    Text(
                        text = "${latencyMs} ms",
                        style = DshnType.NumberSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline()
                    )
                }
            }
        }
    }
}
