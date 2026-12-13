package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Tabular-figure rolling counter (UI standard §1.5, §3, §9.4).
 *
 * Each numeric digit ('0'..'9') rolls vertically with the Snappy spring inside a fixed-height clipped slot;
 * non-digit characters (`.`, `%`, `k`, `M`, `/`) stay aligned on the same monospace `tnum` grid so the
 * width never jitters. Under reduced motion, digits jump immediately to the new value.
 */
@Composable
fun DshnRollingNumber(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = DshnType.NumberMedium,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val timing = currentMotionTiming()
    val monoStyle = style.copy(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum"
    )

    if (timing.reduce) {
        Text(
            text = text,
            modifier = modifier,
            style = monoStyle,
            color = color,
            maxLines = 1,
            softWrap = false
        )
        return
    }

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            this.text = AnnotatedString(text)
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Key by position from the right so growing from "9%" to "10%" keeps the ones column rolling smoothly.
        val len = text.length
        for (i in 0 until len) {
            key(len - i) {
                val ch = text[i]
                val digit = ch.digitToIntOrNull()
                if (digit != null) {
                    RollingDigitSlot(
                        digit = digit,
                        style = monoStyle,
                        color = color
                    )
                } else {
                    Text(
                        text = ch.toString(),
                        style = monoStyle,
                        color = color,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun RollingDigitSlot(
    digit: Int,
    style: TextStyle,
    color: Color
) {
    val timing = currentMotionTiming()
    val animatedDigit by animateFloatAsState(
        targetValue = digit.toFloat(),
        animationSpec = timing.spring(DshnMotion.Snappy, visibilityThreshold = 0.001f),
        label = "rollingDigit"
    )
    val low = floor(animatedDigit).toInt().coerceIn(0, 9)
    val high = ceil(animatedDigit).toInt().coerceIn(0, 9)
    val frac = (animatedDigit - low).coerceIn(0f, 1f)

    // Custom 2-child Layout takes the exact height of one glyph and translates only the two neighboring
    // digits in graphicsLayer, so a 10-digit strip is never composed or laid out.
    Layout(
        modifier = Modifier.clipToBounds(),
        content = {
            Text(
                text = low.toString(),
                style = style,
                color = color,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.graphicsLayer {
                    translationY = -frac * size.height
                    alpha = 1f - frac * 0.35f
                }
            )
            if (high != low) {
                Text(
                    text = high.toString(),
                    style = style,
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.graphicsLayer {
                        translationY = (1f - frac) * size.height
                        alpha = 0.65f + frac * 0.35f
                    }
                )
            }
        }
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints) }
        val width = placeables.maxOfOrNull { it.width } ?: 0
        val height = placeables.firstOrNull()?.height ?: 0
        layout(width, height) {
            placeables.forEach { it.placeRelative(0, 0) }
        }
    }
}

/**
 * Animated context-window usage ring (UI standard §2, §5.3, §9.4).
 *
 * Fill sweeps smoothly with the Gentle spring; color follows [DshnLight.contextRingColor]
 * (< 80% brand blue, 80–94% amber, ≥ 95% red) and transitions over Medium duration.
 */
@Composable
fun DshnContextRing(
    fraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    strokeWidth: Dp = 2.5.dp,
    trackColor: Color = MaterialTheme.colorScheme.outlineVariant,
    brandColor: Color = MaterialTheme.colorScheme.primary
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val clamped = fraction.coerceIn(0f, 1f)

    val animatedFraction by animateFloatAsState(
        targetValue = clamped,
        animationSpec = timing.unitSpring(DshnMotion.Gentle),
        label = "contextRingFraction"
    )
    val animatedColor by animateColorAsState(
        targetValue = DshnLight.contextRingColor(clamped, palette, brandColor),
        animationSpec = timing.tween(DshnMotion.Medium),
        label = "contextRingColor"
    )

    Box(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val strokePx = strokeWidth.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(
                    width = (this.size.width - strokePx).coerceAtLeast(0f),
                    height = (this.size.height - strokePx).coerceAtLeast(0f)
                )
                val topLeft = Offset(inset, inset)
                val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                onDrawBehind {
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                    val sweep = animatedFraction.coerceIn(0f, 1f) * 360f
                    if (sweep > 0.1f) {
                        drawArc(
                            color = animatedColor,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke
                        )
                    }
                }
            }
    )
}
