package dev.dshn.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.dshn.app.runtime.UiChatMessage
import dev.dshn.app.runtime.UiImageAttachment
import dev.dshn.app.runtime.UiToolCall
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.LocalHtmlViewerLauncher
import dev.dshn.core.ui.LocalIsZh
import dev.dshn.core.ui.MarkdownText
import dev.dshn.core.ui.TypingDots
import dev.dshn.core.ui.extractHtmlPreviewPaths
import dev.dshn.core.ui.components.DshnAnchoredMenuReveal
import dev.dshn.core.ui.components.DshnCopyButton
import dev.dshn.core.ui.components.DshnStaggeredMenuItem
import dev.dshn.core.ui.components.DshnTaskRail
import dev.dshn.core.ui.components.DshnThinkingBlock
import dev.dshn.core.ui.components.DshnToolCallCard
import dev.dshn.core.ui.components.DshnToolStatus
import dev.dshn.core.ui.components.TaskRailCometTone
import dev.dshn.core.ui.components.TaskRailNodeState
import dev.dshn.core.ui.components.TaskRailStep
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.breathing
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.motion.rememberHaptics
import dev.dshn.core.ui.motion.riseIn
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlin.random.Random
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnRadius

private data class Suggestion(val icon: ImageVector, val title: String, val subtitle: String, val prompt: String)

/**
 * Start screen, restyled after mobile AI assistants like Gemini/ChatGPT (P5 of the DSHN redesign):
 * generous whitespace, a large left-aligned two-line greeting sitting in the upper-middle of the
 * screen, one muted cwd line, and the 4 suggestions as pill chips below -- no big logo tile, no 2x2
 * card grid. Scrollable so small phones and landscape still show everything without clipping.
 */
