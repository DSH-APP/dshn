package dev.dshn.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos

/**
 * Sub-millisecond hop curve for one typing dot (UI standard §5.4) so 60 Hz and 120 Hz frames advance
 * smoothly without integer-millisecond step jitter.
 */
internal fun typingDotHopNanos(
    frameTimeNanos: Long,
    dotIndex: Int,
    cycleMillis: Int = DshnMotion.DotsCycle,
    staggerMillis: Int = DshnMotion.DotsStagger
): Float {
    if (cycleMillis <= 0) return 0f
    val cycleNanos = cycleMillis.toLong() * MotionMath.NANOS_PER_MS_LONG
    val staggerNanos = staggerMillis.toLong() * MotionMath.NANOS_PER_MS_LONG
    val shifted = frameTimeNanos - dotIndex.toLong() * staggerNanos
    val phase = (Math.floorMod(shifted, cycleNanos).toDouble() / cycleNanos.toDouble()).toFloat()
    if (phase >= 0.6f) return 0f
    val triangle = if (phase < 0.3f) phase / 0.3f else (0.6f - phase) / 0.3f
    return DshnMotion.Breath.transform(triangle.coerceIn(0f, 1f))
}

/**
 * Pure hop curve for one typing dot (UI standard §5.4).
 *
 * Each dot hops during the first 60% of the 1-beat cycle (peaking at 30%) and rests on the baseline for
 * the remaining 40%. With three dots staggered by 0.15 beat (180 ms), the whole triplet is completely still
 * for only 10% of the beat (120 ms).
 *
 * Returns a 0..1 hop factor (0 = resting on baseline, 1 = peak).
 */
internal fun typingDotHop(
    frameTimeMillis: Long,
    dotIndex: Int,
    cycleMillis: Int = DshnMotion.DotsCycle,
    staggerMillis: Int = DshnMotion.DotsStagger
): Float = typingDotHopNanos(
    frameTimeNanos = frameTimeMillis * MotionMath.NANOS_PER_MS_LONG,
    dotIndex = dotIndex,
    cycleMillis = cycleMillis,
    staggerMillis = staggerMillis
)

/**
 * Beat-synchronized 3-dot typing indicator (UI standard §5.4, §9.4).
 *
 * Drawn on one canvas from a single nanosecond frame clock so all three dots stay in lockstep with zero
 * per-frame recomposition across 60 Hz and 120 Hz displays. Under reduced motion, dots rest calmly on the
 * baseline at 60% alpha with no frame loop.
 */
@Composable
fun DshnTypingDots(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    dotSize: Dp = 6.dp,
    gap: Dp = 5.dp,
    hopHeight: Dp = 4.dp
) {
    val timing = currentMotionTiming()
    val frameNanos = remember { mutableLongStateOf(0L) }

    HighFrameRateEffect(active = true)
    LaunchedEffect(timing) {
        if (timing.reduce) return@LaunchedEffect
        loopFramesNanos { now -> frameNanos.longValue = now }
    }

    val totalWidth = dotSize * 3 + gap * 2
    val totalHeight = dotSize + hopHeight
    val cycle = timing.work(DshnMotion.DotsCycle)
    val stagger = timing.work(DshnMotion.DotsStagger)

    Box(
        modifier = modifier
            .size(width = totalWidth, height = totalHeight)
            .drawWithCache {
                val radius = dotSize.toPx() / 2f
                val stepX = (dotSize + gap).toPx()
                val hopPx = hopHeight.toPx()
                val baseY = size.height - radius

                onDrawBehind {
                    val now = frameNanos.longValue
                    for (i in 0 until 3) {
                        val cx = radius + i * stepX
                        if (timing.reduce) {
                            drawCircle(
                                color = color,
                                radius = radius,
                                center = Offset(cx, baseY),
                                alpha = 0.6f
                            )
                        } else {
                            val hop = typingDotHopNanos(now, i, cycle, stagger)
                            drawCircle(
                                color = color,
                                radius = radius,
                                center = Offset(cx, baseY - hop * hopPx),
                                alpha = 0.45f + 0.55f * hop
                            )
                        }
                    }
                }
            }
    )
}
