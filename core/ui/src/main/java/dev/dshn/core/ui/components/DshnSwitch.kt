package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming

/**
 * Tactile toggle switch (UI standard §5.3, §7, §9.4 P1).
 *
 * - Thumb slides with the Snappy spring (`UnitFloatVisibilityThreshold` for silky 120 Hz tails)
 *   and elongates slightly while pressed, matching the prototype.
 * - Fires [DshnHaptics.toggle] (`TOGGLE_ON` / `TOGGLE_OFF` on Android 14+, `CLOCK_TICK` on 11–13).
 * - Drawn entirely in [drawWithCache] so there is zero per-frame allocation or recomposition.
 * - Respects a 48 dp touch target and snaps cleanly under reduced motion.
 */
@Composable
fun DshnSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() }
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val pressed by interactionSource.collectIsPressedAsState()

    val thumbProgress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = timing.unitSpring(DshnMotion.Snappy),
        label = "dshnSwitchThumb"
    )
    val stretchProgress by animateFloatAsState(
        targetValue = if (pressed && enabled && !timing.reduce) 1f else 0f,
        animationSpec = timing.tween(DshnMotion.Micro, DshnMotion.Standard),
        label = "dshnSwitchStretch"
    )

    val trackTarget = when {
        !enabled && checked -> palette.brandText.copy(alpha = 0.38f)
        !enabled -> cs.surfaceVariant.copy(alpha = 0.55f)
        checked -> palette.brandText
        else -> cs.outlineVariant.copy(alpha = if (semantic.isDark) 0.55f else 0.72f)
    }
    val trackColor by animateColorAsState(
        targetValue = trackTarget,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "dshnSwitchTrack"
    )
    val thumbColor = when {
        !enabled -> cs.surface.copy(alpha = 0.72f)
        checked && semantic.isDark -> cs.onPrimary
        else -> Color.White
    }

    Box(
        modifier = modifier
            .size(width = 52.dp, height = DshnSpace.TouchTarget)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null,
                onValueChange = { next ->
                    DshnHaptics.toggle(view, next)
                    onCheckedChange(next)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .drawWithCache {
                    val trackRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    val paddingPx = 3.dp.toPx()
                    val baseThumbDia = size.height - paddingPx * 2f
                    val maxExtraWidth = 5.dp.toPx()
                    val thumbRadius = CornerRadius(baseThumbDia / 2f, baseThumbDia / 2f)
                    onDrawBehind {
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = trackRadius
                        )
                        val p = thumbProgress.coerceIn(0f, 1f)
                        val stretch = stretchProgress.coerceIn(0f, 1f)
                        val thumbWidth = baseThumbDia + maxExtraWidth * stretch
                        val travel = (size.width - paddingPx * 2f - thumbWidth).coerceAtLeast(0f)
                        val left = paddingPx + travel * p
                        drawRoundRect(
                            color = thumbColor,
                            topLeft = Offset(left, paddingPx),
                            size = Size(thumbWidth, baseThumbDia),
                            cornerRadius = thumbRadius
                        )
                    }
                }
        )
    }
}
