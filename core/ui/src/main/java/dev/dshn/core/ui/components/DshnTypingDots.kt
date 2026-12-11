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
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFrames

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
): Float {
    if (cycleMillis <= 0) return 0f
    val shifted = frameTimeMillis - dotIndex.toLong() * staggerMillis.toLong()
    val phase = Math.floorMod(shifted, cycleMillis.toLong()).toFloat() / cycleMillis
    if (phase >= 0.6f) return 0f
    val triangle = if (phase < 0.3f) phase / 0.3f else (0.6f - phase) / 0.3f
    return DshnMotion.Breath.transform(triangle.coerceIn(0f, 1f))
}

/**
 * Beat-synchronized 3-dot typing indicator (UI standard §5.4, §9.4).
 *
 * Drawn on one canvas from a single frame clock so all three dots stay in lockstep with zero per-frame
 * recomposition. Under reduced motion, dots rest calmly on the baseline at 60% alpha with no frame loop.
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
    val frameMs = remember { mutableLongStateOf(0L) }

    LaunchedEffect(timing) {
        if (timing.reduce) return@LaunchedEffect
        loopFrames { now -> frameMs.longValue = now }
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
                    val now = frameMs.longValue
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
                            val hop = typingDotHop(now, i, cycle, stagger)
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
