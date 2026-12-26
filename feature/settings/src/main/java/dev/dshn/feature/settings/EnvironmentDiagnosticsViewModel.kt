package dev.dshn.feature.settings

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.dshn.app.bridge.DshnAccessibilityService
import dev.dshn.app.bridge.RootAuthManager
import dev.dshn.app.data.AppSettings
import dev.dshn.app.data.ClipboardHelper
import dev.dshn.app.data.ContainerBackendMode
import dev.dshn.app.data.SettingsStore
import dev.dshn.app.data.StatusBannerBus
import dev.dshn.app.runtime.BundledEnvManifest
import dev.dshn.app.runtime.ContainerLauncher
import dev.dshn.app.runtime.DshUpgradeReport
import dev.dshn.app.runtime.EnvInstallProgress
import dev.dshn.app.runtime.EnvManager
import dev.dshn.app.runtime.EnvManifest
import dev.dshn.app.runtime.EnvSnapshotInfo
import dev.dshn.app.runtime.EnvironmentCoordinator
import dev.dshn.app.runtime.RootChrootSupport
import dev.dshn.app.runtime.RuntimeSessionCoordinator
import dev.dshn.app.runtime.RuntimeUiStatus
import dev.dshn.app.runtime.SelfTestReport
import dev.dshn.app.runtime.TerminalPtySession
import dev.dshn.app.security.AuditLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File

