package dev.dshn.core.ui.components

import android.graphics.Matrix as AndroidMatrix
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import dev.dshn.core.ui.tr
import kotlin.math.abs
import kotlin.math.sin

/**
 * Pure scale mapping from normalized voice amplitude (`0f..1f`) to orb scale (`1.0f..1.22f`).
 * Unit-tested on JVM.
 */
internal fun voiceOrbTargetScale(recording: Boolean, amplitude: Float, reduceMotion: Boolean): Float {
    if (!recording || reduceMotion) return 1f
    val clamped = amplitude.coerceIn(0f, 1f)
    return 1f + 0.22f * clamped
}

/**
 * Volume-reactive 4-beat voice orb (UI standard §5.4, §9.4 P1, prototype `gOrb`).
 *
 * - While [recording], rotates a cached sweep-gradient orb once every 4 beats (4800 ms) using the
 *   nanosecond frame clock (zero per-frame allocation, silky at 60 Hz & 120 Hz) and scales smoothly
 *   with live microphone [amplitude] via the Snappy spring.
 * - Under reduced motion, loops stop completely and show a calm static ring in the active tint.
 */
@Composable
fun DshnVoiceOrb(
    recording: Boolean,
    amplitude: Float,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    iconSize: Dp = (size.value * 0.38f).dp
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme

    val rotation = remember { mutableFloatStateOf(0f) }
    val breath = remember { mutableFloatStateOf(0.5f) }

    HighFrameRateEffect(active = recording)
    LaunchedEffect(recording, timing) {
        if (!recording || timing.reduce) {
            breath.floatValue = 1f
            return@LaunchedEffect
        }
        val orbCycle = timing.work(DshnMotion.OrbCycle)
        val breathCycle = timing.work(DshnMotion.BreathCycle)
        var last = -1L
        loopFramesNanos { now ->
            if (last >= 0L) {
                rotation.floatValue = MotionMath.advanceNanos(rotation.floatValue / 360f, now - last, orbCycle) * 360f
            }
            breath.floatValue = MotionMath.breathLevelNanos(now, breathCycle)
            last = now
        }
    }

    val orbScale by animateFloatAsState(
        targetValue = voiceOrbTargetScale(recording, amplitude, timing.reduce),
        animationSpec = timing.unitSpring(DshnMotion.Snappy),
        label = "voiceOrbScale"
    )
    val haloAlpha by animateFloatAsState(
        targetValue = if (recording) 1f else 0f,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "voiceOrbHalo"
    )

    val idleColor = cs.surfaceVariant
    val activeIconTint = if (semantic.isDark) cs.onPrimary else Color.White
    val iconTint = if (recording) activeIconTint else cs.onSurfaceVariant

    Box(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val coreRadius = this.size.minDimension * 0.36f
                val shader = SweepGradientShader(
                    center = center,
                    colors = listOf(palette.live, palette.liveTail, palette.think, palette.live)
                )
                val brush = ShaderBrush(shader)
                val matrix = AndroidMatrix()
                onDrawBehind {
                    val h = haloAlpha
                    val s = orbScale
                    if (recording && !timing.reduce) {
                        matrix.setRotate(rotation.floatValue, center.x, center.y)
                        shader.setLocalMatrix(matrix)
                    }
                    if (h > 0.001f) {
                        val ringFactor = if (timing.reduce) 1.16f else (1.12f + 0.24f * (s - 1f) / 0.22f + 0.08f * breath.floatValue)
                        drawCircle(
                            brush = brush,
                            radius = coreRadius * ringFactor * 1.15f,
                            center = center,
                            alpha = palette.glowAlpha * 0.45f * h
                        )
                        drawCircle(
                            color = palette.liveTail,
                            radius = coreRadius * ringFactor,
                            center = center,
                            alpha = palette.glowAlpha * 0.65f * h
                        )
                    }
                    if (recording) {
                        drawCircle(
                            brush = brush,
                            radius = coreRadius * s,
                            center = center
                        )
                    } else {
                        drawCircle(
                            color = idleColor,
                            radius = coreRadius,
                            center = center
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    val iconScale = 1f + (orbScale - 1f) * 0.45f
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
    }
}

/**
 * Interactive hold-to-speak voice orb (also supports tap-to-toggle for accessibility/TalkBack).
 * Fires [DshnHaptic.GestureStart] on hold start and [DshnHaptic.GestureEnd] on release.
 */
@Composable
fun DshnHoldToSpeakOrb(
    modifier: Modifier = Modifier,
    liveAmplitude: Float? = null,
    onStartRecording: () -> Unit = {},
    onStopRecording: () -> Unit = {}
) {
    val timing = currentMotionTiming()
    val view = LocalView.current
    var recording by remember { mutableStateOf(false) }
    val simulatedAmp = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(recording, liveAmplitude, timing) {
        if (!recording || liveAmplitude != null || timing.reduce) {
            simulatedAmp.floatValue = 0f
            return@LaunchedEffect
        }
        loopFramesNanos { nowNanos ->
            val tSec = nowNanos / 1_000_000_000.0
            simulatedAmp.floatValue = abs(sin(tSec * 7.6) * sin(tSec * 2.7 + 1.3)).toFloat()
        }
    }

    val effectiveAmp = liveAmplitude ?: simulatedAmp.floatValue
    val statusText = if (recording) tr("正在听…松手发送", "Listening… release to send") else tr("按住说话", "Hold to speak")
    val stateDesc = if (recording) tr("正在录音", "Recording") else tr("未录音", "Idle")

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DshnSpace.X2)
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = statusText
                    stateDescription = stateDesc
                    onClick(label = statusText) {
                        if (recording) {
                            recording = false
                            DshnHaptics.perform(view, DshnHaptic.GestureEnd)
                            onStopRecording()
                        } else {
                            recording = true
                            DshnHaptics.perform(view, DshnHaptic.GestureStart)
                            onStartRecording()
                        }
                        true
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        recording = true
                        DshnHaptics.perform(view, DshnHaptic.GestureStart)
                        onStartRecording()
                        waitForUpOrCancellation()
                        if (recording) {
                            recording = false
                            DshnHaptics.perform(view, DshnHaptic.GestureEnd)
                            onStopRecording()
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            DshnVoiceOrb(
                recording = recording,
                amplitude = effectiveAmp,
                size = 84.dp,
                iconSize = 26.dp
            )
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = if (recording) DshnLight.colors.brandText else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
