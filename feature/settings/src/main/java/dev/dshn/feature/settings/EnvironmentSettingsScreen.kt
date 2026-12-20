package dev.dshn.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.runtime.EnvManager
import dev.dshn.app.runtime.RuntimeLifecycleState
import dev.dshn.core.ui.BundledEnvProgressCard
import dev.dshn.core.ui.CheckRow
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.RootfsPrepGuide
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.buildEnvironmentChecks
import dev.dshn.core.ui.components.AgentDotState
import dev.dshn.core.ui.components.DshnSelfCheckItem
import dev.dshn.core.ui.components.DshnSelfCheckList
import dev.dshn.core.ui.components.DshnStatusDot
import dev.dshn.core.ui.components.SelfCheckStatus
import dev.dshn.core.ui.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EnvironmentSettingsScreen(
    vm: EnvironmentDiagnosticsViewModel,
    onBack: () -> Unit
) {
    val manifest by vm.envManifest.collectAsStateWithLifecycle()
    val bundled by vm.bundledEnvManifest.collectAsStateWithLifecycle()
    val install by vm.envInstallProgress.collectAsStateWithLifecycle()
    val checking by vm.envChecking.collectAsStateWithLifecycle()
    val runtime by vm.runtimeStatus.collectAsStateWithLifecycle()
    val snapshots by vm.snapshots.collectAsStateWithLifecycle()
    val selfTest by vm.selfTestReport.collectAsStateWithLifecycle()
    val selfTestRunning by vm.selfTestRunning.collectAsStateWithLifecycle()
    val upgrading by vm.dshUpgrading.collectAsStateWithLifecycle()
    val upgradeReport by vm.dshUpgradeReport.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        vm.onEnvironmentEntered()
    }

    var confirmUpgrade by remember { mutableStateOf(false) }
    var confirmReinstall by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf<String?>(null) }
    var showManualGuide by rememberSaveable { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    val usable = runtime.state == RuntimeLifecycleState.HEALTHY || runtime.state == RuntimeLifecycleState.DEGRADED
    val atTarget = EnvManager.isDshVersionAtTarget(manifest.dshVersion)

    SecondaryScaffold(title = tr("运行环境", "Runtime environment"), onBack = onBack) { inner ->
        SettingsList(inner) {
            if (install.inProgress) {
                item {
                    BundledEnvProgressCard(
                        stageIndex = install.stageIndex,
                        stageCount = install.stageCount,
                        stageLabelZh = install.stageLabelZh,
                        stageLabelEn = install.stageLabelEn,
                        bytesDone = install.bytesDone,
                        totalBytes = install.totalBytes,
                        fraction = install.fraction
                    )
                }
            }
            if (!install.error.isNullOrBlank() && !install.inProgress) {
                item {
                    InfoBanner(
                        title = tr("内置环境安装失败", "Bundled install failed"),
                        text = install.error.orEmpty(),
                        tone = PillTone.ERROR,
                        actionLabel = if (bundled != null) tr("重试", "Retry") else null,
                        onAction = if (bundled != null) ({ vm.installBundledEnvironment(reinstall = false) }) else null
                    )
                }
            }
            if (!manifest.rootfsReady && !install.inProgress) {
                item {
                    if (bundled != null) {
                        val b = bundled!!
                        InfoBanner(
                            title = tr("一键安装内置运行环境", "Install bundled runtime"),
                            text = tr(
                                "离线解压 Ubuntu ${b.ubuntuVersion} · Node ${b.nodeVersion} · DSH ${b.dshVersion}",
                                "Unpack offline Ubuntu ${b.ubuntuVersion} · Node ${b.nodeVersion} · DSH ${b.dshVersion}"
                            ),
                            tone = PillTone.INFO,
                            actionLabel = tr("立即安装", "Install"),
                            onAction = { vm.installBundledEnvironment(reinstall = false) }
                        )
                    } else {
                        InfoBanner(
                            title = tr("尚未检测到运行环境", "Runtime environment not found"),
                            text = tr("请按下方步骤通过电脑准备一次。", "Prepare it once with a computer below."),
                            tone = PillTone.WARNING
                        )
                    }
                }
                if (bundled == null || showManualGuide) {
                    item {
                        SettingsGroup(tr("手动准备步骤（ADB）", "Manual setup (ADB)")) {
                            Column(Modifier.padding(14.dp)) {
                                RootfsPrepGuide(
                                    targetDshVersion = EnvManager.TARGET_DSH_VERSION,
                                    requiredAllowScripts = EnvManager.REQUIRED_ALLOW_SCRIPTS,
                                    onCopy = { vm.copyToClipboard("commands", it) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                val checks = buildEnvironmentChecks(
                    rootfsReady = manifest.rootfsReady,
                    nodeVersion = manifest.nodeVersion,
                    nodeCompatible = EnvManager.isNodeVersionCompatible(manifest.nodeVersion),
                    dshVersion = manifest.dshVersion,
                    dshAtTarget = atTarget,
                    targetDshVersion = EnvManager.TARGET_DSH_VERSION,
                    assetBundleHash = manifest.assetBundleHash
                )
                SettingsGroup(tr("组件状态", "Status")) {
                    val (stateText, tone) = runtimeStateText(runtime.state)
                    val runtimeDotState = when (runtime.state) {
                        RuntimeLifecycleState.HEALTHY, RuntimeLifecycleState.DEGRADED -> AgentDotState.Ready
                        RuntimeLifecycleState.STARTING, RuntimeLifecycleState.STOPPING -> AgentDotState.Booting
                        RuntimeLifecycleState.ERROR -> AgentDotState.Error
                        RuntimeLifecycleState.STOPPED -> AgentDotState.Idle
                    }
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("运行状态", "Runtime"), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (runtime.restartCount > 0) {
                            Text(
                                tr("重启 ${runtime.restartCount} 次", "${runtime.restartCount} restarts"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        DshnStatusDot(state = runtimeDotState, dotSize = 7.dp, stateLabel = stateText)
                        Spacer(Modifier.width(6.dp))
                        StatusPill(stateText, tone, showDot = false)
                    }
                    checks.forEach { c ->
                        SettingsDivider(indent = 16.dp)
                        CheckRow(c, checking || install.inProgress)
                    }
                }
            }

            item {
                SettingsGroup(tr("环境控制", "Controls")) {
                    if (usable) {
                        SettingsRow(
                            tr("重启运行环境", "Restart runtime"),
                            icon = Icons.Rounded.RestartAlt,
                            enabled = !install.inProgress,
                            onClick = { vm.restartRuntime() },
                            showChevron = false
                        )
                        SettingsDivider()
                        SettingsRow(
                            tr("停止运行环境", "Stop runtime"),
                            icon = Icons.Rounded.Stop,
                            enabled = !install.inProgress,
                            onClick = { vm.stopRuntime() },
                            showChevron = false
                        )
                    } else {
                        SettingsRow(
                            tr("启动运行环境", "Start runtime"),
                            icon = Icons.Rounded.PlayArrow,
                            enabled = manifest.rootfsReady && !install.inProgress && runtime.state != RuntimeLifecycleState.STARTING,
                            onClick = { vm.startRuntimeAndAttach() },
                            showChevron = false
                        )
                    }
                    SettingsDivider()
                    SettingsRow(
                        tr("运行完整性自检", "Run self-test"),
                        icon = Icons.Rounded.Verified,
                        enabled = !selfTestRunning && !install.inProgress && manifest.rootfsReady,
                        trailing = { if (selfTestRunning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) },
                        onClick = { vm.runSelfTest() },
                        showChevron = false
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("重新检测组件", "Re-check components"),
                        icon = Icons.Rounded.Refresh,
                        enabled = !checking && !install.inProgress,
                        onClick = { vm.refreshEnvironment() },
                        showChevron = false
                    )
                }
            }

            selfTest?.let { report ->
                item {
                    SettingsGroup(
                        if (report.allPassed) tr("自检全部通过", "Self-test passed") else tr("自检结果", "Self-test issues")
                    ) {
                        DshnSelfCheckList(
                            items = report.checks.mapIndexed { idx, c ->
                                DshnSelfCheckItem(
                                    id = "env_selftest_${idx}_${c.name}",
                                    title = c.name,
                                    detail = c.detail,
                                    status = if (c.passed) SelfCheckStatus.Passed else SelfCheckStatus.Failed
                                )
                            },
                            multilineDetail = true
                        )
                    }
                }
            }

            upgradeReport?.let { up ->
                item {
                    InfoBanner(
                        title = tr("DSH 更新结果", "DSH update result"),
                        text = "${up.previousVersion.ifEmpty { "?" }} → ${up.installedVersion} · " +
                            (if (up.selfTestPassed) tr("自检通过", "self-test passed") else tr("自检未通过", "self-test failed")) +
                            (up.snapshotId?.takeIf { it.isNotBlank() }?.let { tr("\n更新前快照：$it", "\nPre-update snapshot: $it") } ?: ""),
                        tone = if (up.selfTestPassed) PillTone.SUCCESS else PillTone.WARNING
                    )
                }
            }

            item {
                SettingsGroup(
                    tr("维护与快照", "Maintenance & snapshots"),
                    footer = tr("重装或快照恢复均保留已保存的 API Key。", "Reinstall and snapshot restore always keep your saved API keys.")
                ) {
                    SettingsRow(
                        tr("创建环境快照", "Create snapshot"),
                        icon = Icons.Rounded.CameraAlt,
                        enabled = manifest.rootfsReady,
                        onClick = { vm.createEnvSnapshot() },
                        showChevron = false
                    )
                    for (snap in snapshots.take(6)) {
                        SettingsDivider()
                        SettingsRow(
                            title = if (snap.createdAtMs > 0) timeFmt.format(Date(snap.createdAtMs)) else snap.id,
                            subtitle = tr("${snap.sessionCount} 个对话", "${snap.sessionCount} chats") +
                                if (snap.dshVersion.isNotBlank()) " · DSH ${snap.dshVersion}" else "",
                            icon = Icons.Rounded.Restore,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            showChevron = false,
                            trailing = {
                                TextButton(onClick = { confirmRestore = snap.id }) { Text(tr("恢复", "Restore")) }
                            }
                        )
                    }
                    bundled?.let { b ->
                        SettingsDivider()
                        SettingsRow(
                            if (manifest.rootfsReady) tr("修复内置运行环境", "Repair bundled runtime")
                            else tr("安装内置运行环境", "Install bundled runtime"),
                            value = "DSH ${b.dshVersion}",
                            icon = Icons.Rounded.Storage,
                            enabled = !install.inProgress && !upgrading,
                            trailing = { if (install.inProgress) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) },
                            onClick = {
                                if (manifest.rootfsReady) confirmReinstall = true
                                else vm.installBundledEnvironment(reinstall = false)
                            },
                            showChevron = false
                        )
                    }
                    SettingsDivider()
                    SettingsRow(
                        if (atTarget) tr("通过 npm 更新/重装 DSH", "Update/reinstall DSH via npm")
                        else tr("更新 DSH", "Update DSH"),
                        value = EnvManager.TARGET_DSH_VERSION,
                        icon = Icons.Rounded.Download,
                        enabled = manifest.rootfsReady && !upgrading && !install.inProgress,
                        trailing = { if (upgrading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) },
                        onClick = { confirmUpgrade = true },
                        showChevron = false
                    )
                }
            }
        }
    }

    if (confirmReinstall) {
        ConfirmDialog(
            title = tr("修复内置运行环境？", "Repair bundled runtime?"),
            text = tr(
                "将重新离线解压内置 Ubuntu + Node.js + DSH 镜像，对话记录与 API Key 自动保留。",
                "Re-unpacks the bundled Ubuntu + Node.js + DSH image offline. Chats and API keys are preserved."
            ),
            confirmLabel = tr("开始修复", "Repair"),
            onConfirm = { vm.installBundledEnvironment(reinstall = true) },
            onDismiss = { confirmReinstall = false }
        )
    }
    if (confirmUpgrade) {
        ConfirmDialog(
            title = tr("通过 npm 更新 DSH？", "Update DSH via npm?"),
            text = tr(
                "将自动创建快照并联网安装 DSH ${EnvManager.TARGET_DSH_VERSION}，完成后自检并重启。",
                "Creates a snapshot and installs DSH ${EnvManager.TARGET_DSH_VERSION} via npm, then self-tests and restarts."
            ),
            confirmLabel = tr("开始更新", "Update"),
            onConfirm = { vm.upgradeDshToVersion() },
            onDismiss = { confirmUpgrade = false }
        )
    }
    confirmRestore?.let { id ->
        ConfirmDialog(
            title = tr("恢复该快照？", "Restore snapshot?"),
            text = tr("当前对话记录与 DSH 配置将被快照覆盖（API Key 不受影响）。", "Current chats and DSH config will be replaced by this snapshot (API keys unaffected)."),
            confirmLabel = tr("恢复", "Restore"),
            destructive = true,
            onConfirm = { vm.restoreEnvSnapshot(id) },
            onDismiss = { confirmRestore = null }
        )
    }
}
