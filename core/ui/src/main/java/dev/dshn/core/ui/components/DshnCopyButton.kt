package dev.dshn.core.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay

/**
 * Copy action icon that morphs into a green checkmark with the Bouncy spring and returns to the copy icon
 * after 1.5 seconds (UI standard §9.4). Keeps the minimum 48dp touch target.
 */
@Composable
fun DshnCopyButton(
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = tr("复制", "Copy"),
    copiedDescription: String = tr("已复制", "Copied"),
    iconSize: Dp = 17.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val interactionSource = remember { MutableInteractionSource() }
    var copiedNonce by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copiedNonce) {
        if (copiedNonce == 0) return@LaunchedEffect
        copied = true
        delay(timing.work(1500).toLong())
        copied = false
    }

    val copyAlpha by animateFloatAsState(
        targetValue = if (copied) 0f else 1f,
        animationSpec = if (timing.reduce) {
            androidx.compose.animation.core.tween(timing.reducedFade())
        } else {
            timing.tween(DshnMotion.Short)
        },
        label = "copyIconAlpha"
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (copied) 1f else 0f,
        animationSpec = if (timing.reduce) {
            androidx.compose.animation.core.tween(timing.reducedFade())
        } else {
            timing.tween(DshnMotion.Short)
        },
        label = "checkIconAlpha"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (copied || timing.reduce) 1f else 0.45f,
        animationSpec = timing.unitSpring(DshnMotion.Bouncy),
        label = "checkIconScale"
    )

    IconButton(
        onClick = {
            onCopy()
            copiedNonce++
        },
        interactionSource = interactionSource,
        modifier = modifier
            .size(DshnSpace.TouchTarget)
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScale)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = if (copied) null else contentDescription,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer { alpha = copyAlpha },
                tint = tint
            )
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = if (copied) copiedDescription else null,
                modifier = Modifier
                    .size(iconSize + 1.dp)
                    .graphicsLayer {
                        alpha = checkAlpha
                        scaleX = checkScale
                        scaleY = checkScale
                    },
                tint = palette.done
            )
        }
    }
}