@Composable
internal fun EmptyChatState(cwd: String, enabled: Boolean, onPick: (String) -> Unit) {
    val suggestions = listOf(
        Suggestion(
            Icons.Rounded.Memory,
            tr("看看环境", "Check the system"),
            tr("系统、Node 与 DSH", "OS, Node and DSH"),
            tr(
                "检查当前运行环境：系统版本、Node 版本、DSH 版本和可用磁盘空间，用表格总结。",
                "Check the current environment: OS version, Node version, DSH version and free disk space. Summarize in a table."
            )
        ),
        Suggestion(
            Icons.Rounded.Terminal,
            tr("写个脚本", "Write a script"),
            tr("统计目录大小并排序", "Rank folders by size"),
            tr(
                "在当前目录写一个 Python 脚本，统计各子目录大小并按从大到小输出，然后运行它。",
                "Write a Python script in the current folder that ranks sub-folders by size, then run it."
            )
        ),
        Suggestion(
            Icons.Rounded.Folder,
            tr("理一理文件", "Explore files"),
            tr("列出目录并说明用途", "List and explain"),
            tr(
                "列出当前目录的文件结构，并简要说明每个文件和目录的用途。",
                "List the current folder structure and briefly explain what each item is for."
            )
        ),
        Suggestion(
            Icons.Rounded.School,
            tr("学点命令", "Learn commands"),
            tr("10 个常用 Linux 命令", "10 everyday Linux commands"),
            tr(
                "用简单易懂的方式介绍 10 个最常用的 Linux 命令，每个配一个例子。",
                "Explain the 10 most useful Linux commands simply, with one example each."
            )
        )
    )
    val isZh = LocalIsZh.current
    // Read the clock and roll the line once per visit, so the greeting doesn't flicker on recomposition.
    val hour = remember { currentHourOrNull() }
    val seed = remember { Random.nextInt(0, 1_000_000) }
    val greeting = remember(isZh) { pickGreeting(hour, seed, isZh) }
    val pathStyle = SpanStyle(fontFamily = FontFamily.Monospace)
    val cwdLine = remember(cwd, isZh) {
        buildAnnotatedString {
            withStyle(pathStyle) { append(cwd) }
            append(if (isZh) " · 手机本地 Ubuntu 容器" else " · Ubuntu container on this phone")
        }
    }
    // Centered column with a readable max width: phones use the full width, tablets keep the
    // greeting and suggestions together instead of hugging the left edge.
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                greeting.headline,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.riseIn(index = 0)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                greeting.line,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.riseIn(index = 1)
            )
            Spacer(Modifier.height(14.dp))
            val semantic = LocalDshnColors.current
            Surface(
                shape = DshnShape.Full,
                color = semantic.subtleBg,
                border = BorderStroke(1.dp, semantic.cardBorder),
                modifier = Modifier.riseIn(index = 2)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        cwdLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            // 2 x 2 grid of compact suggestion cards showing icon badge, title and concise subtitle.
            suggestions.chunked(2).forEachIndexed { rowIdx, rowItems ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .riseIn(index = 3 + rowIdx),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (s in rowItems) {
                        SuggestionCard(s = s, enabled = enabled, modifier = Modifier.weight(1f)) { onPick(s.prompt) }
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
            }
            // Bottom breathing room lifts the centered block slightly above the middle.
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun SuggestionCard(s: Suggestion, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val iconTint = if (enabled) cs.primary else cs.outline
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = DshnShape.M,
        color = cs.surface,
        border = BorderStroke(1.dp, semantic.cardBorder),
        modifier = modifier
            .heightIn(min = 76.dp)
            .pressFeedback(
                interactionSource = interactionSource,
                pressedScale = DshnMotion.PressScaleLarge,
                haptic = DshnHaptic.KeyTap
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = DshnShape.XS,
                    color = iconTint.copy(alpha = 0.12f),
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            s.icon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    s.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                s.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Tracks message ids already present in the session so `riseIn` animates only genuinely new messages,
 * never restored history batches or LazyColumn items scrolled back into view (UI standard §9.3, §9.4).
 */
internal class NewMessageTracker(initialIds: Collection<String>) {
    private val known = HashSet<String>(initialIds)
    private var lastCount: Int = initialIds.size

    fun onMessagesSnapshot(messages: List<UiChatMessage>) {
        // Async history load after switching chats populates an empty list with non-streaming messages.
        if (lastCount == 0 && messages.size >= 2 && messages.none { it.isStreaming }) {
            for (m in messages) known.add(m.id)
        }
        lastCount = messages.size
    }

    fun consumeShouldRise(messageId: String): Boolean = known.add(messageId)
}

internal fun resolveToolVisualStatus(tool: UiToolCall, waitingToolCallId: String?): DshnToolStatus = when {
    waitingToolCallId != null && tool.toolCallId == waitingToolCallId -> DshnToolStatus.WaitingApproval
    tool.outcomeUnknown -> DshnToolStatus.Unknown
    tool.isError || tool.status.equals("failed", true) || tool.status.equals("error", true) -> DshnToolStatus.Failed
    tool.status.equals("completed", true) -> DshnToolStatus.Done
    else -> DshnToolStatus.Running
}

/**
 * Picks at most one tool call on screen to carry the active status light ("one light per screen",
 * UI standard §1.1, §6): a tool waiting for user approval always wins; otherwise the latest running
 * tool of the active streaming assistant turn.
 */
internal fun resolveLitToolCallId(messages: List<UiChatMessage>, waitingToolCallId: String?): String? {
    if (!waitingToolCallId.isNullOrBlank()) {
        val found = messages.any { m -> m.tools.any { it.toolCallId == waitingToolCallId } }
        if (found) return waitingToolCallId
    }
    val activeAssistant = messages.lastOrNull { it.role == "assistant" && it.isStreaming } ?: return null
    return activeAssistant.tools.lastOrNull { tool ->
        resolveToolVisualStatus(tool, waitingToolCallId = null) == DshnToolStatus.Running
    }?.toolCallId
}

@Composable
internal fun MessageList(
    sessionId: String?,
    messages: List<UiChatMessage>,
    streaming: Boolean,
    canChat: Boolean,
    waitingToolCallId: String? = null,
    speakingMessageId: String?,
    speakingLoading: Boolean,
    scrollToBottomNonce: Int,
    onCopy: (String) -> Unit,
    onRegenerate: () -> Unit,
    onEdit: (String) -> Unit,
    onToggleReadAloud: (messageId: String, text: String) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val timing = currentMotionTiming()
    var follow by remember { mutableStateOf(true) }

    val tracker = remember(sessionId) { NewMessageTracker(messages.map { it.id }) }
    tracker.onMessagesSnapshot(messages)
    val litToolCallId = resolveLitToolCallId(messages, waitingToolCallId)

    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            last == null || (last.index >= info.totalItemsCount - 1 && last.offset + last.size <= info.viewportEndOffset + 48)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) follow = atBottom
        }
    }

    val lastIndex = messages.lastIndex
    LaunchedEffect(sessionId) {
        follow = true
    }
    LaunchedEffect(scrollToBottomNonce) {
        if (scrollToBottomNonce > 0 && lastIndex >= 0) {
            follow = true
            listState.animateScrollToItem(lastIndex, scrollOffset = 100_000)
        }
    }
    LaunchedEffect(messages.size) {
        if (lastIndex >= 0 && follow) {
            listState.animateScrollToItem(lastIndex, scrollOffset = 100_000)
        }
    }
    val last = messages.lastOrNull()
    val contentSignature = (last?.text?.length ?: 0) + (last?.thinking?.length ?: 0) * 3 + (last?.tools?.size ?: 0) * 7919
    val signatureState = rememberUpdatedState(contentSignature)
    val followState = rememberUpdatedState(follow)
    val lastIndexState = rememberUpdatedState(lastIndex)
    LaunchedEffect(listState) {
        snapshotFlow { signatureState.value }.conflate().collect {
            val idx = lastIndexState.value
            if (followState.value && idx >= 0 && !listState.isScrollInProgress) {
                listState.scrollToItem(idx, scrollOffset = 100_000)
            }
            delay(48)
        }
    }

    val lastAssistantId = messages.lastOrNull { it.role == "assistant" }?.id

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(messages, key = { it.id }, contentType = { it.role }) { msg ->
                val shouldRise = remember(sessionId, msg.id) { tracker.consumeShouldRise(msg.id) }
                val itemModifier = Modifier
                    .animateItem(
                        fadeInSpec = null,
                        placementSpec = timing.spring(DshnMotion.Gentle),
                        fadeOutSpec = null
                    )
                    .riseIn(enabled = shouldRise)
                when (msg.role) {
                    "user" -> UserMessage(
                        msg = msg,
                        modifier = itemModifier,
                        onCopy = { onCopy(msg.text) },
                        onEdit = { onEdit(msg.text) }
                    )
                    "assistant" -> AssistantMessage(
                        msg = msg,
                        isLast = msg.id == lastAssistantId,
                        canRegenerate = !streaming && canChat,
                        waitingToolCallId = waitingToolCallId,
                        litToolCallId = litToolCallId,
                        isSpeaking = speakingMessageId == msg.id,
                        isSpeakingLoading = speakingMessageId == msg.id && speakingLoading,
                        modifier = itemModifier,
                        onCopy = onCopy,
                        onRegenerate = onRegenerate,
                        onToggleReadAloud = { onToggleReadAloud(msg.id, msg.text) }
                    )
                    else -> SystemNotice(msg, modifier = itemModifier)
                }
            }
        }

        AnimatedVisibility(
            visible = !atBottom,
            enter = if (timing.reduce) {
                fadeIn(tween(timing.reducedFade(), easing = LinearEasing))
            } else {
                fadeIn(timing.tween(DshnMotion.Short, DshnMotion.Enter)) +
                    scaleIn(timing.unitSpring(DshnMotion.Bouncy), initialScale = 0.84f)
            },
            exit = if (timing.reduce) {
                fadeOut(tween(timing.reducedFade(), easing = LinearEasing))
            } else {
                fadeOut(timing.tween(DshnMotion.exitOf(DshnMotion.Short), DshnMotion.Exit)) +
                    scaleOut(timing.tween(DshnMotion.exitOf(DshnMotion.Short), DshnMotion.Exit), targetScale = 0.88f)
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
        ) {
            val fabInteraction = remember { MutableInteractionSource() }
            SmallFloatingActionButton(
                onClick = {
                    follow = true
                    scope.launch { listState.animateScrollToItem(lastIndex.coerceAtLeast(0), scrollOffset = 100_000) }
                },
                interactionSource = fabInteraction,
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.pressFeedback(interactionSource = fabInteraction, pressedScale = DshnMotion.PressScale)
            ) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = tr("回到底部", "Scroll to bottom"))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserMessage(
    msg: UiChatMessage,
    modifier: Modifier = Modifier,
    onCopy: () -> Unit,
    onEdit: () -> Unit
) {
    val semantic = LocalDshnColors.current
    val haptics = rememberHaptics()
    var menu by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.fillMaxWidth(0.86f), contentAlignment = Alignment.CenterEnd) {
            Surface(
                color = semantic.userBubble,
                shape = RoundedCornerShape(DshnRadius.L, DshnRadius.L, DshnRadius.XS, DshnRadius.L),
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = {
                        haptics(DshnHaptic.LongPress)
                        menu = true
                    }
                )
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (msg.images.isNotEmpty()) {
                        MessageImagesRow(msg.images)
                    }
                    if (msg.text.isNotBlank()) {
                        Text(
                            msg.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = semantic.onUserBubble
                        )
                    }
                }
            }
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                shape = DshnShape.M,
                containerColor = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, semantic.cardBorder)
            ) {
                DshnAnchoredMenuReveal(pivotX = 1f, pivotY = 0f) {
                    Column {
                        DshnStaggeredMenuItem(index = 0) {
                            DropdownMenuItem(
                                text = { Text(tr("复制", "Copy")) },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                onClick = { menu = false; onCopy() }
                            )
                        }
                        DshnStaggeredMenuItem(index = 1) {
                            DropdownMenuItem(
                                text = { Text(tr("编辑后重发", "Edit & resend")) },
                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                onClick = { menu = false; onEdit() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HtmlPreviewChipsRow(
    paths: List<String>,
    onOpen: (String) -> Unit
) {
    val isZh = LocalIsZh.current
    val semantic = LocalDshnColors.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (path in paths) {
            val fileName = path.substringAfterLast('/')
            Surface(
                onClick = { onOpen(path) },
                shape = DshnShape.S,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, semantic.cardBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isZh) "预览 $fileName" else "Preview $fileName",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantMessage(
    msg: UiChatMessage,
    isLast: Boolean,
    canRegenerate: Boolean,
    waitingToolCallId: String?,
    litToolCallId: String?,
    isSpeaking: Boolean,
    isSpeakingLoading: Boolean,
    modifier: Modifier = Modifier,
    onCopy: (String) -> Unit,
    onRegenerate: () -> Unit,
    onToggleReadAloud: () -> Unit
) {
    val nothingYet = msg.text.isEmpty() && msg.thinking.isEmpty() && msg.tools.isEmpty() && msg.images.isEmpty()
    val thinkingLive = msg.isStreaming && msg.text.isEmpty() && msg.tools.isEmpty()
    val htmlViewer = LocalHtmlViewerLauncher.current
    val htmlPreviewPaths = remember(msg.text, msg.isStreaming) {
        if (msg.isStreaming || msg.text.isEmpty()) emptyList() else extractHtmlPreviewPaths(msg.text)
    }

    if (msg.tools.isEmpty()) {
        // Pure Q&A turn: no task rail (UI standard §6, §11.2).
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (msg.thinking.isNotEmpty()) {
                DshnThinkingBlock(
                    id = msg.id,
                    thinking = msg.thinking,
                    live = thinkingLive,
                    startedAtMs = msg.thinkingStartedAtMs,
                    finishedAtMs = msg.thinkingFinishedAtMs
                )
            }
            if (msg.images.isNotEmpty()) {
                MessageImagesRow(msg.images)
            }
            if (msg.text.isNotEmpty()) {
                val rendered = rememberThrottledText(msg.text, msg.isStreaming)
                SelectionContainer {
                    MarkdownText(
                        text = rendered,
                        onCopyCode = { onCopy(it) }
                    )
                }
            }
            if (htmlPreviewPaths.isNotEmpty() && htmlViewer != null) {
                HtmlPreviewChipsRow(
                    paths = htmlPreviewPaths,
                    onOpen = { path ->
                        htmlViewer.openLocalHtml(
                            containerPath = path,
                            title = path.substringAfterLast('/'),
                            bundleName = "local",
                            panelId = "preview",
                            allowNetwork = false
                        )
                    }
                )
            }
            AssistantFooter(
                msg = msg,
                nothingYet = nothingYet,
                isLast = isLast,
                canRegenerate = canRegenerate,
                isSpeaking = isSpeaking,
                isSpeakingLoading = isSpeakingLoading,
                onCopy = onCopy,
                onRegenerate = onRegenerate,
                onToggleReadAloud = onToggleReadAloud
            )
        }
        return
    }

    // Tool-using turn: render steps along the 22dp task rail with the sliding comet (UI standard §6, §11.2).
    val waitingInMsg = msg.tools.firstOrNull { it.toolCallId == waitingToolCallId }
    val litInMsg = msg.tools.firstOrNull { it.toolCallId == litToolCallId }
    val hasAnswerStep = msg.images.isNotEmpty() || msg.text.isNotEmpty()

    val (activeStepId, cometTone) = when {
        waitingInMsg != null -> "tool-${waitingInMsg.toolCallId}" to TaskRailCometTone.Waiting
        litInMsg != null -> "tool-${litInMsg.toolCallId}" to TaskRailCometTone.Live
        thinkingLive -> "thinking" to TaskRailCometTone.Thinking
        msg.isStreaming && hasAnswerStep -> "answer" to TaskRailCometTone.Live
        else -> null to TaskRailCometTone.Live
    }

    val steps = buildList {
        if (msg.thinking.isNotEmpty()) {
            add(
                TaskRailStep(
                    id = "thinking",
                    nodeState = if (thinkingLive) TaskRailNodeState.Active else TaskRailNodeState.Past
                ) {
                    DshnThinkingBlock(
                        id = msg.id,
                        thinking = msg.thinking,
                        live = thinkingLive,
                        startedAtMs = msg.thinkingStartedAtMs,
                        finishedAtMs = msg.thinkingFinishedAtMs
                    )
                }
            )
        }
        for (tool in msg.tools) {
            val toolStatus = resolveToolVisualStatus(tool, waitingToolCallId)
            val nodeState = when (toolStatus) {
                DshnToolStatus.Failed -> TaskRailNodeState.Failed
                DshnToolStatus.Running, DshnToolStatus.WaitingApproval -> TaskRailNodeState.Active
                DshnToolStatus.Done, DshnToolStatus.Unknown -> TaskRailNodeState.Past
            }
            add(
                TaskRailStep(
                    id = "tool-${tool.toolCallId}",
                    nodeState = nodeState
                ) {
                    DshnToolCallCard(
                        id = tool.toolCallId,
                        title = tool.title.ifEmpty { tool.toolCallId },
                        status = toolStatus,
                        isLit = tool.toolCallId == litToolCallId,
                        inputSummary = tool.inputSummary,
                        outputSummary = tool.outputSummary,
                        startedAtMs = tool.startedAtMs,
                        finishedAtMs = tool.finishedAtMs,
                        icon = toolIconFor(tool),
                        onCopy = onCopy
                    )
                }
            )
        }
        if (hasAnswerStep) {
            add(
                TaskRailStep(
                    id = "answer",
                    nodeState = if (msg.isStreaming) TaskRailNodeState.Active else TaskRailNodeState.Past
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (msg.images.isNotEmpty()) {
                            MessageImagesRow(msg.images)
                        }
                        if (msg.text.isNotEmpty()) {
                            val rendered = rememberThrottledText(msg.text, msg.isStreaming)
                            SelectionContainer {
                                MarkdownText(
                                    text = rendered,
                                    onCopyCode = { onCopy(it) }
                                )
                            }
                        }
                        if (htmlPreviewPaths.isNotEmpty() && htmlViewer != null) {
                            HtmlPreviewChipsRow(
                                paths = htmlPreviewPaths,
                                onOpen = { path ->
                                    htmlViewer.openLocalHtml(
                                        containerPath = path,
                                        title = path.substringAfterLast('/'),
                                        bundleName = "local",
                                        panelId = "preview",
                                        allowNetwork = false
                                    )
                                }
                            )
                        }
                    }
                }
            )
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DshnTaskRail(
            steps = steps,
            activeStepId = activeStepId,
            cometTone = cometTone,
            turnActive = msg.isStreaming || waitingInMsg != null
        )
        AssistantFooter(
            msg = msg,
            nothingYet = nothingYet,
            isLast = isLast,
            canRegenerate = canRegenerate,
            isSpeaking = isSpeaking,
            isSpeakingLoading = isSpeakingLoading,
            onCopy = onCopy,
            onRegenerate = onRegenerate,
            onToggleReadAloud = onToggleReadAloud,
            modifier = Modifier.padding(start = 22.dp)
        )
    }
}

@Composable
private fun AssistantFooter(
    msg: UiChatMessage,
    nothingYet: Boolean,
    isLast: Boolean,
    canRegenerate: Boolean,
    isSpeaking: Boolean,
    isSpeakingLoading: Boolean,
    onCopy: (String) -> Unit,
    onRegenerate: () -> Unit,
    onToggleReadAloud: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (msg.isStreaming) {
        if (nothingYet) {
            Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
                TypingDots()
                Spacer(Modifier.width(10.dp))
                Text(
                    tr("正在思考", "Thinking"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (msg.text.isNotEmpty()) {
            // Subtle beat-synced streaming cursor bar while prose is actively arriving (UI standard §1.1, §6).
            Box(
                modifier = modifier
                    .padding(top = 2.dp)
                    .size(width = 3.dp, height = 14.dp)
                    .clip(DshnShape.Full)
                    .breathing(minAlpha = 0.2f, maxAlpha = 0.92f)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    } else if (msg.text.isNotEmpty()) {
        // Visually align the first action icon flush with the message prose while preserving 48dp touch targets.
        Row(
            modifier = modifier.offset(x = (-12).dp),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DshnCopyButton(
                onCopy = { onCopy(msg.text) },
                contentDescription = tr("复制", "Copy")
            )
            if (isSpeakingLoading) {
                Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            } else {
                MessageActionIcon(
                    icon = if (isSpeaking) Icons.Rounded.StopCircle else Icons.AutoMirrored.Rounded.VolumeUp,
                    desc = if (isSpeaking) tr("停止朗读", "Stop reading") else tr("朗读回复", "Read aloud"),
                    tint = if (isSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                ) { onToggleReadAloud() }
            }
            if (isLast && canRegenerate) {
                MessageActionIcon(Icons.Rounded.Refresh, tr("重新生成", "Regenerate")) { onRegenerate() }
            }
        }
    }
}

private fun toolIconFor(tool: UiToolCall): ImageVector {
    val name = tool.title.trim().lowercase()
    val kind = tool.kind?.trim()?.lowercase().orEmpty()
    return when {
        kind == "delete" || name in setOf("delete", "delete_file", "remove", "rm") -> Icons.Rounded.DeleteOutline
        name.startsWith("device_") -> Icons.Rounded.PhoneAndroid
        kind == "execute" || name in setOf("bash", "sh", "pwsh", "shell", "exec", "terminal", "ptc") -> Icons.Rounded.Terminal
        kind == "edit" || name in setOf("write", "edit", "str_replace_editor", "apply_patch") -> Icons.Rounded.Edit
        kind in setOf("read", "search", "fetch") || name in setOf("read", "read_image", "glob", "grep", "web_search", "web_fetch") ->
            Icons.Rounded.Description
        else -> Icons.Rounded.Build
    }
}

@Composable
private fun MessageImagesRow(images: List<UiImageAttachment>) {
    val semantic = LocalDshnColors.current
    var previewImage by remember { mutableStateOf<UiImageAttachment?>(null) }
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val targetPx = with(LocalDensity.current) { 136.dp.roundToPx() }
        for (img in images) {
            key(img.id) {
                // Decoded off the main thread at display size; a neutral tile holds the space meanwhile
                // and marks a history picture DSH could no longer read.
                val thumb = rememberAttachmentThumbnailState(img, targetPx)
                val interaction = remember { MutableInteractionSource() }
                if (thumb is ThumbnailState.Ready) {
                    Surface(
                        onClick = { previewImage = img },
                        interactionSource = interaction,
                        shape = DshnShape.M,
                        border = BorderStroke(1.dp, semantic.cardBorder),
                        modifier = Modifier
                            .size(136.dp)
                            .pressFeedback(interaction, DshnMotion.PressScaleLarge, haptic = DshnHaptic.KeyTap)
                    ) {
                        Image(
                            bitmap = thumb.bitmap,
                            contentDescription = img.displayName.ifBlank { tr("查看图片", "View image") },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(136.dp)
                            .clip(DshnShape.M)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (thumb is ThumbnailState.Failed) {
                            Icon(
                                Icons.Rounded.BrokenImage,
                                contentDescription = tr("图片无法加载", "Image unavailable"),
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
    previewImage?.let { target ->
        ImagePreviewDialog(image = target, onDismiss = { previewImage = null })
    }
}

@Composable
private fun ImagePreviewDialog(image: UiImageAttachment, onDismiss: () -> Unit) {
    val fullPx = with(LocalDensity.current) { 560.dp.roundToPx().coerceIn(1024, 2048) }
    val state = rememberAttachmentThumbnailState(image, fullPx)
    var scale by remember(image.id) { mutableFloatStateOf(1f) }
    var pan by remember(image.id) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    fun clampPan(rawPan: Offset, s: Float): Offset {
        if (s <= 1.01f || containerSize.width <= 0 || containerSize.height <= 0) return Offset.Zero
        val maxX = containerSize.width * (s - 1f) / 2f
        val maxY = containerSize.height * (s - 1f) / 2f
        return Offset(
            x = rawPan.x.coerceIn(-maxX, maxX),
            y = rawPan.y.coerceIn(-maxY, maxY)
        )
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .displayCutoutPadding()
                    .onSizeChanged { containerSize = it }
                    .pointerInput(image.id) {
                        detectTapGestures(
                            onDoubleTap = { tapOffset ->
                                if (scale > 1.05f) {
                                    scale = 1f
                                    pan = Offset.Zero
                                } else {
                                    val target = 2.5f
                                    val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                    val offsetFromCenter = (center - tapOffset) * (target - 1f)
                                    scale = target
                                    pan = clampPan(offsetFromCenter, target)
                                }
                            },
                            onTap = {
                                // Swallow taps on the image canvas when zoomed; dismiss only at 1x via background.
                                if (scale <= 1.05f) onDismiss()
                            }
                        )
                    }
                    .pointerInput(image.id) {
                        detectTransformGestures { centroid, panChange, zoomChange, _ ->
                            val prevScale = scale
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val ratio = nextScale / prevScale
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val zoomedPan = (pan - (centroid - center)) * ratio + (centroid - center) + panChange
                            scale = nextScale
                            pan = clampPan(zoomedPan, nextScale)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                when (state) {
                    is ThumbnailState.Ready -> Image(
                        bitmap = state.bitmap,
                        contentDescription = image.displayName.ifBlank { tr("图片预览", "Image preview") },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = pan.x
                                translationY = pan.y
                            }
                    )
                    is ThumbnailState.Loading -> CircularProgressIndicator(color = Color.White)
                    is ThumbnailState.Failed -> Icon(
                        Icons.Rounded.BrokenImage,
                        contentDescription = tr("图片无法加载", "Image unavailable"),
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(48.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (image.displayName.isNotBlank()) {
                    Text(
                        text = image.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                val closeInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = onDismiss,
                    interactionSource = closeInteraction,
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier
                        .size(48.dp)
                        .pressFeedback(closeInteraction, DshnMotion.PressScale)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = tr("关闭预览", "Close preview"),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberThrottledText(text: String, active: Boolean, periodMs: Long = 48): String {
    val latest = rememberUpdatedState(text)
    var shown by remember { mutableStateOf(text) }
    LaunchedEffect(active) {
        if (active) {
            snapshotFlow { latest.value }.conflate().collect {
                shown = it
                delay(periodMs)
            }
        }
    }
    return if (active) shown else text
}

@Composable
private fun MessageActionIcon(
    icon: ImageVector,
    desc: String,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier
            .size(48.dp)
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScale)
    ) {
        Icon(icon, contentDescription = desc, modifier = Modifier.size(17.dp), tint = tint)
    }
}

@Composable
private fun SystemNotice(msg: UiChatMessage, modifier: Modifier = Modifier) {
    val semantic = LocalDshnColors.current
    val error = msg.isError || msg.isUnknownOutcomeBanner
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            color = if (error) MaterialTheme.colorScheme.errorContainer else semantic.subtleBg,
            shape = DshnShape.S
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                Icon(
                    if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.Info,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(15.dp),
                    tint = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                SelectionContainer {
                    Text(
                        msg.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
