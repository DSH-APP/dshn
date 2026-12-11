package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr

/**
 * State of the merged composer action button (UI standard §9.4).
 *
 * - [Mic]: empty draft in voice-capable builds; tap starts recording.
 * - [Recording]: actively recording voice; red fill, tap stops & transcribes.
 * - [Send]: non-empty draft or attachments ready; primary text-blue fill (`#3D5AF1` light / `#7C93FF` dark).
 * - [Stop]: model streaming; dark circle with a 1-beat rotating live-blue outer ring.
 */
enum class SendButtonMode {
    Mic,
    Recording,
    Send,
    Stop
}

/**
 * Morphing Mic / Send / Stop action button (UI standard §5.5, §9.4, §11.8).
 *
 * Icons morph via opacity (Short 180 ms) + Bouncy scale/rotation; under reduced motion they cross-fade
 * cleanly over 120 ms without scale or rotation. Primary Send fill uses [DshnLight.colors.brandText]
 * to meet WCAG 4.5:1 contrast with white/onPrimary icons.
 */
@Composable
fun DshnSendButton(
    mode: SendButtonMode,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    val targetContainer = when (mode) {
        SendButtonMode.Mic -> Color.Transparent
        SendButtonMode.Recording -> cs.error
        SendButtonMode.Send -> if (enabled) palette.brandText else cs.surfaceVariant
        SendButtonMode.Stop -> cs.onSurface
    }
    val targetContent = when (mode) {
        SendButtonMode.Mic -> if (enabled) cs.onSurfaceVariant else cs.outline
        SendButtonMode.Recording -> cs.onError
        SendButtonMode.Send -> when {
            !enabled -> cs.outline
            semantic.isDark -> cs.onPrimary
            else -> Color.White
        }
        SendButtonMode.Stop -> cs.background
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "sendBg"
    )
    val contentColor by animateColorAsState(
        targetValue = targetContent,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "sendFg"
    )

    val ringAlpha by animateFloatAsState(
        targetValue = if (mode == SendButtonMode.Stop) 1f else 0f,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "sendRingAlpha"
    )
    val ringAngle = remember { mutableFloatStateOf(0f) }

    HighFrameRateEffect(active = mode == SendButtonMode.Stop)
    LaunchedEffect(mode, timing) {
        if (mode != SendButtonMode.Stop || timing.reduce) return@LaunchedEffect
        val cycle = timing.work(DshnMotion.Beat)
        var last = -1L
        loopFramesNanos { now ->
            if (last >= 0L) {
                ringAngle.floatValue = MotionMath.advanceNanos(ringAngle.floatValue / 360f, now - last, cycle) * 360f
            }
            last = now
        }
    }

    val label = when (mode) {
        SendButtonMode.Mic -> tr("语音输入", "Voice input")
        SendButtonMode.Recording -> tr("停止录音", "Stop recording")
        SendButtonMode.Send -> tr("发送", "Send")
        SendButtonMode.Stop -> tr("停止", "Stop")
    }

    Box(
        modifier = modifier
            .size(size)
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScale)
            .drawWithCache {
                val strokeWidth = 2.2.dp.toPx()
                val pad = 3.dp.toPx()
                val ringTopLeft = Offset(-pad, -pad)
                val ringSize = Size(this.size.width + pad * 2f, this.size.height + pad * 2f)
                val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                onDrawBehind {
                    val a = ringAlpha
                    if (a > 0.001f) {
                        drawArc(
                            color = palette.live,
                            startAngle = if (timing.reduce) -90f else ringAngle.floatValue - 90f,
                            sweepAngle = if (timing.reduce) 140f else 90f,
                            useCenter = false,
                            topLeft = ringTopLeft,
                            size = ringSize,
                            style = stroke,
                            alpha = if (timing.reduce) a * 0.55f else a
                        )
                    }
                }
            }
            .clip(CircleShape)
            .background(containerColor)
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    when (mode) {
                        SendButtonMode.Send -> DshnHaptics.perform(view, DshnHaptic.KeyTap)
                        SendButtonMode.Mic -> DshnHaptics.perform(view, DshnHaptic.GestureStart)
                        SendButtonMode.Recording -> DshnHaptics.perform(view, DshnHaptic.GestureEnd)
                        SendButtonMode.Stop -> Unit
                    }
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        MorphIconSlot(active = mode == SendButtonMode.Mic) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        }
        MorphIconSlot(active = mode == SendButtonMode.Recording) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
        }
        MorphIconSlot(active = mode == SendButtonMode.Send) {
            Icon(
                imageVector = Icons.Rounded.ArrowUpward,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(19.dp)
            )
        }
        MorphIconSlot(active = mode == SendButtonMode.Stop) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(contentColor)
            )
        }
    }
}

@Composable
private fun MorphIconSlot(
    active: Boolean,
    content: @Composable () -> Unit
) {
    val timing = currentMotionTiming()
    val alpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (timing.reduce) {
            androidx.compose.animation.core.tween(timing.reducedFade())
        } else {
            timing.tween(DshnMotion.Short)
        },
        label = "sendIconAlpha"
    )
    val scale by animateFloatAsState(
        targetValue = if (active || timing.reduce) 1f else 0.4f,
        animationSpec = timing.unitSpring(DshnMotion.Bouncy),
        label = "sendIconScale"
    )
    val rotation by animateFloatAsState(
        targetValue = if (active || timing.reduce) 0f else -40f,
        animationSpec = timing.spring(DshnMotion.Bouncy),
        label = "sendIconRot"
    )
    Box(
        modifier = Modifier.graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
            rotationZ = rotation
        },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
