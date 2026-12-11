package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFrames
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.motion.shimmer
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Reasoning / thinking disclosure block (UI standard §2, §3, §5.4, §6, §9.4).
 *
 * - While [live] is true: soft violet tint, violet shimmer sweep (1.33 beats, calming to 4 beats after 20 s),
 *   twinkling spark icon, and a live tabular-figure timer separated from Chinese text so CJK glyphs never
 *   render in monospace.
 * - When thinking finishes: collapses smoothly with the Gentle spring to a compact summary line
 *   ("已思考 2.4 秒" when elapsed time is known, or "已深度思考 · N 字" for restored history).
 */
@Composable
fun DshnThinkingBlock(
    id: String,
    thinking: String,
    live: Boolean,
    modifier: Modifier = Modifier,
    startedAtMs: Long = 0L,
    finishedAtMs: Long = 0L
) {
    val semantic = LocalDshnColors.current
    val palette = DshnLight.colors
    val timing = currentMotionTiming()
    val interactionSource = remember { MutableInteractionSource() }

    var userToggled by remember(id) { mutableStateOf<Boolean?>(null) }
    val expanded = userToggled ?: live

    // Track elapsed thinking time locally if the caller did not supply timestamps (e.g. catalog preview).
    var localStartMs by remember(id) {
        mutableLongStateOf(if (startedAtMs > 0L) startedAtMs else if (live) System.currentTimeMillis() else 0L)
    }
    var elapsedMs by remember(id) {
        mutableLongStateOf(
            when {
                startedAtMs > 0L && finishedAtMs >= startedAtMs -> finishedAtMs - startedAtMs
                startedAtMs > 0L && live -> (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                else -> 0L
            }
        )
    }

    LaunchedEffect(live, startedAtMs, finishedAtMs, timing.timeScale) {
        if (startedAtMs > 0L) localStartMs = startedAtMs
        if (live) {
            if (startedAtMs == 0L) localStartMs = System.currentTimeMillis()
            while (true) {
                elapsedMs = ((System.currentTimeMillis() - localStartMs) / timing.timeScale).toLong().coerceAtLeast(0L)
                delay(100L)
            }
        } else if (startedAtMs > 0L && finishedAtMs >= startedAtMs) {
            elapsedMs = finishedAtMs - startedAtMs
        } else if (localStartMs > 0L && elapsedMs == 0L) {
            elapsedMs = (System.currentTimeMillis() - localStartMs).coerceAtLeast(0L)
        }
    }

    val twinkle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(live, timing) {
        if (!live || timing.reduce) {
            twinkle.floatValue = 0.5f
            return@LaunchedEffect
        }
        val cycle = timing.work(DshnMotion.Beat)
        loopFrames { now -> twinkle.floatValue = MotionMath.breathLevel(now, cycle) }
    }

    val liveBg = palette.think.copy(alpha = if (semantic.isDark) 0.14f else 0.09f)
    val surfaceBg by animateColorAsState(
        targetValue = if (live) liveBg else semantic.subtleBg,
        animationSpec = timing.tween(DshnMotion.Medium),
        label = "thinkBg"
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = timing.spring(DshnMotion.Snappy),
        label = "thinkChevron"
    )

    val secsText = if (elapsedMs > 0L || live) {
        String.format(Locale.US, "%.1f", elapsedMs / 1000.0)
    } else {
        null
    }
    val stateDesc = if (live) {
        tr("正在思考", "Thinking")
    } else if (secsText != null) {
        tr("已思考 $secsText 秒", "Thought for ${secsText}s")
    } else {
        tr("已深度思考 ${thinking.length} 字", "Thought ${thinking.length} chars")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = timing.spring(DshnMotion.Gentle))
    ) {
        Surface(
            shape = DshnShape.S,
            color = surfaceBg,
            modifier = Modifier
                .fillMaxWidth()
                .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScaleLarge)
                .semantics { stateDescription = stateDesc }
                .clip(DshnShape.S)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = { userToggled = !expanded }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DshnSpace.X3, vertical = DshnSpace.X2)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer {
                                if (live && !timing.reduce) {
                                    val t = twinkle.floatValue
                                    val s = 0.84f + 0.24f * t
                                    scaleX = s
                                    scaleY = s
                                    rotationZ = 45f * t
                                    alpha = 0.72f + 0.28f * t
                                }
                            },
                        tint = if (live) palette.thinkText else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))

                    // Keep Chinese text in system UI font and numbers in separated tabular monospace (UI standard §3).
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (live) {
                                    Modifier.shimmer(
                                        enabled = true,
                                        color = palette.think.copy(alpha = if (semantic.isDark) 0.48f else 0.35f)
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (live) {
                            Text(
                                text = tr("思考中", "Thinking"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.thinkText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.alignByBaseline()
                            )
                        } else if (secsText != null) {
                            Text(
                                text = tr("已思考 ", "Thought "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                            Text(
                                text = secsText,
                                style = DshnType.NumberMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                            Text(
                                text = tr(" 秒", "s"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                        } else {
                            Text(
                                text = tr("已深度思考 · ", "Thought · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                            Text(
                                text = thinking.length.toString(),
                                style = DshnType.NumberMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                            Text(
                                text = tr(" 字", " chars"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                        }
                    }

                    if (live && secsText != null) {
                        Spacer(Modifier.width(DshnSpace.X2))
                        Text(
                            text = "${secsText}s",
                            style = DshnType.NumberMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                            color = palette.thinkText.copy(alpha = 0.85f),
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(DshnSpace.X1))
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) tr("收起思考过程", "Collapse reasoning") else tr("展开思考过程", "Expand reasoning"),
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                        tint = if (live) palette.thinkText else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (expanded) {
                    Spacer(Modifier.height(DshnSpace.X2))
                    if (thinking.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(if (live) palette.think else semantic.thinkingBar)
                            )
                            Spacer(Modifier.width(10.dp))
                            SelectionContainer {
                                Text(
                                    text = thinking,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (live) {
                        // Skeleton shimmer bars while waiting for the first reasoning tokens.
                        ThinkingSkeletonLines(
                            baseColor = palette.think.copy(alpha = if (semantic.isDark) 0.16f else 0.12f),
                            shimmerColor = palette.think.copy(alpha = if (semantic.isDark) 0.42f else 0.30f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThinkingSkeletonLines(baseColor: Color, shimmerColor: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shimmer(enabled = true, color = shimmerColor),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(baseColor)
        )
        Box(
            Modifier
                .fillMaxWidth(0.84f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(baseColor)
        )
        Box(
            Modifier
                .fillMaxWidth(0.56f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(baseColor)
        )
    }
}
