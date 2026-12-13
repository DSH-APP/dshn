package dev.dshn.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback

/**
 * Selectable filter chip with Snappy checkmark slide-in and press feedback (UI standard §9.4 P1).
 *
 * Uses `heightIn(min = 36.dp)` (expanded by M3 interactive min touch target to 48 dp) so text never
 * clips at 200% font scale. Under reduced motion, the checkmark swaps cleanly without horizontal slide.
 */
@Composable
fun DshnFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    showCheckmark: Boolean = leadingIcon == null
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> semantic.subtleBg.copy(alpha = 0.55f)
            selected -> cs.primaryContainer
            else -> cs.surface
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "chipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> semantic.cardBorder.copy(alpha = 0.5f)
            selected -> palette.brandText.copy(alpha = if (semantic.isDark) 0.7f else 0.55f)
            else -> semantic.cardBorder
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "chipBorder"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> cs.outline
            selected -> if (semantic.isDark) cs.onPrimaryContainer else palette.brandText
            else -> cs.onSurfaceVariant
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "chipFg"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (selected || timing.reduce) 1f else 0.5f,
        animationSpec = timing.unitSpring(DshnMotion.Snappy),
        label = "chipCheckScale"
    )

    Surface(
        selected = selected,
        onClick = {
            DshnHaptics.perform(view, DshnHaptic.Tick)
            onClick()
        },
        enabled = enabled,
        shape = DshnShape.S,
        color = bgColor,
        border = BorderStroke(if (selected) 1.2.dp else 1.dp, borderColor),
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 36.dp)
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScale)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = DshnSpace.X3, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
            } else if (showCheckmark) {
                AnimatedVisibility(
                    visible = selected,
                    enter = if (timing.reduce) {
                        fadeIn(androidx.compose.animation.core.tween(timing.reducedFade()))
                    } else {
                        expandHorizontally(timing.spring(DshnMotion.Snappy), expandFrom = Alignment.Start) +
                            fadeIn(timing.tween(DshnMotion.Short))
                    },
                    exit = if (timing.reduce) {
                        fadeOut(androidx.compose.animation.core.tween(timing.reducedFade()))
                    } else {
                        shrinkHorizontally(timing.tween(DshnMotion.exitOf(DshnMotion.Short), DshnMotion.Exit), shrinkTowards = Alignment.Start) +
                            fadeOut(timing.tween(DshnMotion.exitOf(DshnMotion.Short), DshnMotion.Exit))
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier
                                .size(15.dp)
                                .graphicsLayer {
                                    scaleX = checkScale
                                    scaleY = checkScale
                                }
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
