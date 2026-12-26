package dev.dshn.feature.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.dshn.app.data.AppSettings
import dev.dshn.app.data.ClipboardHelper
import dev.dshn.app.data.ContainerBackendMode
import dev.dshn.app.data.SettingsStore
import dev.dshn.app.data.StatusBannerBus
import dev.dshn.app.runtime.ContainerFileEntry
import dev.dshn.app.runtime.ContainerFileManager
import dev.dshn.app.runtime.ContainerFileSortMode
import dev.dshn.app.runtime.ContainerLauncher
import dev.dshn.app.runtime.DshnStorageManager
import dev.dshn.app.runtime.EnvManager
import dev.dshn.app.runtime.EnvManifest
import dev.dshn.app.runtime.EnvironmentCoordinator
import dev.dshn.app.runtime.RuntimeLifecycleState
import dev.dshn.app.runtime.RuntimeSessionCoordinator
import dev.dshn.app.runtime.StorageBreakdown
import dev.dshn.app.runtime.TerminalPtySession
import dev.dshn.app.security.AuditLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class StorageViewModel(
    private val settingsStore: SettingsStore,
    private val containerLauncher: ContainerLauncher,
    private val terminalPty: TerminalPtySession,
    private val envManager: EnvManager,
    private val environmentCoordinator: EnvironmentCoordinator,
    private val runtimeSessionCoordinator: RuntimeSessionCoordinator,
    private val auditLogger: AuditLogger,
    private val clipboardHelper: ClipboardHelper,
    private val statusBannerBus: StatusBannerBus,
    private val cacheDir: File
) : ViewModel() {

    private val storageManager = DshnStorageManager(envManager = envManager, cacheDir = cacheDir)
    private val fileManager = ContainerFileManager(
        rootfsDir = envManager.rootfs,
        extraWorkspaceHostDirProvider = { workspaceBindHostDir() }
    )

    val settings: StateFlow<AppSettings> = settingsStore.settings
    val envManifest: StateFlow<EnvManifest> = environmentCoordinator.envManifest

    private val _breakdown = MutableStateFlow(StorageBreakdown())
    val breakdown: StateFlow<StorageBreakdown> = _breakdown.asStateFlow()

    private val _storageLoading = MutableStateFlow(false)
    val storageLoading: StateFlow<Boolean> = _storageLoading.asStateFlow()

    private val _busyMessageZh = MutableStateFlow<String?>(null)
    val busyMessageZh: StateFlow<String?> = _busyMessageZh.asStateFlow()

    private val _busyMessageEn = MutableStateFlow<String?>(null)
    val busyMessageEn: StateFlow<String?> = _busyMessageEn.asStateFlow()

    // --- Container File Manager state ---
    private val _currentPath = MutableStateFlow(ContainerFileManager.ROOT_HOME)
    val currentPath: StateFlow<String> = _currentPath.asStateFlow()

    private val _fileEntries = MutableStateFlow<List<ContainerFileEntry>>(emptyList())
    val fileEntries: StateFlow<List<ContainerFileEntry>> = _fileEntries.asStateFlow()

    private val _fileLoading = MutableStateFlow(false)
    val fileLoading: StateFlow<Boolean> = _fileLoading.asStateFlow()

    private val _fileError = MutableStateFlow<String?>(null)
    val fileError: StateFlow<String?> = _fileError.asStateFlow()

    private val _showHidden = MutableStateFlow(false)
    val showHidden: StateFlow<Boolean> = _showHidden.asStateFlow()

    private val _sortMode = MutableStateFlow(ContainerFileSortMode.NAME)
    val sortMode: StateFlow<ContainerFileSortMode> = _sortMode.asStateFlow()

    private val _hasWorkspaceMount = MutableStateFlow(false)
    val hasWorkspaceMount: StateFlow<Boolean> = _hasWorkspaceMount.asStateFlow()

    private fun workspaceBindHostDir(): File? =
        settingsStore.current().extraWorkspaceBindHostPath?.takeIf { it.isNotBlank() }?.let { File(it) }

    private fun isRuntimeRunning(): Boolean {
        val st = runtimeSessionCoordinator.runtimeStatus.value.state
        return st == RuntimeLifecycleState.HEALTHY ||
            st == RuntimeLifecycleState.DEGRADED ||
            st == RuntimeLifecycleState.STARTING
    }

    fun refreshStorage() {
        if (_storageLoading.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _storageLoading.value = true
            try {
                val s = settingsStore.current()
                _hasWorkspaceMount.value = fileManager.hasWorkspaceMount()
                _breakdown.value = storageManager.computeBreakdown(
                    defaultCwd = s.defaultCwd,
                    extraWorkspaceHostDir = workspaceBindHostDir()
                )
            } finally {
                _storageLoading.value = false
            }
        }
    }

    fun clearTemporaryCaches() {
        if (_busyMessageZh.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在清理临时缓存…", "Clearing temporary caches…")
            try {
                val res = storageManager.clearTemporaryCaches(runtimeRunning = isRuntimeRunning())
                val sz = DshnStorageManager.formatBytes(res.freedBytes)
                statusBannerBus.showLocalized(
                    if (res.removedCount > 0) "已清理 ${res.removedCount} 项缓存（释放 $sz）" else "当前没有可清理的临时缓存",
                    if (res.removedCount > 0) "Cleared ${res.removedCount} cache items (freed $sz)" else "No temporary cache to clear"
                )
                refreshStorageInline()
            } finally {
                clearBusy()
            }
        }
    }

    fun clearPluginStaging() {
        if (_busyMessageZh.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在清理本地插件暂存…", "Clearing local plugin staging…")
            try {
                val res = storageManager.clearPluginStaging()
                val sz = DshnStorageManager.formatBytes(res.freedBytes)
                statusBannerBus.showLocalized(
                    if (res.removedCount > 0) "已清理 ${res.removedCount} 项插件暂存（释放 $sz）" else "没有可清理的插件暂存（已安装插件已受保护）",
                    if (res.removedCount > 0) "Cleared ${res.removedCount} staged plugin items (freed $sz)" else "No unreferenced plugin staging to clear"
                )
                refreshStorageInline()
            } finally {
                clearBusy()
            }
        }
    }

    fun clearUploads() {
        if (_busyMessageZh.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在清理上传目录…", "Clearing uploads folder…")
            try {
                val s = settingsStore.current()
                val res = storageManager.clearUploadsDirectory(
                    defaultCwd = s.defaultCwd,
                    extraWorkspaceHostDir = workspaceBindHostDir()
                )
                val sz = DshnStorageManager.formatBytes(res.freedBytes)
                statusBannerBus.showLocalized(
                    if (res.removedCount > 0) "已清理 uploads 中 ${res.removedCount} 个文件（释放 $sz）" else "uploads 目录为空",
                    if (res.removedCount > 0) "Cleared ${res.removedCount} uploaded files (freed $sz)" else "Uploads folder is empty"
                )
                refreshStorageInline()
            } finally {
                clearBusy()
            }
        }
    }

    fun createSnapshot() {
        if (environmentCoordinator.isInstallBusy() || _busyMessageZh.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在创建环境快照…", "Creating snapshot…")
            try {
                val res = envManager.createSnapshot("user")
                res.fold(
                    onSuccess = { snap ->
                        environmentCoordinator.refreshSnapshots()
                        statusBannerBus.showLocalized(
                            "快照已创建（包含 ${snap.sessionCount} 个对话）",
                            "Snapshot created (${snap.sessionCount} chats)"
                        )
                    },
                    onFailure = { err ->
                        statusBannerBus.showLocalized(
                            "创建快照失败：${err.message}",
                            "Snapshot failed: ${err.message}"
                        )
                    }
                )
                refreshStorageInline()
            } finally {
                clearBusy()
            }
        }
    }

    fun restoreSnapshot(snapshotId: String) {
        if (environmentCoordinator.isInstallBusy() || _busyMessageZh.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在恢复快照…", "Restoring snapshot…")
            try {
                val wasRunning = isRuntimeRunning()
                terminalPty.stop()
                runtimeSessionCoordinator.stopRuntimeAndWait()
                if (settingsStore.current().containerBackend == ContainerBackendMode.ROOT_CHROOT) {
                    containerLauncher.killChrootProcessQuietly(-1)
                    containerLauncher.fixChrootOwnershipQuietly()
                }
                val res = envManager.restoreSnapshot(snapshotId)
                res.fold(
                    onSuccess = {
                        runCatching { settingsStore.ensureContainerConfigSynced() }
                        environmentCoordinator.refreshSnapshots()
                        statusBannerBus.showLocalized(
                            "已恢复快照，正在重启运行环境…",
                            "Restored snapshot; restarting runtime…"
                        )
                        if (wasRunning) runtimeSessionCoordinator.restartRuntime()
                    },
                    onFailure = { err ->
                        statusBannerBus.showLocalized(
                            "恢复被拒绝并已回滚：${err.message}",
                            "Restore rejected/rolled back: ${err.message}"
                        )
                        if (wasRunning) runtimeSessionCoordinator.restartRuntime()
                    }
                )
                refreshStorageInline()
            } finally {
                clearBusy()
            }
        }
    }

    fun deleteSnapshot(snapshotId: String) {
        environmentCoordinator.deleteEnvSnapshot(snapshotId) {
            refreshStorage()
        }
    }

    fun pruneOldSnapshots(keepLatest: Int = 1) {
        environmentCoordinator.pruneOldSnapshots(keepLatest) {
            refreshStorage()
        }
    }

    fun exportDshBackup(context: Context, targetUri: Uri, appVersion: String) {
        if (_busyMessageZh.value != null) return
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在打包导出 ~/.dsh 备份…", "Exporting ~/.dsh backup…")
            try {
                if (settingsStore.current().containerBackend == ContainerBackendMode.ROOT_CHROOT) {
                    containerLauncher.fixChrootOwnershipQuietly()
                }
                val out = appContext.contentResolver.openOutputStream(targetUri)
                    ?: error("无法写入目标文件 / Cannot open output destination")
                val res = out.use { stream ->
                    storageManager.exportDshBackupToStream(stream, appVersion = appVersion)
                }
                res.fold(
                    onSuccess = { info ->
                        val sizeText = DshnStorageManager.formatBytes(info.compressedBytesWritten)
                        auditLogger.log(
                            "storage",
                            "dsh_backup_export",
                            "ok",
                            "Exported ~/.dsh backup (${info.meta.sessionCount} sessions, $sizeText)"
                        )
                        statusBannerBus.showLocalized(
                            "备份已导出（${info.meta.sessionCount} 个对话 · $sizeText，已自动剔除 API Key）",
                            "Backup exported (${info.meta.sessionCount} chats · $sizeText, credentials excluded)"
                        )
                    },
                    onFailure = { err ->
                        statusBannerBus.showLocalized(
                            "导出备份失败：${err.message}",
                            "Backup export failed: ${err.message}"
                        )
                    }
                )
            } catch (t: Throwable) {
                statusBannerBus.showLocalized(
                    "导出备份失败：${t.message}",
                    "Backup export failed: ${t.message}"
                )
            } finally {
                clearBusy()
            }
        }
    }

    fun importDshBackup(context: Context, sourceUri: Uri) {
        if (environmentCoordinator.isInstallBusy()) {
            environmentCoordinator.showInstallingBanner()
            return
        }
        if (_busyMessageZh.value != null) return
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在校验并导入 ~/.dsh 备份…", "Validating & importing ~/.dsh backup…")
            var wasRunning = false
            try {
                wasRunning = isRuntimeRunning()
                terminalPty.stop()
                runtimeSessionCoordinator.stopRuntimeAndWait()
                if (settingsStore.current().containerBackend == ContainerBackendMode.ROOT_CHROOT) {
                    containerLauncher.killChrootProcessQuietly(-1)
                    containerLauncher.fixChrootOwnershipQuietly()
                }
                val input = appContext.contentResolver.openInputStream(sourceUri)
                    ?: error("无法读取所选备份文件 / Unable to open selected backup")
                val res = input.use { stream ->
                    storageManager.importDshBackupFromStream(stream, createSafetySnapshot = true)
                }
                res.fold(
                    onSuccess = { info ->
                        runCatching { settingsStore.ensureContainerConfigSynced() }
                        environmentCoordinator.refreshSnapshots()
                        auditLogger.log(
                            "storage",
                            "dsh_backup_import",
                            "ok",
                            "Imported ~/.dsh backup (${info.restoredSessionCount} sessions, preSnap=${info.preImportSnapshotId})"
                        )
                        statusBannerBus.showLocalized(
                            "导入成功（${info.restoredSessionCount} 个对话，原数据已留快照，本机 API Key 已保留）",
                            "Backup imported (${info.restoredSessionCount} chats; pre-import snapshot saved, credentials preserved)"
                        )
                        if (wasRunning) {
                            runtimeSessionCoordinator.restartRuntime()
                        } else {
                            runtimeSessionCoordinator.refreshSessions()
                        }
                    },
                    onFailure = { err ->
                        statusBannerBus.showLocalized(
                            "导入备份失败：${err.message}",
                            "Backup import failed: ${err.message}"
                        )
                        if (wasRunning) runtimeSessionCoordinator.restartRuntime()
                    }
                )
                refreshStorageInline()
            } catch (t: Throwable) {
                statusBannerBus.showLocalized(
                    "导入备份失败：${t.message}",
                    "Backup import failed: ${t.message}"
                )
                if (wasRunning) runtimeSessionCoordinator.restartRuntime()
            } finally {
                clearBusy()
            }
        }
    }

    // --- Container File Manager ---

    fun openDirectory(containerPath: String) {
        val norm = ContainerFileManager.normalizeContainerPath(containerPath) ?: ContainerFileManager.ROOT_HOME
        _currentPath.value = norm
        refreshDirectory()
    }

    fun navigateUp(): Boolean {
        val parent = ContainerFileManager.parentContainerPath(_currentPath.value) ?: return false
        openDirectory(parent)
        return true
    }

    fun setShowHidden(show: Boolean) {
        if (_showHidden.value == show) return
        _showHidden.value = show
        refreshDirectory()
    }

    fun setSortMode(mode: ContainerFileSortMode) {
        if (_sortMode.value == mode) return
        _sortMode.value = mode
        refreshDirectory()
    }

    fun refreshDirectory() {
        val dir = _currentPath.value
        val hidden = _showHidden.value
        val sort = _sortMode.value
        viewModelScope.launch(Dispatchers.IO) {
            _fileLoading.value = true
            _fileError.value = null
            try {
                _hasWorkspaceMount.value = fileManager.hasWorkspaceMount()
                fileManager.listDirectory(dir, showHidden = hidden, sortMode = sort).fold(
                    onSuccess = { _fileEntries.value = it },
                    onFailure = { err ->
                        _fileEntries.value = emptyList()
                        _fileError.value = err.message ?: err.javaClass.simpleName
                    }
                )
            } finally {
                _fileLoading.value = false
            }
        }
    }

    fun createFolder(name: String) {
        val parent = _currentPath.value
        viewModelScope.launch(Dispatchers.IO) {
            fileManager.createFolder(parent, name).fold(
                onSuccess = {
                    statusBannerBus.showLocalized("已创建文件夹：$name", "Folder created: $name")
                    refreshDirectory()
                },
                onFailure = { err ->
                    statusBannerBus.showLocalized("创建失败：${err.message}", "Create folder failed: ${err.message}")
                }
            )
        }
    }

    fun renameEntry(containerPath: String, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            fileManager.renameEntry(containerPath, newName).fold(
                onSuccess = {
                    statusBannerBus.showLocalized("已重命名为：$newName", "Renamed to $newName")
                    refreshDirectory()
                },
                onFailure = { err ->
                    statusBannerBus.showLocalized("重命名失败：${err.message}", "Rename failed: ${err.message}")
                }
            )
        }
    }

    fun deleteEntry(entry: ContainerFileEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            fileManager.deleteEntry(entry.containerPath).fold(
                onSuccess = { freed ->
                    val sz = DshnStorageManager.formatBytes(freed)
                    statusBannerBus.showLocalized(
                        if (freed > 0L) "已删除「${entry.name}」（释放 $sz）" else "已删除「${entry.name}」",
                        if (freed > 0L) "Deleted ${entry.name} (freed $sz)" else "Deleted ${entry.name}"
                    )
                    refreshDirectory()
                    refreshStorageInline()
                },
                onFailure = { err ->
                    statusBannerBus.showLocalized("删除失败：${err.message}", "Delete failed: ${err.message}")
                }
            )
        }
    }

    fun importFilesToCurrentDir(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        val destDir = _currentPath.value
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在导入 ${uris.size} 个文件…", "Importing ${uris.size} file(s)…")
            try {
                var okCount = 0
                var lastErr: String? = null
                for (uri in uris) {
                    val name = resolveDisplayName(appContext, uri) ?: "file"
                    val res = runCatching {
                        val stream = appContext.contentResolver.openInputStream(uri)
                            ?: error("无法打开所选文件")
                        stream.use { fileManager.importFromStream(destDir, name, it).getOrThrow() }
                    }
                    res.fold(
                        onSuccess = { okCount++ },
                        onFailure = { lastErr = it.message }
                    )
                }
                if (okCount > 0) {
                    statusBannerBus.showLocalized(
                        if (lastErr == null) "已导入 $okCount 个文件到 $destDir" else "已导入 $okCount 个文件（部分失败：$lastErr）",
                        if (lastErr == null) "Imported $okCount file(s) to $destDir" else "Imported $okCount file(s) (error: $lastErr)"
                    )
                } else {
                    statusBannerBus.showLocalized(
                        "导入文件失败：${lastErr ?: "未知错误"}",
                        "Import failed: ${lastErr ?: "unknown error"}"
                    )
                }
                refreshDirectory()
                refreshStorageInline()
            } finally {
                clearBusy()
            }
        }
    }

    fun exportContainerFileToUri(context: Context, containerPath: String, targetUri: Uri) {
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            setBusy("正在导出文件…", "Exporting file…")
            try {
                val out = appContext.contentResolver.openOutputStream(targetUri)
                    ?: error("无法写入目标位置")
                val res = out.use { fileManager.exportToStream(containerPath, it) }
                res.fold(
                    onSuccess = { bytes ->
                        val sz = DshnStorageManager.formatBytes(bytes)
                        statusBannerBus.showLocalized("文件已保存到手机（$sz）", "File saved ($sz)")
                    },
                    onFailure = { err ->
                        statusBannerBus.showLocalized("导出失败：${err.message}", "Export failed: ${err.message}")
                    }
                )
            } catch (t: Throwable) {
                statusBannerBus.showLocalized("导出失败：${t.message}", "Export failed: ${t.message}")
            } finally {
                clearBusy()
            }
        }
    }

    fun prepareShareFile(entry: ContainerFileEntry, onReady: (File, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val shareDir = File(cacheDir, DshnStorageManager.SHARE_EXPORTS_DIR_NAME)
            val res = fileManager.stageForShare(entry.containerPath, shareDir)
            withContext(Dispatchers.Main) {
                res.fold(
                    onSuccess = { staged -> onReady(staged, entry.mimeType) },
                    onFailure = { err ->
                        statusBannerBus.showLocalized(
                            "无法分享文件：${err.message}",
                            "Cannot share file: ${err.message}"
                        )
                    }
                )
            }
        }
    }

    fun copyToClipboard(label: String, text: String) {
        clipboardHelper.copy(label, text)
    }

    fun showNotice(zh: String, en: String) {
        statusBannerBus.showLocalized(zh, en)
    }

    private fun refreshStorageInline() {
        val s = settingsStore.current()
        _hasWorkspaceMount.value = fileManager.hasWorkspaceMount()
        _breakdown.value = storageManager.computeBreakdown(
            defaultCwd = s.defaultCwd,
            extraWorkspaceHostDir = workspaceBindHostDir()
        )
    }

    private fun setBusy(zh: String, en: String) {
        _busyMessageZh.value = zh
        _busyMessageEn.value = en
    }

    private fun clearBusy() {
        _busyMessageZh.value = null
        _busyMessageEn.value = null
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    class Factory(
        private val settingsStore: SettingsStore,
        private val containerLauncher: ContainerLauncher,
        private val terminalPty: TerminalPtySession,
        private val envManager: EnvManager,
        private val environmentCoordinator: EnvironmentCoordinator,
        private val runtimeSessionCoordinator: RuntimeSessionCoordinator,
        private val auditLogger: AuditLogger,
        private val clipboardHelper: ClipboardHelper,
        private val statusBannerBus: StatusBannerBus,
        private val cacheDir: File
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(StorageViewModel::class.java))
            return StorageViewModel(
                settingsStore = settingsStore,
                containerLauncher = containerLauncher,
                terminalPty = terminalPty,
                envManager = envManager,
                environmentCoordinator = environmentCoordinator,
                runtimeSessionCoordinator = runtimeSessionCoordinator,
                auditLogger = auditLogger,
                clipboardHelper = clipboardHelper,
                statusBannerBus = statusBannerBus,
                cacheDir = cacheDir
            ) as T
        }
    }
}