class EnvironmentDiagnosticsViewModel(
    private val settingsStore: SettingsStore,
    private val containerLauncher: ContainerLauncher,
    private val terminalPty: TerminalPtySession,
    private val envManager: EnvManager,
    private val environmentCoordinator: EnvironmentCoordinator,
    private val runtimeSessionCoordinator: RuntimeSessionCoordinator,
    private val rootAuthManager: RootAuthManager,
    private val auditLogger: AuditLogger,
    private val clipboardHelper: ClipboardHelper,
    private val statusBannerBus: StatusBannerBus,
    private val cacheDir: File
) : ViewModel() {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val settings: StateFlow<AppSettings> = settingsStore.settings
    private val _chrootSwitching = MutableStateFlow(false)
    val chrootSwitching: StateFlow<Boolean> = _chrootSwitching.asStateFlow()
    private val _chrootProbe = MutableStateFlow<RootChrootSupport.ChrootProbeResult?>(null)
    val chrootProbe: StateFlow<RootChrootSupport.ChrootProbeResult?> = _chrootProbe.asStateFlow()
    private val _suDetected = MutableStateFlow(false)
    val suDetected: StateFlow<Boolean> = _suDetected.asStateFlow()

    val envManifest: StateFlow<EnvManifest> = environmentCoordinator.envManifest
    val bundledEnvManifest: StateFlow<BundledEnvManifest?> = environmentCoordinator.bundledEnvManifest
    val envInstallProgress: StateFlow<EnvInstallProgress> = environmentCoordinator.envInstallProgress
    val envChecking: StateFlow<Boolean> = environmentCoordinator.envChecking
    val runtimeStatus: StateFlow<RuntimeUiStatus> = runtimeSessionCoordinator.runtimeStatus
    val snapshots: StateFlow<List<EnvSnapshotInfo>> = environmentCoordinator.snapshots
    val selfTestReport: StateFlow<SelfTestReport?> = environmentCoordinator.selfTestReport
    val selfTestRunning: StateFlow<Boolean> = environmentCoordinator.selfTestRunning
    val dshUpgrading: StateFlow<Boolean> = environmentCoordinator.dshUpgrading
    val dshUpgradeReport: StateFlow<DshUpgradeReport?> = environmentCoordinator.dshUpgradeReport
    val runtimeLogs: StateFlow<List<String>> = runtimeSessionCoordinator.runtimeLogs

    fun onEnvironmentEntered() {
        _suDetected.value = containerLauncher.detectSuBinary() != null && containerLauncher.detectChrootCommand() != null
        environmentCoordinator.refreshSnapshots()
        environmentCoordinator.refreshEnvironment()
    }

    fun selectContainerBackend(mode: ContainerBackendMode) {
        if (_chrootSwitching.value) return
        val current = settingsStore.current().containerBackend
        if (current == mode && mode != ContainerBackendMode.ROOT_CHROOT) return

        viewModelScope.launch(Dispatchers.IO) {
            _chrootSwitching.value = true
            try {
                if (mode == ContainerBackendMode.ROOT_CHROOT) {
                    val probe = containerLauncher.verifyRootChroot(unmountAfter = false)
                    _chrootProbe.value = probe
                    if (!probe.ok) {
                        statusBannerBus.showLocalized(
                            "无法启用 Root chroot：${probe.error ?: "授权或挂载失败"}",
                            "Cannot enable Root chroot: ${probe.error ?: "auth or mount failed"}"
                        )
                        return@launch
                    }
                    runCatching { rootAuthManager.probeEnvironment(settingsStore.current().customSuBinaryPath) }
                    terminalPty.stop()
                    runtimeSessionCoordinator.stopRuntimeAndWait()
                    settingsStore.update { it.copy(containerBackend = ContainerBackendMode.ROOT_CHROOT) }
                    auditLogger.log(
                        "root",
                        "container_backend",
                        "switched",
                        "Switched container backend to root-chroot",
                        "uid=${probe.uidOutput}; seccomp=${probe.seccompMode}; node=${probe.nodeVersion}"
                    )
                    runtimeSessionCoordinator.restartRuntime()
                    statusBannerBus.showLocalized(
                        "已切换至 Root chroot 模式（Seccomp=${probe.seccompMode.ifBlank { "?" }}），正在重启运行环境",
                        "Switched to Root chroot mode; restarting runtime"
                    )
                } else {
                    terminalPty.stop()
                    runtimeSessionCoordinator.stopRuntimeAndWait()
                    containerLauncher.killChrootProcessQuietly(-1)
                    containerLauncher.unmountChrootQuietly()
                    containerLauncher.fixChrootOwnershipQuietly()
                    _chrootProbe.value = null
                    settingsStore.update { it.copy(containerBackend = ContainerBackendMode.BXROOT) }
                    auditLogger.log("root", "container_backend", "switched", "Switched container backend to bxroot")
                    runtimeSessionCoordinator.restartRuntime()
                    statusBannerBus.showLocalized(
                        "已切换回 bxroot（默认免 Root），正在重启运行环境",
                        "Switched back to bxroot; restarting runtime"
                    )
                }
            } finally {
                _suDetected.value = containerLauncher.detectSuBinary() != null && containerLauncher.detectChrootCommand() != null
                _chrootSwitching.value = false
            }
        }
    }

    fun probeRootChrootNow() {
        if (_chrootSwitching.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _chrootSwitching.value = true
            try {
                val keepMounts = settingsStore.current().containerBackend == ContainerBackendMode.ROOT_CHROOT
                val probe = containerLauncher.verifyRootChroot(unmountAfter = !keepMounts)
                _chrootProbe.value = probe
                _suDetected.value = containerLauncher.detectSuBinary() != null && containerLauncher.detectChrootCommand() != null
                statusBannerBus.showLocalized(
                    if (probe.ok) {
                        "Root chroot 检测通过：${probe.uidOutput} · Seccomp=${probe.seccompMode.ifBlank { "?" }} · Node ${probe.nodeVersion}"
                    } else {
                        "Root chroot 检测失败：${probe.error ?: "未知错误"}"
                    },
                    if (probe.ok) {
                        "Root chroot verified: ${probe.uidOutput} (seccomp=${probe.seccompMode})"
                    } else {
                        "Root chroot check failed: ${probe.error ?: "unknown error"}"
                    }
                )
            } finally {
                _chrootSwitching.value = false
            }
        }
    }

    fun onDiagnosticsEntered() {
        runtimeSessionCoordinator.refreshLogsAndStatus()
    }

    fun startRuntimeAndAttach() {
        runtimeSessionCoordinator.startRuntimeAndAttach()
    }

    fun restartRuntime() {
        runtimeSessionCoordinator.restartRuntime()
    }

    fun stopRuntime() {
        runtimeSessionCoordinator.stopRuntime()
    }

    fun installBundledEnvironment(reinstall: Boolean) {
        environmentCoordinator.installBundledEnvironment(reinstall = reinstall)
    }

    fun refreshEnvironment() {
        environmentCoordinator.refreshEnvironment()
    }

    fun runSelfTest() {
        environmentCoordinator.runSelfTest()
    }

    fun upgradeDshToVersion(targetVersion: String = EnvManager.TARGET_DSH_VERSION) {
        environmentCoordinator.upgradeDshToVersion(targetVersion)
    }

    fun createEnvSnapshot() {
        environmentCoordinator.createEnvSnapshot()
    }

    fun restoreEnvSnapshot(snapshotId: String) {
        environmentCoordinator.restoreEnvSnapshot(snapshotId)
    }

    fun deleteEnvSnapshot(snapshotId: String) {
        environmentCoordinator.deleteEnvSnapshot(snapshotId)
    }

    fun refreshLogsAndStatus() {
        runtimeSessionCoordinator.refreshLogsAndStatus()
    }

    fun clearRuntimeLogs() {
        runtimeSessionCoordinator.clearRuntimeLogs()
    }

    fun copyToClipboard(label: String, text: String) {
        clipboardHelper.copy(label, text)
    }

    fun exportSanitizedDiagnosticsToClipboard() {
        viewModelScope.launch(Dispatchers.IO) {
            val statusSnap = runtimeSessionCoordinator.getStatusSnapshot()
            val logs = runtimeSessionCoordinator.getRecentLogs(100)
                .map { it.replace(Regex("""sk-[A-Za-z0-9_-]{12,}"""), "[REDACTED]") }
            val audit = auditLogger.readRecent(50)
            val s = settingsStore.current()
            val diag = buildJsonObject {
                put("exportedAtMs", System.currentTimeMillis())
                put("androidRelease", Build.VERSION.RELEASE)
                put("sdkInt", Build.VERSION.SDK_INT)
                put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
                put("hasApiKey", settingsStore.hasApiKey.value)
                put("permissionTier", s.permissionMode.envValue)
                put("containerBackend", s.containerBackend.envValue)
                put("bridgeEnabled", s.bridgeEnabled)
                put("allowAccessibilityRead", s.allowAccessibilityRead)
                put("allowAccessibilityControl", s.allowAccessibilityControl)
                put("allowAdbBridge", s.allowAdbBridge)
                put("allowRootBridge", s.allowRootBridge)
                put("rootPolicyMode", s.rootPolicyMode.name)
                put("rootStatus", rootAuthManager.state.value.status.name)
                put("rootSuDetected", rootAuthManager.state.value.suBinaryPath != null)
                put("rootManagerHint", rootAuthManager.state.value.suManagerHint)
                put("targetDshVersion", EnvManager.TARGET_DSH_VERSION)
                put("requirePerCallConfirmation", s.requirePerCallConfirmation)
                put("accessibilityConnected", DshnAccessibilityService.connected.value)
                put("manifest", json.parseToJsonElement(json.encodeToString(envManager.loadManifest())))
                if (statusSnap != null) {
                    put("runtimeStatus", json.parseToJsonElement(json.encodeToString(statusSnap)))
                }
                put("recentAuditCount", audit.size)
                putJsonArray("recentLogs") { logs.forEach { add(JsonPrimitive(it)) } }
            }.toString()

            val outFile = File(cacheDir, "dshn-diagnostics-latest.json")
            outFile.writeText(diag, Charsets.UTF_8)

            withContext(Dispatchers.Main) {
                clipboardHelper.copy("DSHN Diagnostics", diag, announce = false)
                statusBannerBus.showLocalized(
                    "脱敏诊断信息已复制到剪贴板",
                    "Sanitized diagnostics copied to clipboard"
                )
            }
        }
    }

    class Factory(
        private val settingsStore: SettingsStore,
        private val containerLauncher: ContainerLauncher,
        private val terminalPty: TerminalPtySession,
        private val envManager: EnvManager,
        private val environmentCoordinator: EnvironmentCoordinator,
        private val runtimeSessionCoordinator: RuntimeSessionCoordinator,
        private val rootAuthManager: RootAuthManager,
        private val auditLogger: AuditLogger,
        private val clipboardHelper: ClipboardHelper,
        private val statusBannerBus: StatusBannerBus,
        private val cacheDir: File
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(EnvironmentDiagnosticsViewModel::class.java))
            return EnvironmentDiagnosticsViewModel(
                settingsStore = settingsStore,
                containerLauncher = containerLauncher,
                terminalPty = terminalPty,
                envManager = envManager,
                environmentCoordinator = environmentCoordinator,
                runtimeSessionCoordinator = runtimeSessionCoordinator,
                rootAuthManager = rootAuthManager,
                auditLogger = auditLogger,
                clipboardHelper = clipboardHelper,
                statusBannerBus = statusBannerBus,
                cacheDir = cacheDir
            ) as T
        }
    }
}
