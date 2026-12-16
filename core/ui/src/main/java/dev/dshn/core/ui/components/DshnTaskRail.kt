package dev.dshn.core.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnLightState
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.chunkTextForCompose
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.motion.shakeOnce
import dev.dshn.core.ui.motion.statusLight
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay
import java.util.Locale

/** State of a single step node on [DshnTaskRail]. */
enum class TaskRailNodeState {
    Active,
    Past,
    Failed
}

/** Colour scheme of the sliding comet on [DshnTaskRail]. */
enum class TaskRailCometTone {
    Live,
    Thinking,
    Waiting
}

/** One step rendered inside [DshnTaskRail]. */
data class TaskRailStep(
    val id: String,
    val nodeState: TaskRailNodeState,
    val content: @Composable () -> Unit
)

/**
 * 22dp left-hand task rail with step nodes and a light comet that glides between steps using the
 * Gentle spring (UI standard §6, §11.2).
 *
 * Only shown on assistant turns that invoke tools; plain Q&A turns skip this rail completely.
 * When [turnActive] becomes false, the comet fades out and the vertical rail dims to 55% alpha.
 */
@Composable
fun DshnTaskRail(
    steps: List<TaskRailStep>,
    activeStepId: String?,
    cometTone: TaskRailCometTone,
    turnActive: Boolean,
    modifier: Modifier = Modifier
) {
    if (steps.isEmpty()) return

    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme

    val stepTopsPx = remember { mutableStateMapOf<String, Float>() }
    val cometY = remember { Animatable(-1f) }
    val hasPlacedComet = remember { mutableStateOf(false) }

    val targetTopPx = activeStepId?.let { stepTopsPx[it] }
    LaunchedEffect(targetTopPx, timing) {
        if (targetTopPx == null) return@LaunchedEffect
        if (!hasPlacedComet.value || timing.reduce) {
            cometY.snapTo(targetTopPx)
            hasPlacedComet.value = true
        } else {
            cometY.animateTo(targetTopPx, timing.spring(DshnMotion.Gentle))
        }
    }

    val cometAlpha by animateFloatAsState(
        targetValue = if (turnActive && activeStepId != null && hasPlacedComet.value) 1f else 0f,
        animationSpec = timing.tween(DshnMotion.Medium),
        label = "railCometAlpha"
    )
    val railAlpha by animateFloatAsState(
        targetValue = if (turnActive) 1f else 0.55f,
        animationSpec = timing.tween(DshnMotion.Long),
        label = "railLineAlpha"
    )

    val (cometTop, cometBottom) = when (cometTone) {
        TaskRailCometTone.Live -> palette.live to palette.liveTail
        TaskRailCometTone.Thinking -> palette.think to palette.thinkTail
        TaskRailCometTone.Waiting -> palette.wait to palette.wait
    }
    val lineColor = semantic.cardBorder
    val nodeBorderColor = cs.outline
    val bgColor = cs.background
    val failedColor = palette.failed

    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawWithCache {
                val railX = 7.dp.toPx()
                val lineStroke = 1.5.dp.toPx()
                val nodeRadius = 4.5.dp.toPx()
                val nodeStroke = Stroke(width = 1.5.dp.toPx())
                val nodeOffsetY = 16.dp.toPx()
                val cometW = 6.dp.toPx()
                val cometH = 28.dp.toPx()
                val cometRadius = CornerRadius(cometW / 2f, cometW / 2f)

                onDrawBehind {
                    val orderedTops = steps.mapNotNull { stepTopsPx[it.id] }
                    if (orderedTops.isNotEmpty()) {
                        val firstY = orderedTops.first() + nodeOffsetY
                        val lastY = (orderedTops.last() + nodeOffsetY).coerceAtLeast(size.height - 10.dp.toPx())
                        if (lastY > firstY) {
                            drawLine(
                                color = lineColor,
                                start = Offset(railX, firstY),
                                end = Offset(railX, lastY),
                                strokeWidth = lineStroke,
                                cap = StrokeCap.Round,
                                alpha = railAlpha
                            )
                        }
                    }

                    // Step nodes along the rail
                    for (step in steps) {
                        val top = stepTopsPx[step.id] ?: continue
                        val cy = top + nodeOffsetY
                        val center = Offset(railX, cy)
                        when (step.nodeState) {
                            TaskRailNodeState.Failed -> {
                                drawCircle(color = failedColor, radius = nodeRadius, center = center)
                            }
                            TaskRailNodeState.Past -> {
                                drawCircle(
                                    color = nodeBorderColor,
                                    radius = nodeRadius,
                                    center = center,
                                    alpha = railAlpha
                                )
                            }
                            TaskRailNodeState.Active -> {
                                drawCircle(color = bgColor, radius = nodeRadius, center = center)
                                drawCircle(
                                    color = nodeBorderColor,
                                    radius = nodeRadius,
                                    center = center,
                                    style = nodeStroke
                                )
                            }
                        }
                    }

                    // Moving light comet pointing at the current active step
                    val ca = cometAlpha
                    val cyRaw = cometY.value
                    if (ca > 0.001f && cyRaw >= 0f) {
                        val cometTopY = cyRaw + nodeOffsetY - cometH / 2f
                        val brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, cometTop, cometBottom),
                            startY = cometTopY,
                            endY = cometTopY + cometH
                        )
                        if (!timing.reduce) {
                            drawRoundRect(
                                color = cometBottom,
                                topLeft = Offset(railX - cometW, cometTopY + 4.dp.toPx()),
                                size = Size(cometW * 2f, cometH - 4.dp.toPx()),
                                cornerRadius = CornerRadius(cometW, cometW),
                                alpha = palette.glowAlpha * 0.55f * ca
                            )
                        }
                        drawRoundRect(
                            brush = brush,
                            topLeft = Offset(railX - cometW / 2f, cometTopY),
                            size = Size(cometW, cometH),
                            cornerRadius = cometRadius,
                            alpha = ca
                        )
                    }
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (step in steps) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            val y = coords.positionInParent().y
                            if (stepTopsPx[step.id] != y) {
                                stepTopsPx[step.id] = y
                            }
                        }
                ) {
                    step.content()
                }
            }
        }
    }
}

