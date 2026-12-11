package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay

/** Single action entry in [DshnAttachMenuAnchor]. */
data class DshnAttachAction(
    val icon: ImageVector,
    val label: String,
    val testTag: String,
    val onClick: () -> Unit
)

/**
 * Anchored "+" attachment trigger and staggered floating menu (UI standard §1.3, §5.5, §9.4 P1).
 *
 * - Tapping "+" rotates the icon 45° into "×" using [DshnMotion.Bouncy].
 * - The popup grows upward from the "+" button (`TransformOrigin(0.15f, 1f)`), with each item
 *   staggering in 30 ms apart.
 * - Under reduced motion, "+" swaps cleanly without rotation and the popup fades in over 120 ms.
 */
@Composable
fun DshnAttachMenuAnchor(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onPickAlbum: () -> Unit,
    onPickCamera: () -> Unit,
    onPickFile: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    hasAttachments: Boolean = false,
    buttonTestTag: String = "chat_attach_button"
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    val plusRotation by animateFloatAsState(
        targetValue = if (expanded && !timing.reduce) 45f else 0f,
        animationSpec = timing.spring(DshnMotion.Bouncy, visibilityThreshold = 0.25f),
        label = "attachPlusRot"
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            !enabled -> cs.outline
            expanded -> palette.brandText
            hasAttachments -> cs.primary
            else -> cs.onSurfaceVariant
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "attachPlusTint"
    )

    val actions = listOf(
        DshnAttachAction(
            icon = Icons.Rounded.PhotoLibrary,
            label = tr("相册", "Album"),
            testTag = "attach_sheet_album",
            onClick = {
                onExpandedChange(false)
                onPickAlbum()
            }
        ),
        DshnAttachAction(
            icon = Icons.Rounded.PhotoCamera,
            label = tr("相机", "Camera"),
            testTag = "attach_sheet_camera",
            onClick = {
                onExpandedChange(false)
                onPickCamera()
            }
        ),
        DshnAttachAction(
            icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
            label = tr("文件", "File"),
            testTag = "attach_sheet_file",
            onClick = {
                onExpandedChange(false)
                onPickFile()
            }
        )
    )

    Box(modifier = modifier) {
        IconButton(
            onClick = {
                DshnHaptics.perform(view, DshnHaptic.KeyTap)
                onExpandedChange(!expanded)
            },
            enabled = enabled,
            interactionSource = interactionSource,
            modifier = Modifier
                .size(40.dp)
                .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScale)
                .testTag(buttonTestTag)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = if (expanded) tr("关闭附件菜单", "Close attach menu") else tr("添加附件", "Add attachment"),
                tint = iconTint,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { rotationZ = plusRotation }
            )
        }

        if (expanded) {
            val density = LocalDensity.current
            val gapPx = with(density) { 10.dp.roundToPx() }
            val marginPx = with(density) { DshnSpace.X3.roundToPx() }
            val positionProvider = remember(gapPx, marginPx) {
                AboveAnchorPositionProvider(verticalGapPx = gapPx, screenMarginPx = marginPx)
            }
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = { onExpandedChange(false) },
                properties = PopupProperties(focusable = true)
            ) {
                AttachFloatingCard(actions = actions)
            }
        }
    }
}

@Composable
private fun AttachFloatingCard(actions: List<DshnAttachAction>) {
    val timing = currentMotionTiming()
    val semantic = LocalDshnColors.current
    val scale = remember { Animatable(if (timing.reduce) 1f else 0.86f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (timing.reduce) {
            scale.snapTo(1f)
            alpha.animateTo(1f, tween(timing.reducedFade(), easing = LinearEasing))
        } else {
            scale.animateTo(1f, timing.unitSpring(DshnMotion.Bouncy))
        }
    }
    LaunchedEffect(Unit) {
        if (!timing.reduce) {
            alpha.animateTo(1f, timing.tween(DshnMotion.Short, DshnMotion.Enter))
        }
    }

    Surface(
        shape = DshnShape.L,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, semantic.cardBorder),
        shadowElevation = if (semantic.isDark) 4.dp else 10.dp,
        modifier = Modifier
            .widthIn(min = 188.dp, max = 264.dp)
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.12f, 1f)
                val s = scale.value
                scaleX = s
                scaleY = s
                this.alpha = alpha.value
            }
    ) {
        Column(
            modifier = Modifier.padding(DshnSpace.X2),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            actions.forEachIndexed { idx, action ->
                // Bottom item is closest to "+" so stagger radiates upward from the trigger.
                val staggerIdx = (actions.lastIndex - idx).coerceAtLeast(0)
                AttachMenuRow(action = action, staggerIndex = staggerIdx)
            }
            Text(
                text = tr("图片用于识图；文件复制到 uploads", "Images for vision; files copy to uploads"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = DshnSpace.X2, vertical = DshnSpace.X1)
            )
        }
    }
}

@Composable
private fun AttachMenuRow(
    action: DshnAttachAction,
    staggerIndex: Int
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val interactionSource = remember { MutableInteractionSource() }
    val itemProgress = remember { Animatable(if (timing.reduce) 1f else 0f) }

    LaunchedEffect(Unit) {
        if (timing.reduce) {
            itemProgress.snapTo(1f)
        } else {
            delay(timing.staggerDelay(staggerIndex).toLong())
            itemProgress.animateTo(1f, timing.tween(DshnMotion.Short, DshnMotion.Enter))
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = DshnSpace.TouchTarget)
            .graphicsLayer {
                val p = itemProgress.value
                alpha = p
                translationY = if (timing.reduce) 0f else (1f - p) * 10.dp.toPx()
            }
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScaleLarge)
            .clip(DshnShape.S)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = action.onClick
            )
            .padding(horizontal = DshnSpace.X3, vertical = DshnSpace.X2)
            .testTag(action.testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = DshnShape.S,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = action.icon,
                    contentDescription = null,
                    tint = palette.brandText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.width(DshnSpace.X3))
        Text(
            text = action.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private class AboveAnchorPositionProvider(
    private val verticalGapPx: Int,
    private val screenMarginPx: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val rawX = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left
        } else {
            anchorBounds.right - popupContentSize.width
        }
        val maxX = (windowSize.width - popupContentSize.width - screenMarginPx).coerceAtLeast(screenMarginPx)
        val x = rawX.coerceIn(screenMarginPx, maxX)
        val aboveY = anchorBounds.top - popupContentSize.height - verticalGapPx
        val y = if (aboveY >= screenMarginPx) {
            aboveY
        } else {
            (anchorBounds.bottom + verticalGapPx).coerceAtMost(
                (windowSize.height - popupContentSize.height - screenMarginPx).coerceAtLeast(screenMarginPx)
            )
        }
        return IntOffset(x, y)
    }
}
