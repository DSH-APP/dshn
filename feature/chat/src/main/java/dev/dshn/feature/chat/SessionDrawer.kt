package dev.dshn.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.runtime.RuntimeLifecycleState
import dev.dshn.app.runtime.SessionSummaryItem
import dev.dshn.core.ui.BrandMark
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.StatusDot
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.components.AgentDotState
import dev.dshn.core.ui.components.DshnAnchoredMenuReveal
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnSessionSkeletonList
import dev.dshn.core.ui.components.DshnStaggeredMenuItem
import dev.dshn.core.ui.components.DshnStatusDot
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun SessionDrawer(
    vm: ChatViewModel,
    activeId: String?,
    activeTitle: String,
    activePreview: String? = null,
    sessionBusy: Boolean,
    sessionsAwaitingInput: Set<String>,
    onNewChat: () -> Unit,
    onNewChatInDir: () -> Unit,
    onOpenSession: (SessionSummaryItem) -> Unit,
    onExportSession: (SessionSummaryItem) -> Unit = {},
    onOpenPlugins: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenDeviceBridge: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val loading by vm.sessionsLoading.collectAsStateWithLifecycle()
    val error by vm.sessionsError.collectAsStateWithLifecycle()
    val runtimeStatus by vm.runtimeStatus.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val envManifest by vm.envManifest.collectAsStateWithLifecycle()
    val semantic = LocalDshnColors.current
    var query by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SessionSummaryItem?>(null) }

    val archivedIds = settings.archivedSessionIds
    val activeSessions = remember(sessions, archivedIds) {
        sessions.filter { it.id !in archivedIds }
    }
    val archivedSessions = remember(sessions, archivedIds) {
        sessions.filter { it.id in archivedIds }
    }
    LaunchedEffect(archivedSessions.size) {
        if (archivedSessions.isEmpty() && showArchived) {
            showArchived = false
        }
    }

    val visiblePool = if (showArchived) archivedSessions else activeSessions
    val filtered = remember(visiblePool, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) visiblePool
        else visiblePool.filter {
            (it.title ?: "").lowercase().contains(q) ||
                (it.preview ?: "").lowercase().contains(q) ||
                it.id.lowercase().contains(q) ||
                (it.cwd ?: "").lowercase().contains(q)
        }
    }
    val groups = groupSessionsByDay(filtered)

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.width(312.dp)
    ) {
        Column(Modifier.fillMaxHeight()) {
            Row(
                modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandMark(size = 38.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("DSHN", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "DeepSeek Harness Native",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val newChatInteraction = remember { MutableInteractionSource() }
                FilledTonalButton(
                    onClick = onNewChat,
                    enabled = !sessionBusy,
                    interactionSource = newChatInteraction,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .pressFeedback(newChatInteraction, DshnMotion.PressScaleLarge)
                        .testTag("drawer_new_chat_button"),
                    shape = DshnShape.M
                ) {
                    Icon(Icons.Rounded.AddComment, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("新对话", "New chat"))
                }
                Spacer(Modifier.width(6.dp))
                val dirBtnInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onNewChatInDir,
                    enabled = !sessionBusy,
                    interactionSource = dirBtnInteraction,
                    modifier = Modifier
                        .pressFeedback(dirBtnInteraction, DshnMotion.PressScale)
                        .testTag("drawer_new_chat_dir_button")
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = tr("在指定目录新建", "New chat in folder"))
                }
            }

            var searchFocused by remember { mutableStateOf(false) }
            val searchTiming = currentMotionTiming()
            val searchBorderColor by animateColorAsState(
                targetValue = if (searchFocused) {
                    MaterialTheme.colorScheme.primary.copy(alpha = if (semantic.isDark) 0.55f else 0.45f)
                } else {
                    semantic.cardBorder.copy(alpha = 0.72f)
                },
                animationSpec = searchTiming.tween(DshnMotion.Short),
                label = "drawerSearchBorder"
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                shape = DshnShape.M,
                color = semantic.subtleBg,
                border = BorderStroke(1.dp, searchBorderColor)
            ) {
                Row(
                    Modifier
                        .heightIn(min = 42.dp)
                        .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (searchFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { searchFocused = it.isFocused },
                        decorationBox = { inner ->
                            Box {
                                if (query.isEmpty()) {
                                    Text(tr("搜索对话", "Search chats"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                                }
                                inner()
                            }
                        }
                    )
                    AnimatedVisibility(
                        visible = query.isNotEmpty(),
                        enter = fadeIn(searchTiming.tween(DshnMotion.Short)),
                        exit = fadeOut(searchTiming.tween(DshnMotion.exitOf(DshnMotion.Short)))
                    ) {
                        val clearInteraction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(DshnShape.Full)
                                .pressFeedback(clearInteraction, DshnMotion.PressScale, haptic = DshnHaptic.KeyTap)
                                .clickable(interactionSource = clearInteraction, indication = null) { query = "" }
                                .testTag("drawer_search_clear"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = tr("清空搜索", "Clear search"),
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (archivedSessions.isNotEmpty() || showArchived) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DshnFilterChip(
                        selected = !showArchived,
                        onClick = { showArchived = false },
                        label = tr("对话 (${activeSessions.size})", "Chats (${activeSessions.size})"),
                        modifier = Modifier.testTag("drawer_filter_active")
                    )
                    DshnFilterChip(
                        selected = showArchived,
                        onClick = { showArchived = true },
                        leadingIcon = Icons.Rounded.Archive,
                        label = tr("已归档 (${archivedSessions.size})", "Archived (${archivedSessions.size})"),
                        modifier = Modifier.testTag("drawer_filter_archived")
                    )
                }
            }

            val drawerTiming = currentMotionTiming()
            val drawerView = LocalView.current
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (loading && sessions.isEmpty()) {
                    item(key = "sessions_skeleton") {
                        DshnSessionSkeletonList(count = 4)
                    }
                }
                if (filtered.isEmpty() && !loading) {
                    item {
                        Text(
                            when {
                                !error.isNullOrBlank() -> tr("对话列表暂时不可用", "Chat list unavailable right now")
                                runtimeStatus.state != RuntimeLifecycleState.HEALTHY && runtimeStatus.state != RuntimeLifecycleState.DEGRADED ->
                                    tr("运行环境启动后，这里会显示你的对话", "Your chats appear here once the runtime is running")
                                query.isNotBlank() -> tr("没有匹配的对话", "No matching chats")
                                showArchived -> tr("还没有归档的对话", "No archived chats")
                                archivedSessions.isNotEmpty() -> tr("当前对话已全部归档，可在「已归档」中查看", "All chats are archived. Switch to Archived to view them.")
                                else -> tr("还没有对话", "No chats yet")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp)
                        )
                    }
                }
                for ((label, items) in groups) {
                    item(key = "hdr-$label") {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp)
                        )
                    }
                    itemsIndexed(items, key = { _, s -> s.id }, contentType = { _, _ -> "session" }) { _, item ->
                        val isArchived = item.id in archivedIds
                        val latestIsArchived by rememberUpdatedState(isArchived)
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value == SwipeToDismissBoxValue.EndToStart) {
                                    DshnHaptics.confirm(drawerView)
                                    vm.setSessionArchived(item.id, !latestIsArchived)
                                }
                                false
                            }
                        )
                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = !sessionBusy,
                            modifier = Modifier.animateItem(
                                fadeInSpec = null,
                                placementSpec = drawerTiming.spring(DshnMotion.Gentle),
                                fadeOutSpec = null
                            ),
                            backgroundContent = {
                                if (shouldShowSwipeArchiveBackground(dismissState.dismissDirection)) {
                                    val bgColor = if (isArchived) semantic.successContainer else semantic.warningContainer
                                    val fgColor = if (isArchived) semantic.onSuccessContainer else semantic.onWarningContainer
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .fillMaxHeight()
                                            .clip(DshnShape.M)
                                            .background(bgColor)
                                            .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                                contentDescription = null,
                                                tint = fgColor,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = if (isArchived) tr("移出归档", "Unarchive") else tr("归档", "Archive"),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = fgColor
                                            )
                                        }
                                    }
                                }
                            }
                        ) {
                            SessionRow(
                                item = item,
                                isActive = item.id == activeId,
                                isArchived = isArchived,
                                activeTitle = activeTitle,
                                activePreview = activePreview,
                                enabled = !sessionBusy,
                                awaitingInput = item.id in sessionsAwaitingInput,
                                onOpen = { onOpenSession(item) },
                                onExport = { onExportSession(item) },
                                onCopyId = { vm.copyToClipboard("session id", item.id) },
                                onClose = { vm.closeSession(item.id) },
                                onToggleArchive = { vm.setSessionArchived(item.id, !isArchived) },
                                onDelete = { pendingDelete = item }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = semantic.cardBorder)
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                val itemColors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent)
                NavigationDrawerItem(
                    label = { Text(tr("插件", "Plugins")) },
                    icon = { Icon(Icons.Rounded.Extension, contentDescription = null) },
                    selected = false,
                    onClick = onOpenPlugins,
                    colors = itemColors,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("drawer_nav_plugins")
                )
                NavigationDrawerItem(
                    label = { Text(tr("终端", "Terminal")) },
                    icon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                    selected = false,
                    onClick = onOpenTerminal,
                    colors = itemColors,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("drawer_nav_terminal")
                )
                NavigationDrawerItem(
                    label = { Text(tr("设备桥与 Root", "Device bridge & Root")) },
                    icon = { Icon(Icons.Rounded.DeveloperBoard, contentDescription = null) },
                    badge = {
                        if (settings.bridgeEnabled) StatusPill(tr("已开启", "On"), PillTone.SUCCESS)
                    },
                    selected = false,
                    onClick = onOpenDeviceBridge,
                    colors = itemColors,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("drawer_nav_bridge")
                )
                NavigationDrawerItem(
                    label = { Text(tr("设置", "Settings")) },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    selected = false,
                    onClick = onOpenSettings,
                    colors = itemColors,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("drawer_nav_settings")
                )
                val (stateText, _) = runtimeStateLabel(runtimeStatus.state)
                val runtimeDotState = when (runtimeStatus.state) {
                    RuntimeLifecycleState.HEALTHY, RuntimeLifecycleState.DEGRADED -> AgentDotState.Ready
                    RuntimeLifecycleState.STARTING, RuntimeLifecycleState.STOPPING -> AgentDotState.Booting
                    RuntimeLifecycleState.ERROR -> AgentDotState.Error
                    RuntimeLifecycleState.STOPPED -> AgentDotState.Idle
                }
                Surface(
                    shape = DshnShape.S,
                    color = semantic.subtleBg,
                    border = BorderStroke(1.dp, semantic.cardBorder.copy(alpha = 0.72f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DshnStatusDot(state = runtimeDotState, dotSize = 7.dp, stateLabel = stateText)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            buildString {
                                append(tr("运行环境：", "Runtime: "))
                                append(stateText)
                                if (envManifest.dshVersion.isNotBlank()) append(" · DSH ${envManifest.dshVersion}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        val label = target.title?.takeIf { it.isNotBlank() } ?: target.id.take(12)
        ConfirmDialog(
            title = tr("删除这个对话？", "Delete this chat?"),
            text = tr(
                "将永久删除「$label」及其本地历史记录，删除后无法恢复。",
                "This permanently deletes \"$label\" and its local history log. This cannot be undone."
            ),
            confirmLabel = tr("永久删除", "Delete"),
            destructive = true,
            onConfirm = { vm.deleteSession(target.id) },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun groupSessionsByDay(items: List<SessionSummaryItem>): List<Pair<String, List<SessionSummaryItem>>> {
    val today = tr("今天", "Today")
    val yesterday = tr("昨天", "Yesterday")
    val week = tr("7 天内", "Previous 7 days")
    val earlier = tr("更早", "Earlier")
    return remember(items, today) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        val startToday = cal.timeInMillis
        val startYesterday = startToday - 86_400_000L
        val startWeek = startToday - 6 * 86_400_000L
        val buckets = linkedMapOf<String, MutableList<SessionSummaryItem>>(
            today to mutableListOf(), yesterday to mutableListOf(), week to mutableListOf(), earlier to mutableListOf()
        )
        for (s in items) {
            val ts = if (s.updatedAt > 0L) s.updatedAt else s.createdAt
            val key = when {
                ts >= startToday -> today
                ts >= startYesterday -> yesterday
                ts >= startWeek -> week
                else -> earlier
            }
            buckets.getValue(key).add(s)
        }
        buckets.filterValues { it.isNotEmpty() }.map { it.key to it.value.toList() }
    }
}

internal fun shouldShowSwipeArchiveBackground(direction: SwipeToDismissBoxValue): Boolean =
    direction == SwipeToDismissBoxValue.EndToStart

internal fun resolveSessionRowPreview(
    title: String,
    itemPreview: String?,
    isActive: Boolean,
    activePreview: String?
): String? {
    val fallbackPreview = if (isActive) activePreview?.trim()?.takeIf { it.isNotEmpty() } else null
    val candidate = itemPreview?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackPreview ?: return null
    val titleNorm = title.trimEnd('…').replace(Regex("\\s+"), " ").trim().lowercase()
    val candNorm = candidate.trimEnd('…').replace(Regex("\\s+"), " ").trim().lowercase()
    if (candNorm.isEmpty()) return null
    if (titleNorm.isNotEmpty() && (candNorm == titleNorm || titleNorm.startsWith(candNorm))) return null
    if (titleNorm.isNotEmpty() && candNorm.startsWith(titleNorm) && candNorm.length <= titleNorm.length + 6) return null
    return candidate
}

internal fun formatSessionRowMeta(
    cwd: String?,
    timestampLabel: String?,
    messageCount: Int,
    msgCountLabel: (Int) -> String
): String = buildList {
    val cleanCwd = cwd?.trim().orEmpty()
    if (cleanCwd.isNotEmpty() && cleanCwd != "/root" && cleanCwd != "/") {
        add(cleanCwd)
    }
    if (!timestampLabel.isNullOrBlank()) {
        add(timestampLabel)
    }
    if (messageCount > 0) {
        add(msgCountLabel(messageCount))
    }
}.joinToString(" · ")

@Composable
private fun SessionRow(
    item: SessionSummaryItem,
    isActive: Boolean,
    isArchived: Boolean,
    activeTitle: String,
    activePreview: String?,
    enabled: Boolean,
    awaitingInput: Boolean,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onCopyId: () -> Unit,
    onClose: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    var menu by remember { mutableStateOf(false) }
    val displayTs = if (item.updatedAt > 0L) item.updatedAt else item.createdAt
    val timeLabel = if (displayTs > 0L) timeFmt.format(Date(displayTs)) else null
    val newChatPlaceholder = tr("新对话", "New chat")
    val emptyChatLabel = tr("空白对话", "Empty chat")
    val chatPrefix = tr("对话 ", "Chat ")
    val untitledLabel = tr("未命名对话", "Untitled chat")
    val msgCountSuffix = tr(" 条消息", " msgs")
    val activeCandidateTitle = if (isActive) {
        activeTitle.takeIf { it.isNotBlank() && it != newChatPlaceholder }
    } else {
        null
    }
    val title: String = item.title?.takeIf { it.isNotBlank() }
        ?: activeCandidateTitle
        ?: if (item.messageCount == 0 && item.preview.isNullOrBlank()) {
            if (isActive) newChatPlaceholder else emptyChatLabel
        } else if (timeLabel != null) {
            chatPrefix + timeLabel
        } else {
            untitledLabel
        }
    val preview = resolveSessionRowPreview(
        title = title,
        itemPreview = item.preview,
        isActive = isActive,
        activePreview = activePreview
    )
    val metaText = formatSessionRowMeta(
        cwd = item.cwd,
        timestampLabel = timeLabel,
        messageCount = item.messageCount,
        msgCountLabel = { n -> "$n$msgCountSuffix" }
    ).ifBlank { item.cwd ?: "/root" }
    val semantic = LocalDshnColors.current
    val rowInteraction = remember { MutableInteractionSource() }
    Surface(
        onClick = onOpen,
        enabled = enabled,
        interactionSource = rowInteraction,
        shape = DshnShape.M,
        color = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = if (isActive) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.24f))
        } else {
            BorderStroke(1.dp, semantic.cardBorder.copy(alpha = 0.72f))
        },
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(rowInteraction, DshnMotion.PressScaleLarge)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 9.dp, bottom = 9.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (preview != null) {
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!item.error.isNullOrBlank()) {
                    Text(
                        tr("读取警告：", "Read warning: ") + item.error,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.corrupt || item.readOnly) MaterialTheme.colorScheme.error else LocalDshnColors.current.warning,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            when {
                item.corrupt || item.readOnly -> Icon(
                    Icons.Rounded.WarningAmber,
                    contentDescription = tr("只读", "Read-only"),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
                awaitingInput -> StatusDot(PillTone.WARNING, size = 7.dp, pulsing = true)
                !item.error.isNullOrBlank() -> Icon(
                    Icons.Rounded.WarningAmber,
                    contentDescription = tr("警告", "Warning"),
                    tint = LocalDshnColors.current.warning,
                    modifier = Modifier.size(16.dp)
                )
                item.live -> StatusDot(PillTone.SUCCESS, size = 6.dp)
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = tr("更多", "More"), modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            var menuIdx = 0
                            DshnStaggeredMenuItem(index = menuIdx++) {
                                DropdownMenuItem(
                                    text = { Text(if (isArchived) tr("取消归档", "Unarchive") else tr("归档对话", "Archive chat")) },
                                    leadingIcon = {
                                        Icon(
                                            if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = { menu = false; onToggleArchive() }
                                )
                            }
                            if (item.live) {
                                DshnStaggeredMenuItem(index = menuIdx++) {
                                    DropdownMenuItem(
                                        text = { Text(tr("关闭对话（释放资源）", "Close session (free resources)")) },
                                        leadingIcon = { Icon(Icons.Rounded.Cancel, contentDescription = null) },
                                        onClick = { menu = false; onClose() }
                                    )
                                }
                            }
                            DshnStaggeredMenuItem(index = menuIdx++) {
                                DropdownMenuItem(
                                    text = { Text(tr("导出对话 (Markdown)", "Export chat (Markdown)")) },
                                    leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                    onClick = { menu = false; onExport() }
                                )
                            }
                            DshnStaggeredMenuItem(index = menuIdx++) {
                                DropdownMenuItem(
                                    text = { Text(tr("复制对话 ID", "Copy session ID")) },
                                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                    onClick = { menu = false; onCopyId() }
                                )
                            }
                            HorizontalDivider(color = semantic.cardBorder)
                            DshnStaggeredMenuItem(index = menuIdx) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            tr("删除对话", "Delete chat"),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = { menu = false; onDelete() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