/** Visual lifecycle state of a [DshnToolCallCard]. */
enum class DshnToolStatus {
    Running,
    WaitingApproval,
    Done,
    Failed,
    Unknown
}

/**
 * Tool execution card with status light, beat-synced spinner, live elapsed timer, single-shake failure,
 * and Gentle-spring expandable I/O details (UI standard §6, §9.4).
 *
 * - Pass [isLit] = true only for the single active or awaiting-approval tool on screen ("one light per screen").
 * - Transient Done green-flash (900 ms) and Failed single-shake fire only when a tool transitions live from
 *   Running/WaitingApproval to Done/Failed, never when reopening history or scrolling back into view.
 */
@Composable
fun DshnToolCallCard(
    id: String,
    title: String,
    status: DshnToolStatus,
    isLit: Boolean,
    modifier: Modifier = Modifier,
    commandPreview: String = "",
    inputSummary: String = "",
    outputSummary: String = "",
    startedAtMs: Long = 0L,
    finishedAtMs: Long = 0L,
    icon: ImageVector = Icons.Rounded.Terminal,
    onCopy: ((String) -> Unit)? = null
) {
    val semantic = LocalDshnColors.current
    val palette = DshnLight.colors
    val cs = MaterialTheme.colorScheme
    val timing = currentMotionTiming()
    val interactionSource = remember { MutableInteractionSource() }

    var expanded by remember(id) { mutableStateOf(false) }

    // Remember whether this card was ever observed active during this composition so history items
    // never flash green or shake on initial render.
    var seenActive by remember(id) { mutableStateOf(status == DshnToolStatus.Running || status == DshnToolStatus.WaitingApproval) }
    var failShakeNonce by remember(id) { mutableIntStateOf(0) }
    var prevStatus by remember(id) { mutableStateOf(status) }

    LaunchedEffect(status) {
        if (status == DshnToolStatus.Running || status == DshnToolStatus.WaitingApproval) {
            seenActive = true
        }
        if (status == DshnToolStatus.Failed && prevStatus != DshnToolStatus.Failed && seenActive) {
            failShakeNonce++
        }
        prevStatus = status
    }

    // Live elapsed timer for running tools.
    var localStartMs by remember(id) {
        mutableLongStateOf(if (startedAtMs > 0L) startedAtMs else if (status == DshnToolStatus.Running) System.currentTimeMillis() else 0L)
    }
    var elapsedMs by remember(id) {
        mutableLongStateOf(
            when {
                startedAtMs > 0L && finishedAtMs >= startedAtMs -> finishedAtMs - startedAtMs
                startedAtMs > 0L && status == DshnToolStatus.Running -> (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                else -> 0L
            }
        )
    }
    LaunchedEffect(status, startedAtMs, finishedAtMs, timing.timeScale) {
        if (startedAtMs > 0L) localStartMs = startedAtMs
        if (status == DshnToolStatus.Running) {
            if (localStartMs == 0L) localStartMs = System.currentTimeMillis()
            while (true) {
                elapsedMs = ((System.currentTimeMillis() - localStartMs) / timing.timeScale).toLong().coerceAtLeast(0L)
                delay(100L)
            }
        } else if (startedAtMs > 0L && finishedAtMs >= startedAtMs) {
            elapsedMs = finishedAtMs - startedAtMs
        } else if (localStartMs > 0L && elapsedMs == 0L && status != DshnToolStatus.WaitingApproval) {
            elapsedMs = (System.currentTimeMillis() - localStartMs).coerceAtLeast(0L)
        }
    }

    val lightState = when (status) {
        DshnToolStatus.WaitingApproval -> if (isLit) DshnLightState.Waiting else DshnLightState.Quiet
        DshnToolStatus.Running -> if (isLit) DshnLightState.Live else DshnLightState.Quiet
        DshnToolStatus.Done -> if (seenActive) DshnLightState.Done else DshnLightState.Quiet
        DshnToolStatus.Failed -> DshnLightState.Failed
        DshnToolStatus.Unknown -> DshnLightState.Quiet
    }

    val stateDesc = when (status) {
        DshnToolStatus.Running -> tr("运行中", "Running")
        DshnToolStatus.WaitingApproval -> tr("等你确认", "Waiting for approval")
        DshnToolStatus.Done -> tr("已完成", "Completed")
        DshnToolStatus.Failed -> tr("失败", "Failed")
        DshnToolStatus.Unknown -> tr("结果未知", "Outcome unknown")
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = timing.spring(DshnMotion.Snappy),
        label = "toolChevron"
    )
    val dropOwnBorder = lightState == DshnLightState.Live ||
        lightState == DshnLightState.Waiting ||
        lightState == DshnLightState.Failed

    val elapsedText = if (elapsedMs > 0L || status == DshnToolStatus.Running) {
        String.format(Locale.US, "%.1fs", elapsedMs / 1000.0)
    } else {
        null
    }

    Surface(
        shape = DshnShape.M,
        color = cs.surface,
        border = if (dropOwnBorder) null else BorderStroke(1.dp, semantic.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .shakeOnce(trigger = if (failShakeNonce > 0) failShakeNonce else null)
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScaleLarge)
            .statusLight(state = lightState, shape = DshnShape.M, stateLabel = "$title：$stateDesc")
            .animateContentSize(animationSpec = timing.spring(DshnMotion.Gentle))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { expanded = !expanded }
                    )
                    .padding(horizontal = DshnSpace.X3, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = cs.onSurfaceVariant
                    )
                    Spacer(Modifier.width(DshnSpace.X2))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))

                    // High-contrast status tag (WCAG >= 4.5:1 on light & dark, UI standard §2)
                    when (status) {
                        DshnToolStatus.WaitingApproval -> {
                            ToolStatusTag(
                                text = tr("等你确认", "Needs approval"),
                                bg = semantic.warningContainer,
                                fg = semantic.onWarningContainer
                            )
                        }
                        DshnToolStatus.Failed -> {
                            ToolStatusTag(
                                text = tr("失败", "Failed"),
                                bg = cs.errorContainer,
                                fg = cs.onErrorContainer
                            )
                        }
                        DshnToolStatus.Unknown -> {
                            ToolStatusTag(
                                text = tr("结果未知", "Unknown"),
                                bg = semantic.warningContainer,
                                fg = semantic.onWarningContainer
                            )
                        }
                        DshnToolStatus.Running -> {
                            Text(
                                text = tr("运行中", "Running"),
                                style = DshnType.LabelSmall,
                                color = palette.brandText,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                        }
                        DshnToolStatus.Done -> {
                            Text(
                                text = tr("完成", "Done"),
                                style = DshnType.LabelSmall,
                                color = semantic.onSuccessContainer,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline()
                            )
                        }
                    }

                    if (elapsedText != null && status != DshnToolStatus.WaitingApproval) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = elapsedText,
                            style = DshnType.NumberSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    Spacer(Modifier.width(6.dp))
                    ToolStatusGlyph(status = status)
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) tr("收起详情", "Collapse details") else tr("展开详情", "Expand details"),
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                        tint = cs.outline
                    )
                }

                val preview = commandPreview.ifBlank { inputSummary.lineSequence().firstOrNull().orEmpty() }
                if (!expanded && preview.isNotBlank()) {
                    Text(
                        text = preview,
                        style = DshnType.CodeSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = DshnSpace.X3, end = DshnSpace.X3, bottom = DshnSpace.X3),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (inputSummary.isNotEmpty()) {
                        ToolDetailBox(label = tr("输入", "Input"), text = inputSummary, onCopy = onCopy)
                    }
                    if (outputSummary.isNotEmpty()) {
                        ToolDetailBox(label = tr("输出", "Output"), text = outputSummary, onCopy = onCopy)
                    }
                    if (inputSummary.isEmpty() && outputSummary.isEmpty()) {
                        Text(
                            text = tr("暂无详细信息", "No details yet"),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolStatusTag(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = DshnShape.Full) {
        Text(
            text = text,
            style = DshnType.LabelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ToolStatusGlyph(status: DshnToolStatus) {
    val palette = DshnLight.colors
    val cs = MaterialTheme.colorScheme
    val timing = currentMotionTiming()
    val angle = remember { mutableFloatStateOf(0f) }

    HighFrameRateEffect(active = status == DshnToolStatus.Running)
    LaunchedEffect(status, timing) {
        if (status != DshnToolStatus.Running || timing.reduce) return@LaunchedEffect
        val cycle = timing.work(DshnMotion.SpinnerCycle)
        var last = -1L
        loopFramesNanos { now ->
            if (last >= 0L) {
                angle.floatValue = MotionMath.advanceNanos(angle.floatValue / 360f, now - last, cycle) * 360f
            }
            last = now
        }
    }

    Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        when (status) {
            DshnToolStatus.Running -> {
                val track = cs.outlineVariant
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .drawWithCache {
                            val strokePx = 1.8.dp.toPx()
                            val inset = strokePx / 2f
                            val arcSize = Size(size.width - strokePx, size.height - strokePx)
                            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                            onDrawBehind {
                                drawArc(
                                    color = track,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = stroke
                                )
                                drawArc(
                                    color = palette.live,
                                    startAngle = if (timing.reduce) -90f else angle.floatValue - 90f,
                                    sweepAngle = 110f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = stroke
                                )
                            }
                        }
                )
            }
            DshnToolStatus.WaitingApproval -> {
                Icon(
                    imageVector = Icons.Rounded.HourglassTop,
                    contentDescription = null,
                    tint = palette.wait,
                    modifier = Modifier.size(16.dp)
                )
            }
            DshnToolStatus.Done -> {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = palette.done,
                    modifier = Modifier.size(18.dp)
                )
            }
            DshnToolStatus.Failed -> {
                Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = palette.failed,
                    modifier = Modifier.size(18.dp)
                )
            }
            DshnToolStatus.Unknown -> {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                    contentDescription = null,
                    tint = palette.wait,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ToolDetailBox(label: String, text: String, onCopy: ((String) -> Unit)? = null) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val chunks = remember(text) { chunkTextForCompose(text, maxChunkChars = 2_400) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = DshnType.LabelSmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (onCopy != null) {
            DshnCopyButton(
                onCopy = { onCopy(text) },
                contentDescription = tr("复制$label", "Copy $label"),
                iconSize = 14.dp,
                tint = cs.onSurfaceVariant
            )
        }
    }
    Surface(
        shape = DshnShape.S,
        color = semantic.codeBg,
        border = BorderStroke(1.dp, semantic.cardBorder.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (chunks.size <= 1) {
            SelectionContainer {
                Text(
                    text = text,
                    modifier = Modifier
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    style = DshnType.CodeSmall,
                    color = cs.onSurface
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(chunks, key = { idx, _ -> idx }) { _, chunk ->
                    SelectionContainer {
                        Text(
                            text = chunk,
                            style = DshnType.CodeSmall,
                            color = cs.onSurface
                        )
                    }
                }
            }
        }
    }
}
