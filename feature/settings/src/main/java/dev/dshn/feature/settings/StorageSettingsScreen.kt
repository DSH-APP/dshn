package dev.dshn.feature.settings

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DriveFolderUpload
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.runtime.ContainerFileManager
import dev.dshn.app.runtime.DshnStorageManager
import dev.dshn.app.runtime.StorageBreakdown
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.appVersionName
import dev.dshn.core.ui.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StorageSettingsScreen(
    vm: StorageViewModel,
    onBack: () -> Unit,
    onOpenFileManager: (String) -> Unit
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val manifest by vm.envManifest.collectAsStateWithLifecycle()
    val breakdown by vm.breakdown.collectAsStateWithLifecycle()
    val loading by vm.storageLoading.collectAsStateWithLifecycle()
    val busyZh by vm.busyMessageZh.collectAsStateWithLifecycle()
    val busyEn by vm.busyMessageEn.collectAsStateWithLifecycle()
    val hasWorkspaceMount by vm.hasWorkspaceMount.collectAsStateWithLifecycle()

    val appVersion = remember(context) { appVersionName(context) }
    val timeFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var confirmClearUploads by remember { mutableStateOf(false) }
    var confirmRestoreSnap by remember { mutableStateOf<String?>(null) }
    var confirmDeleteSnap by remember { mutableStateOf<String?>(null) }
    var confirmPruneSnaps by remember { mutableStateOf(false) }

    val isBusy = busyZh != null

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gzip")
    ) { uri ->
        if (uri != null) {
            vm.exportDshBackup(context, uri, appVersion)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
        }
    }

    LaunchedEffect(Unit) {
        vm.refreshStorage()
    }

    val defaultCwd = settings.defaultCwd.ifBlank { ContainerFileManager.ROOT_HOME }
    val uploadsContainerPath = "${defaultCwd.trimEnd('/')}/uploads"

    SecondaryScaffold(
        title = tr("存储与数据管理", "Storage & data"),
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { vm.refreshStorage() },
                enabled = !loading && !isBusy
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = tr("刷新统计", "Refresh"))
                }
            }
        }
    ) { inner ->
        SettingsList(inner) {
            if (busyZh != null) {
                item {
                    InfoBanner(
                        title = tr("正在处理", "Working"),
                        text = tr(busyZh.orEmpty(), busyEn.orEmpty()),
                        tone = PillTone.INFO
                    )
                }
            }

            item {
                StorageSummaryCard(
                    breakdown = breakdown,
                    loading = loading
                )
            }

            item {
                SettingsGroup(
                    title = tr("容器文件管理", "Container files"),
                    footer = tr(
                        "仅开放容器 /root 与已映射的工作区目录，自动隐藏并禁止访问 API Key 等凭据文件。",
                        "Confined to /root and any mounted workspace. API keys and credential files are always hidden and blocked."
                    )
                ) {
                    SettingsRow(
                        title = tr("浏览容器文件", "Browse container files"),
                        subtitle = tr(
                            "管理 /root 下的文件、导入、保存到手机或预览 HTML",
                            "Browse /root, import, export to phone, or preview HTML"
                        ),
                        value = DshnStorageManager.formatBytes(breakdown.workspaceFilesBytes),
                        icon = Icons.Rounded.FolderOpen,
                        enabled = manifest.rootfsReady && !isBusy,
                        onClick = { onOpenFileManager(ContainerFileManager.ROOT_HOME) }
                    )
                    if (breakdown.uploadsFileCount > 0) {
                        SettingsDivider()
                        SettingsRow(
                            title = tr("上传附件目录 (uploads)", "Uploads folder"),
                            subtitle = uploadsContainerPath,
                            value = tr(
                                "${breakdown.uploadsFileCount} 项 · ${DshnStorageManager.formatBytes(breakdown.uploadsBytes)}",
                                "${breakdown.uploadsFileCount} files · ${DshnStorageManager.formatBytes(breakdown.uploadsBytes)}"
                            ),
                            icon = Icons.Rounded.UploadFile,
                            enabled = manifest.rootfsReady && !isBusy,
                            onClick = { onOpenFileManager(uploadsContainerPath) }
                        )
                    }
                    if (hasWorkspaceMount) {
                        SettingsDivider()
                        SettingsRow(
                            title = tr("宿主机映射工作区", "Mounted host workspace"),
                            subtitle = ContainerFileManager.WORKSPACE_MOUNT,
                            icon = Icons.Rounded.SdStorage,
                            enabled = manifest.rootfsReady && !isBusy,
                            onClick = { onOpenFileManager(ContainerFileManager.WORKSPACE_MOUNT) }
                        )
                    }
                }
            }

            item {
                SettingsGroup(
                    title = tr("数据备份与迁移", "Backup & migration"),
                    footer = tr(
                        "应用禁用 Android 自动备份以保护隐私；卸载前建议先导出 ~/.dsh 备份包。导出自动剔除明文 API Key 与登录凭据，导入时保留本机已有凭据。",
                        "Android auto-backup is disabled for privacy; export ~/.dsh before uninstalling. Exports exclude API keys/credentials, and imports preserve existing local credentials."
                    )
                ) {
                    SettingsRow(
                        title = tr("导出 ~/.dsh 备份包 (.tar.gz)", "Export ~/.dsh backup (.tar.gz)"),
                        subtitle = tr(
                            "打包全部对话记录（${breakdown.sessionCount} 个）、配置与附件，保存到手机",
                            "Archive all chats (${breakdown.sessionCount}), config & attachments to phone"
                        ),
                        value = DshnStorageManager.formatBytes(breakdown.dshDataBytes),
                        icon = Icons.Rounded.Backup,
                        enabled = manifest.rootfsReady && !isBusy,
                        showChevron = false,
                        onClick = {
                            try {
                                exportBackupLauncher.launch(DshnStorageManager.buildBackupFileName())
                            } catch (_: ActivityNotFoundException) {
                                vm.showNotice("系统未提供文件保存器", "No document creator available on this device")
                            }
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = tr("从备份包导入恢复", "Import backup archive"),
                        subtitle = tr(
                            "支持 DSHN 导出包或标准 ~/.dsh 压缩包，导入前自动创建回滚快照",
                            "Supports DSHN backups or ~/.dsh .tar.gz archives; creates a safety snapshot first"
                        ),
                        icon = Icons.Rounded.DriveFolderUpload,
                        enabled = manifest.rootfsReady && !isBusy,
                        showChevron = false,
                        onClick = {
                            try {
                                importBackupLauncher.launch(
                                    arrayOf(
                                        "application/gzip",
                                        "application/x-gzip",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            } catch (_: ActivityNotFoundException) {
                                vm.showNotice("系统未提供文件选择器", "No document picker available on this device")
                            }
                        }
                    )
                }
            }

            item {
                SettingsGroup(
                    title = tr("环境快照", "Snapshots"),
                    footer = tr(
                        "快照存储在应用私有目录，卸载应用会一并清除；重要数据请使用上方「导出备份包」。",
                        "Snapshots live in app-private storage and are removed on uninstall. Use Export backup above for durable copies."
                    )
                ) {
                    SettingsRow(
                        title = tr("立即创建快照", "Create snapshot"),
                        value = if (breakdown.snapshots.isNotEmpty()) {
                            tr(
                                "${breakdown.snapshots.size} 份 · ${DshnStorageManager.formatBytes(breakdown.snapshotsBytes)}",
                                "${breakdown.snapshots.size} · ${DshnStorageManager.formatBytes(breakdown.snapshotsBytes)}"
                            )
                        } else {
                            tr("暂无", "None")
                        },
                        icon = Icons.Rounded.CameraAlt,
                        enabled = manifest.rootfsReady && !isBusy,
                        showChevron = false,
                        onClick = { vm.createSnapshot() }
                    )
                    for (item in breakdown.snapshots) {
                        val snap = item.info
                        SettingsDivider()
                        SettingsRow(
                            title = if (snap.createdAtMs > 0L) timeFmt.format(Date(snap.createdAtMs)) else snap.id,
                            subtitle = buildString {
                                append(tr("${snap.sessionCount} 个对话", "${snap.sessionCount} chats"))
                                append(" · ")
                                append(DshnStorageManager.formatBytes(item.sizeBytes))
                                if (snap.dshVersion.isNotBlank()) append(" · DSH ${snap.dshVersion}")
                            },
                            icon = Icons.Rounded.Restore,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            enabled = !isBusy,
                            showChevron = false,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = { confirmRestoreSnap = snap.id },
                                        enabled = !isBusy
                                    ) { Text(tr("恢复", "Restore")) }
                                    IconButton(
                                        onClick = { confirmDeleteSnap = snap.id },
                                        enabled = !isBusy
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = tr("删除快照", "Delete snapshot"),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        )
                    }
                    if (breakdown.snapshots.size > 1) {
                        SettingsDivider()
                        SettingsRow(
                            title = tr("清理旧快照（仅保留最新 1 份）", "Prune old snapshots (keep latest 1)"),
                            icon = Icons.Rounded.DeleteSweep,
                            iconTint = MaterialTheme.colorScheme.error,
                            enabled = !isBusy,
                            showChevron = false,
                            onClick = { confirmPruneSnaps = true }
                        )
                    }
                }
            }

            item {
                SettingsGroup(
                    title = tr("空间清理", "Cleanup"),
                    footer = tr(
                        "清理临时缓存与 V8 编译缓存不会丢失对话或设置，下次启动时会自动按需重建。",
                        "Clearing temporary and V8 caches never deletes chats or settings; caches rebuild automatically."
                    )
                ) {
                    SettingsRow(
                        title = tr("清理临时与编译缓存", "Clear temp & V8 caches"),
                        subtitle = tr(
                            "图片暂存、相机临时文件、分享缓存、Node V8 编译缓存",
                            "Image temp, camera temp, share cache & Node V8 compile cache"
                        ),
                        value = DshnStorageManager.formatBytes(breakdown.totalCleanableCacheBytes),
                        icon = Icons.Rounded.CleaningServices,
                        enabled = !isBusy && breakdown.totalCleanableCacheBytes > 0L,
                        showChevron = false,
                        onClick = { vm.clearTemporaryCaches() }
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = tr("清理本地插件暂存", "Clear local plugin staging"),
                        subtitle = tr(
                            "自动保留已安装本地插件引用的包，仅清理冗余暂存",
                            "Protects active local plugins; removes only unreferenced staging"
                        ),
                        value = DshnStorageManager.formatBytes(breakdown.cleanablePluginStagingBytes),
                        icon = Icons.Rounded.Extension,
                        enabled = !isBusy && breakdown.cleanablePluginStagingBytes > 0L,
                        showChevron = false,
                        onClick = { vm.clearPluginStaging() }
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = tr("清空 uploads 上传目录", "Clear uploads folder"),
                        subtitle = tr(
                            "$uploadsContainerPath（${breakdown.uploadsFileCount} 个文件）",
                            "$uploadsContainerPath (${breakdown.uploadsFileCount} files)"
                        ),
                        value = DshnStorageManager.formatBytes(breakdown.uploadsBytes),
                        icon = Icons.Rounded.DeleteSweep,
                        iconTint = MaterialTheme.colorScheme.error,
                        enabled = !isBusy && breakdown.uploadsFileCount > 0,
                        showChevron = false,
                        onClick = { confirmClearUploads = true }
                    )
                }
            }
        }
    }

    pendingImportUri?.let { uri ->
        ConfirmDialog(
            title = tr("导入 ~/.dsh 备份？", "Import ~/.dsh backup?"),
            text = tr(
                "导入前将自动为当前数据创建一份回滚快照并暂停运行环境，本机已保存的 API Key 与登录凭据保持不变。确认继续？",
                "A pre-import safety snapshot will be created automatically and the runtime will restart. Saved local API keys and credentials are preserved. Continue?"
            ),
            confirmLabel = tr("开始导入", "Import"),
            destructive = true,
            onConfirm = {
                pendingImportUri = null
                vm.importDshBackup(context, uri)
            },
            onDismiss = { pendingImportUri = null }
        )
    }

    confirmRestoreSnap?.let { id ->
        ConfirmDialog(
            title = tr("恢复该快照？", "Restore snapshot?"),
            text = tr(
                "当前对话记录与 DSH 配置将被快照覆盖（API Key 不受影响），完成后将重启运行环境。",
                "Current chats and DSH config will be replaced by this snapshot (API keys unaffected), and the runtime will restart."
            ),
            confirmLabel = tr("恢复", "Restore"),
            destructive = true,
            onConfirm = {
                confirmRestoreSnap = null
                vm.restoreSnapshot(id)
            },
            onDismiss = { confirmRestoreSnap = null }
        )
    }

    confirmDeleteSnap?.let { id ->
        ConfirmDialog(
            title = tr("删除该快照？", "Delete snapshot?"),
            text = tr(
                "删除后无法恢复该历史快照，但不会影响当前对话和运行环境。",
                "This permanently deletes the snapshot without affecting live chats or runtime."
            ),
            confirmLabel = tr("删除", "Delete"),
            destructive = true,
            onConfirm = {
                confirmDeleteSnap = null
                vm.deleteSnapshot(id)
            },
            onDismiss = { confirmDeleteSnap = null }
        )
    }

    if (confirmPruneSnaps) {
        ConfirmDialog(
            title = tr("清理旧快照？", "Prune old snapshots?"),
            text = tr(
                "将删除除最新 1 份外的全部历史快照以释放存储空间，不影响当前数据。",
                "Deletes all older snapshots except the most recent one to free space."
            ),
            confirmLabel = tr("清理", "Prune"),
            destructive = true,
            onConfirm = {
                confirmPruneSnaps = false
                vm.pruneOldSnapshots(keepLatest = 1)
            },
            onDismiss = { confirmPruneSnaps = false }
        )
    }

    if (confirmClearUploads) {
        ConfirmDialog(
            title = tr("清空 uploads 上传目录？", "Clear uploads folder?"),
            text = tr(
                "将永久删除 $uploadsContainerPath 内的 ${breakdown.uploadsFileCount} 个文件（共 ${DshnStorageManager.formatBytes(breakdown.uploadsBytes)}）。",
                "Permanently deletes ${breakdown.uploadsFileCount} files (${DshnStorageManager.formatBytes(breakdown.uploadsBytes)}) inside $uploadsContainerPath."
            ),
            confirmLabel = tr("清空", "Clear"),
            destructive = true,
            onConfirm = {
                confirmClearUploads = false
                vm.clearUploads()
            },
            onDismiss = { confirmClearUploads = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageSummaryCard(
    breakdown: StorageBreakdown,
    loading: Boolean
) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val total = breakdown.totalAppBytes.coerceAtLeast(1L)
    val runtimeColor = cs.primary
    val dshColor = cs.tertiary
    val workspaceColor = semantic.success
    val snapCacheColor = semantic.warning

    val snapAndCacheBytes = breakdown.snapshotsBytes +
        breakdown.pluginStagingBytes +
        breakdown.tempCachesBytes +
        breakdown.v8CacheBytes +
        breakdown.logsBytes

    Surface(
        shape = DshnShape.L,
        color = semantic.heroBg,
        border = BorderStroke(1.dp, cs.primary.copy(alpha = if (semantic.isDark) 0.24f else 0.14f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("DSHN 已占用存储", "DSHN storage used"),
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (loading && breakdown.computedAtMs == 0L) {
                            tr("正在统计…", "Calculating…")
                        } else {
                            DshnStorageManager.formatBytes(breakdown.totalAppBytes)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface
                    )
                }
                if (breakdown.deviceAvailableBytes > 0L) {
                    StatusPill(
                        text = tr(
                            "手机可用 ${DshnStorageManager.formatBytes(breakdown.deviceAvailableBytes)}",
                            "${DshnStorageManager.formatBytes(breakdown.deviceAvailableBytes)} free"
                        ),
                        tone = PillTone.NEUTRAL
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Multi-segment horizontal bar (no legacy LinearProgressIndicator)
            val segments = listOf(
                runtimeColor to breakdown.runtimeEnvBytes,
                dshColor to breakdown.dshDataBytes,
                workspaceColor to breakdown.workspaceFilesBytes,
                snapCacheColor to snapAndCacheBytes
            ).filter { it.second > 0L }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(DshnShape.Full)
                    .background(cs.surfaceVariant),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (segments.isEmpty()) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight().background(cs.surfaceVariant))
                } else {
                    for ((color, bytes) in segments) {
                        val fraction = (bytes.toFloat() / total.toFloat()).coerceAtLeast(0.02f)
                        Box(
                            modifier = Modifier
                                .weight(fraction)
                                .fillMaxHeight()
                                .background(color)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StorageLegendDot(
                    color = runtimeColor,
                    label = tr("运行环境", "Runtime"),
                    value = DshnStorageManager.formatBytes(breakdown.runtimeEnvBytes)
                )
                StorageLegendDot(
                    color = dshColor,
                    label = tr("对话与配置", "Chats & ~/.dsh"),
                    value = DshnStorageManager.formatBytes(breakdown.dshDataBytes)
                )
                StorageLegendDot(
                    color = workspaceColor,
                    label = tr("工作区文件", "Workspace"),
                    value = DshnStorageManager.formatBytes(breakdown.workspaceFilesBytes)
                )
                StorageLegendDot(
                    color = snapCacheColor,
                    label = tr("快照与缓存", "Snapshots & cache"),
                    value = DshnStorageManager.formatBytes(snapAndCacheBytes)
                )
            }
        }
    }
}

@Composable
private fun StorageLegendDot(
    color: Color,
    label: String,
    value: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label $value",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
