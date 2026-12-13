package dev.dshn.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import kotlin.math.floor

/** Visual state of one segment inside [DshnSetupProgress]. */
enum class SetupSegmentState {
    Empty,
    Head,
    Filled
}

/**
 * Pure helper classifying segment [index] in a [totalSegments] bar at progress [fraction] (`0f..1f`).
 * Unit-tested on JVM.
 */
fun setupProgressSegmentState(
    index: Int,
    totalSegments: Int,
    fraction: Float,
    indeterminate: Boolean = false,
    indeterminateHeadIndex: Int = 0
): SetupSegmentState {
    if (totalSegments <= 0 || index !in 0 until totalSegments) return SetupSegmentState.Empty
    if (indeterminate) {
        val head = Math.floorMod(indeterminateHeadIndex, totalSegments)
        return if (index == head) SetupSegmentState.Head else SetupSegmentState.Empty
    }
    val clamped = fraction.coerceIn(0f, 1f)
    if (clamped >= 0.999f) return SetupSegmentState.Filled
    val filledCount = floor(clamped * totalSegments).toInt().coerceIn(0, totalSegments)
    return when {
        index < filledCount -> SetupSegmentState.Filled
        index == filledCount -> SetupSegmentState.Head
        else -> SetupSegmentState.Empty
    }
}

/**
 * Segmented setup/unpack progress bar with glowing cyan head and rolling monospace counter
 * (UI standard §1.5, §9.4 P1, prototype `gSegs`).
 *
 * - Renders [segmentCount] rounded segments in a single [drawWithCache] pass (zero per-frame allocations).
 * - The leading active segment glows in cyan (`liveTail`) with a 2-beat breath (static under reduceMotion).
 * - When [indeterminate] is true, the cyan head glides steadily across the segments on the beat clock.
 */
@Composable
fun DshnSetupProgress(
    title: String,
    fraction: Float,
    modifier: Modifier = Modifier,
    detail: String = "",
    counterText: String? = null,
    indeterminate: Boolean = false,
    segmentCount: Int = 20,
    barHeight: Dp = 8.dp
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val cs = MaterialTheme.colorScheme
    val active = indeterminate || fraction < 0.999f

    val breath = remember { mutableFloatStateOf(1f) }
    val scanPhase = remember { mutableFloatStateOf(0f) }

    HighFrameRateEffect(active = active)
    LaunchedEffect(active, indeterminate, timing) {
        if (!active || timing.reduce) {
            breath.floatValue = 1f
            scanPhase.floatValue = 0f
            return@LaunchedEffect
        }
        val breathCycle = timing.work(DshnMotion.BreathCycle)
        val scanCycle = timing.work(DshnMotion.SweepCycle)
        var last = -1L
        loopFramesNanos { now ->
            breath.floatValue = MotionMath.breathLevelNanos(now, breathCycle)
            if (indeterminate && last >= 0L) {
                scanPhase.floatValue = MotionMath.advanceNanos(scanPhase.floatValue, now - last, scanCycle)
            }
            last = now
        }
    }

    val pct = (fraction.coerceIn(0f, 1f) * 100f).toInt()
    val rightCounter = counterText ?: "$pct%"

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(DshnSpace.X2)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .alignByBaseline()
            )
            Spacer(Modifier.width(DshnSpace.X2))
            DshnRollingNumber(
                text = rightCounter,
                style = DshnType.NumberMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.brandText,
                modifier = Modifier.alignByBaseline()
            )
        }

        val trackColor = cs.outlineVariant.copy(alpha = 0.42f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .drawWithCache {
                    val gapPx = 3.dp.toPx()
                    val count = segmentCount.coerceAtLeast(1)
                    val segWidth = ((size.width - gapPx * (count - 1)) / count).coerceAtLeast(2f)
                    val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    val segSize = Size(segWidth, size.height)
                    onDrawBehind {
                        val indHead = if (indeterminate && !timing.reduce) {
                            floor(scanPhase.floatValue * count).toInt().coerceIn(0, count - 1)
                        } else {
                            0
                        }
                        val pulse = if (timing.reduce) 1f else 0.55f + 0.45f * breath.floatValue
                        for (i in 0 until count) {
                            val left = i * (segWidth + gapPx)
                            val st = setupProgressSegmentState(
                                index = i,
                                totalSegments = count,
                                fraction = fraction,
                                indeterminate = indeterminate,
                                indeterminateHeadIndex = indHead
                            )
                            when (st) {
                                SetupSegmentState.Filled -> {
                                    drawRoundRect(
                                        color = palette.live,
                                        topLeft = Offset(left, 0f),
                                        size = segSize,
                                        cornerRadius = radius
                                    )
                                }
                                SetupSegmentState.Head -> {
                                    if (!timing.reduce) {
                                        val pad = 2.dp.toPx()
                                        drawRoundRect(
                                            color = palette.liveTail,
                                            topLeft = Offset(left - pad * 0.5f, -pad * 0.5f),
                                            size = Size(segWidth + pad, size.height + pad),
                                            cornerRadius = radius,
                                            alpha = palette.glowAlpha * pulse
                                        )
                                    }
                                    drawRoundRect(
                                        color = palette.liveTail,
                                        topLeft = Offset(left, 0f),
                                        size = segSize,
                                        cornerRadius = radius,
                                        alpha = pulse
                                    )
                                }
                                SetupSegmentState.Empty -> {
                                    drawRoundRect(
                                        color = trackColor,
                                        topLeft = Offset(left, 0f),
                                        size = segSize,
                                        cornerRadius = radius
                                    )
                                }
                            }
                        }
                    }
                }
        )

        if (detail.isNotBlank()) {
            Text(
                text = detail,
                style = DshnType.CodeSmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
