package dev.dshn.feature.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.runtime.ContainerFileEntry
import dev.dshn.app.runtime.ContainerFileManager
import dev.dshn.app.runtime.ContainerFileSortMode
import dev.dshn.app.runtime.DshnStorageManager
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.LocalHtmlViewerLauncher
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ContainerFileManagerScreen(
    vm: StorageViewModel,
    initialPath: String = ContainerFileManager.ROOT_HOME,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val htmlViewer = LocalHtmlViewerLauncher.current
    val semantic = LocalDshnColors.current

    val settings by vm.settings.collectAsStateWithLifecycle()
    val currentPath by vm.currentPath.collectAsStateWithLifecycle()
    val entries by vm.fileEntries.collectAsStateWithLifecycle()
    val loading by vm.fileLoading.collectAsStateWithLifecycle()
    val fileError by vm.fileError.collectAsStateWithLifecycle()
    val showHidden by vm.showHidden.collectAsStateWithLifecycle()
    val sortMode by vm.sortMode.collectAsStateWithLifecycle()
    val hasWorkspaceMount by vm.hasWorkspaceMount.collectAsStateWithLifecycle()
    val busyZh by vm.busyMessageZh.collectAsStateWithLifecycle()
    val busyEn by vm.busyMessageEn.collectAsStateWithLifecycle()

    var filterQuery by remember { mutableStateOf("") }
    var topMenuExpanded by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ContainerFileEntry?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ContainerFileEntry?>(null) }
    var selectedFileForActions by remember { mutableStateOf<ContainerFileEntry?>(null) }
    var pendingExportPath by remember { mutableStateOf<String?>(null) }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    val importPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.importFilesToCurrentDir(context, uris)
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val path = pendingExportPath
        pendingExportPath = null
        if (uri != null && path != null) {
            vm.exportContainerFileToUri(context, path, uri)
        }
    }

    LaunchedEffect(initialPath) {
        vm.openDirectory(initialPath)
    }

    val canNavigateUp = remember(currentPath) {
        ContainerFileManager.parentContainerPath(currentPath) != null
    }
    BackHandler(enabled = canNavigateUp) {
        vm.navigateUp()
    }

    val visibleEntries = remember(entries, filterQuery) {
        val q = filterQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) entries else entries.filter { it.name.lowercase(Locale.ROOT).contains(q) }
    }

    val defaultUploadsPath = remember(settings.defaultCwd) {
        "${settings.defaultCwd.ifBlank { ContainerFileManager.ROOT_HOME }.trimEnd('/')}/uploads"
    }

    fun launchExportToPhone(entry: ContainerFileEntry) {
        pendingExportPath = entry.containerPath
        try {
            exportFileLauncher.launch(entry.name)
        } catch (_: ActivityNotFoundException) {
            pendingExportPath = null
            vm.showNotice("系统未提供文件保存器", "No document creator available on this device")
        }
    }

    fun launchShare(entry: ContainerFileEntry) {
        vm.prepareShareFile(entry) { stagedFile, mimeType ->
            try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", stagedFile)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, entry.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(sendIntent, entry.name))
            } catch (t: Throwable) {
                vm.showNotice("无法调用系统分享：${t.message}", "Share failed: ${t.message}")
            }
        }
    }

    fun openHtmlPreview(entry: ContainerFileEntry) {
        val launcher = htmlViewer
        if (launcher == null) {
            vm.showNotice("本地 HTML 预览器不可用", "Local HTML viewer unavailable")
            return
        }
        launcher.openLocalHtml(
            containerPath = entry.containerPath,
            title = entry.name,
            bundleName = null,
            panelId = null,
            allowNetwork = false
        )
    }

    val dirTitle = remember(currentPath) {
        when (currentPath) {
            ContainerFileManager.ROOT_HOME -> "/root"
            ContainerFileManager.WORKSPACE_MOUNT -> "/mnt/workspace"
            else -> currentPath.substringAfterLast('/')
        }
    }

    SecondaryScaffold(
        title = dirTitle,
        subtitle = currentPath,
        onBack = onBack,
        actions = {
            IconButton(
                onClick = {
                    newFolderName = ""
                    showCreateFolderDialog = true
                },
                enabled = busyZh == null
            ) {
                Icon(Icons.Rounded.CreateNewFolder, contentDescription = tr("新建文件夹", "New folder"))
            }
            IconButton(
                onClick = {
                    try {
                        importPicker.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        vm.showNotice("系统未提供文件选择器", "No document picker available")
                    }
                },
                enabled = busyZh == null
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = tr("导入文件到当前目录", "Import files"))
            }
            Box {
                IconButton(onClick = { topMenuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = tr("更多选项", "More options"))
                }
                DropdownMenu(
                    expanded = topMenuExpanded,
                    onDismissRequest = { topMenuExpanded = false },
                    shape = DshnShape.M,
                    containerColor = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, semantic.cardBorder)
                ) {
                    DropdownMenuItem(
                        text = { Text(tr("刷新列表", "Refresh")) },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        onClick = { topMenuExpanded = false; vm.refreshDirectory() }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (showHidden) tr("隐藏以 . 开头的文件", "Hide dotfiles")
                                else tr("显示隐藏文件 (.*)", "Show hidden files")
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (showHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null
                            )
                        },
                        onClick = { topMenuExpanded = false; vm.setShowHidden(!showHidden) }
                    )
                    HorizontalDivider(color = semantic.cardBorder)
                    DropdownMenuItem(
                        text = {
                            Text(
                                tr("按名称排序", "Sort by name") +
                                    if (sortMode == ContainerFileSortMode.NAME) " ✓" else ""
                            )
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                        onClick = { topMenuExpanded = false; vm.setSortMode(ContainerFileSortMode.NAME) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                tr("按大小排序", "Sort by size") +
                                    if (sortMode == ContainerFileSortMode.SIZE_DESC) " ✓" else ""
                            )
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                        onClick = { topMenuExpanded = false; vm.setSortMode(ContainerFileSortMode.SIZE_DESC) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                tr("按修改时间排序", "Sort by modified") +
                                    if (sortMode == ContainerFileSortMode.MODIFIED_DESC) " ✓" else ""
                            )
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                        onClick = { topMenuExpanded = false; vm.setSortMode(ContainerFileSortMode.MODIFIED_DESC) }
                    )
                }
            }
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
        ) {
            // Quick root/location chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DshnFilterChip(
                    selected = currentPath == ContainerFileManager.ROOT_HOME,
                    onClick = { vm.openDirectory(ContainerFileManager.ROOT_HOME) },
                    label = "/root"
                )
                DshnFilterChip(
                    selected = currentPath == defaultUploadsPath,
                    onClick = { vm.openDirectory(defaultUploadsPath) },
                    label = "uploads"
                )
                if (hasWorkspaceMount) {
                    DshnFilterChip(
                        selected = currentPath.startsWith(ContainerFileManager.WORKSPACE_MOUNT),
                        onClick = { vm.openDirectory(ContainerFileManager.WORKSPACE_MOUNT) },
                        label = "/mnt/workspace"
                    )
                }
            }

            // Parent / filter controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canNavigateUp) {
                    Surface(
                        onClick = { vm.navigateUp() },
                        shape = DshnShape.S,
                        color = semantic.subtleBg,
                        border = BorderStroke(1.dp, semantic.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = tr("上一级", "Up"),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(tr("上一级", "Up"), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    DshnTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = tr("筛选当前目录…", "Filter folder…")
                    )
                }
            }

            if (busyZh != null) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    InfoBanner(
                        title = tr("正在处理", "Working"),
                        text = tr(busyZh.orEmpty(), busyEn.orEmpty()),
                        tone = PillTone.INFO
                    )
                }
            }

            if (fileError != null) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    InfoBanner(
                        title = tr("无法读取目录", "Cannot read directory"),
                        text = fileError.orEmpty(),
                        tone = PillTone.ERROR,
                        actionLabel = tr("回到 /root", "Go to /root"),
                        onAction = { vm.openDirectory(ContainerFileManager.ROOT_HOME) }
                    )
                }
            }

            if (loading && entries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            } else if (visibleEntries.isEmpty() && fileError == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (filterQuery.isNotBlank()) {
                                tr("没有匹配的文件", "No matching files")
                            } else {
                                tr("当前目录为空，可点击右上角导入文件或新建文件夹", "Folder is empty. Import files or create a folder above.")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp)
                ) {
                    item(key = "header_count") {
                        Text(
                            tr("共 ${visibleEntries.size} 项", "${visibleEntries.size} items"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                        )
                    }
                    item(key = "file_card") {
                        Surface(
                            shape = DshnShape.L,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, semantic.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                visibleEntries.forEachIndexed { idx, entry ->
                                    if (idx > 0) SettingsDivider(indent = 52.dp)
                                    ContainerFileRow(
                                        entry = entry,
                                        timeFmt = timeFmt,
                                        onClick = {
                                            when {
                                                entry.isEscapedSymlink -> {
                                                    vm.showNotice(
                                                        "该符号链接指向容器外部，已禁止访问",
                                                        "Symlink points outside allowed container roots"
                                                    )
                                                }
                                                entry.isDirectory -> {
                                                    filterQuery = ""
                                                    vm.openDirectory(entry.containerPath)
                                                }
                                                entry.isHtmlPreviewable -> openHtmlPreview(entry)
                                                else -> selectedFileForActions = entry
                                            }
                                        },
                                        onPreviewHtml = { openHtmlPreview(entry) },
                                        onExportToPhone = { launchExportToPhone(entry) },
                                        onShare = { launchShare(entry) },
                                        onCopyPath = { vm.copyToClipboard("container path", entry.containerPath) },
                                        onRename = {
                                            renameTarget = entry
                                            renameValue = entry.name
                                        },
                                        onDelete = { deleteTarget = entry }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            shape = DshnShape.L,
            title = { Text(tr("新建文件夹", "New folder")) },
            text = {
                DshnTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = tr("文件夹名称", "Folder name"),
                    placeholder = tr("例如 notes", "e.g. notes")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newFolderName.trim()
                        if (name.isNotEmpty()) {
                            showCreateFolderDialog = false
                            vm.createFolder(name)
                        }
                    },
                    shape = DshnShape.S
                ) { Text(tr("创建", "Create")) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text(tr("取消", "Cancel")) }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            shape = DshnShape.L,
            title = { Text(tr("重命名", "Rename")) },
            text = {
                DshnTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    label = tr("新名称", "New name")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = renameValue.trim()
                        if (name.isNotEmpty()) {
                            renameTarget = null
                            vm.renameEntry(target.containerPath, name)
                        }
                    },
                    shape = DshnShape.S
                ) { Text(tr("确定", "Rename")) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(tr("取消", "Cancel")) }
            }
        )
    }

    selectedFileForActions?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedFileForActions = null },
            shape = DshnShape.L,
            title = {
                Text(
                    entry.name,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        entry.containerPath,
                        style = DshnType.CodeSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${DshnStorageManager.formatBytes(entry.sizeBytes)} · ${entry.mimeType}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = DshnShape.M,
                        color = semantic.subtleBg,
                        border = BorderStroke(1.dp, semantic.cardBorder)
                    ) {
                        Column {
                            if (entry.isHtmlPreviewable) {
                                FileActionItem(
                                    icon = Icons.Rounded.OpenInBrowser,
                                    label = tr("应用内预览 HTML", "Preview HTML in app"),
                                    onClick = { selectedFileForActions = null; openHtmlPreview(entry) }
                                )
                                SettingsDivider(indent = 44.dp)
                            }
                            FileActionItem(
                                icon = Icons.Rounded.Download,
                                label = tr("保存到手机", "Save to phone"),
                                onClick = { selectedFileForActions = null; launchExportToPhone(entry) }
                            )
                            SettingsDivider(indent = 44.dp)
                            FileActionItem(
                                icon = Icons.Rounded.Share,
                                label = tr("分享 / 外部打开", "Share / open with"),
                                onClick = { selectedFileForActions = null; launchShare(entry) }
                            )
                            SettingsDivider(indent = 44.dp)
                            FileActionItem(
                                icon = Icons.Rounded.ContentCopy,
                                label = tr("复制容器路径", "Copy container path"),
                                onClick = {
                                    selectedFileForActions = null
                                    vm.copyToClipboard("container path", entry.containerPath)
                                }
                            )
                            if (!entry.isProtectedAnchor) {
                                SettingsDivider(indent = 44.dp)
                                FileActionItem(
                                    icon = Icons.Rounded.DriveFileRenameOutline,
                                    label = tr("重命名", "Rename"),
                                    onClick = {
                                        selectedFileForActions = null
                                        renameTarget = entry
                                        renameValue = entry.name
                                    }
                                )
                                SettingsDivider(indent = 44.dp)
                                FileActionItem(
                                    icon = Icons.Rounded.DeleteOutline,
                                    label = tr("删除", "Delete"),
                                    destructive = true,
                                    onClick = {
                                        selectedFileForActions = null
                                        deleteTarget = entry
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedFileForActions = null }) { Text(tr("关闭", "Close")) }
            }
        )
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = tr(
                if (target.isDirectory) "删除文件夹？" else "删除文件？",
                if (target.isDirectory) "Delete folder?" else "Delete file?"
            ),
            text = tr(
                "将永久删除「${target.name}」${if (target.isDirectory) "及其内部全部内容" else ""}，删除后无法恢复。",
                "Permanently deletes \"${target.name}\"${if (target.isDirectory) " and all contents inside" else ""}. This cannot be undone."
            ),
            confirmLabel = tr("删除", "Delete"),
            destructive = true,
            onConfirm = {
                deleteTarget = null
                vm.deleteEntry(target)
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun ContainerFileRow(
    entry: ContainerFileEntry,
    timeFmt: SimpleDateFormat,
    onClick: () -> Unit,
    onPreviewHtml: () -> Unit,
    onExportToPhone: () -> Unit,
    onShare: () -> Unit,
    onCopyPath: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val semantic = LocalDshnColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val icon: ImageVector = when {
        entry.isEscapedSymlink || entry.isSymlink -> Icons.Rounded.Link
        entry.isDirectory -> Icons.Rounded.Folder
        entry.isHtmlPreviewable -> Icons.Rounded.OpenInBrowser
        entry.mimeType.startsWith("image/") -> Icons.Rounded.Image
        entry.mimeType == "application/zip" || entry.mimeType == "application/gzip" || entry.mimeType == "application/x-tar" ->
            Icons.Rounded.FolderZip
        entry.mimeType == "application/json" || entry.mimeType == "text/yaml" || entry.mimeType == "text/markdown" ->
            Icons.Rounded.Code
        else -> Icons.Rounded.Description
    }
    val iconTint = when {
        entry.isEscapedSymlink -> MaterialTheme.colorScheme.error
        entry.isDirectory -> MaterialTheme.colorScheme.primary
        entry.isHtmlPreviewable -> semantic.success
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (entry.isEscapedSymlink) {
                    StatusPill(tr("受限链接", "Blocked link"), PillTone.ERROR)
                } else if (entry.isHtmlPreviewable) {
                    StatusPill("HTML", PillTone.SUCCESS)
                }
            }
            val meta = buildString {
                if (entry.isDirectory) {
                    append(tr("文件夹", "Folder"))
                } else if (!entry.isEscapedSymlink) {
                    append(DshnStorageManager.formatBytes(entry.sizeBytes))
                } else {
                    append(tr("指向受限路径", "Outside container root"))
                }
                if (entry.lastModifiedMs > 0L) {
                    append(" · ")
                    append(timeFmt.format(Date(entry.lastModifiedMs)))
                }
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!entry.isEscapedSymlink) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = tr("文件操作", "File actions"),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    shape = DshnShape.M,
                    containerColor = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, semantic.cardBorder)
                ) {
                    if (entry.isHtmlPreviewable) {
                        DropdownMenuItem(
                            text = { Text(tr("应用内预览", "Preview in app")) },
                            leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, contentDescription = null) },
                            onClick = { menuExpanded = false; onPreviewHtml() }
                        )
                    }
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text(tr("保存到手机", "Save to phone")) },
                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                            onClick = { menuExpanded = false; onExportToPhone() }
                        )
                        DropdownMenuItem(
                            text = { Text(tr("分享 / 外部打开", "Share / open")) },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = { menuExpanded = false; onShare() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(tr("复制容器路径", "Copy path")) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                        onClick = { menuExpanded = false; onCopyPath() }
                    )
                    if (!entry.isProtectedAnchor) {
                        DropdownMenuItem(
                            text = { Text(tr("重命名", "Rename")) },
                            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                            onClick = { menuExpanded = false; onRename() }
                        )
                        HorizontalDivider(color = semantic.cardBorder)
                        DropdownMenuItem(
                            text = { Text(tr("删除", "Delete"), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = { menuExpanded = false; onDelete() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileActionItem(
    icon: ImageVector,
    label: String,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}
