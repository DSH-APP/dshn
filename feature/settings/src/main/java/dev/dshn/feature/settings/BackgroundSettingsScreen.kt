package dev.dshn.feature.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.bridge.RootAuthStatus
import dev.dshn.core.ui.CopyableCodeBox
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.SwitchRow
import dev.dshn.core.ui.hasNotificationPermission
import dev.dshn.core.ui.isIgnoringBatteryOptimizations
import dev.dshn.core.ui.openNotificationSettings
import dev.dshn.core.ui.rememberResumeTick
import dev.dshn.core.ui.requestIgnoreBatteryOptimizations
import dev.dshn.core.ui.tr

@Composable
fun BackgroundSettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val rootAuth by vm.rootAuthState.collectAsStateWithLifecycle()
    val tick = rememberResumeTick()
    val notifOk = remember(tick) { hasNotificationPermission(ctx) }
    val batteryOk = remember(tick) { isIgnoringBatteryOptimizations(ctx) }
    var asked by remember { mutableStateOf(false) }
    var showPhantomFix by rememberSaveable { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = true }
    val phantomCmd = "adb shell \"/system/bin/device_config put activity_manager max_phantom_processes 2147483647\""

    SecondaryScaffold(title = tr("后台运行", "Background"), onBack = onBack) { inner ->
        SettingsList(inner) {
            item {
                SettingsGroup(tr("运行策略", "Behaviour")) {
                    SwitchRow(
                        title = tr("任务进行时保持唤醒", "Stay awake during tasks"),
                        subtitle = tr("仅在回复期间持有唤醒锁", "Holds wake lock only while responding"),
                        icon = Icons.Rounded.Bolt,
                        checked = settings.wakeLockDuringTurn,
                        onCheckedChange = { v -> vm.updateSettings { it.copy(wakeLockDuringTurn = v) } }
                    )
                    SettingsDivider()
                    SwitchRow(
                        title = tr("异常退出自动重启", "Auto-restart after crashes"),
                        subtitle = tr("60 秒内最多重启 3 次", "Up to 3 restarts within 60 seconds"),
                        icon = Icons.Rounded.Autorenew,
                        checked = settings.autoRestartRuntime,
                        onCheckedChange = { v -> vm.updateSettings { it.copy(autoRestartRuntime = v) } }
                    )
                }
            }

            item {
                SettingsGroup(tr("系统权限", "System permissions")) {
                    SettingsRow(
                        title = tr("通知权限", "Notifications"),
                        subtitle = tr("后台状态与工具确认提醒", "Runtime status and approval alerts"),
                        icon = Icons.Rounded.Notifications,
                        showChevron = false,
                        trailing = {
                            if (notifOk) {
                                StatusPill(tr("已允许", "Allowed"), PillTone.SUCCESS)
                            } else {
                                FilledTonalButton(
                                    shape = DshnShape.S,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !asked) {
                                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else openNotificationSettings(ctx)
                                    }
                                ) { Text(tr("允许", "Allow"), style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = tr("电池不受限制", "Unrestricted battery"),
                        subtitle = tr("防止切后台时容器进程被回收", "Prevents background process kills"),
                        icon = Icons.Rounded.BatteryChargingFull,
                        showChevron = false,
                        trailing = {
                            if (batteryOk) {
                                StatusPill(tr("已设置", "Done"), PillTone.SUCCESS)
                            } else {
                                FilledTonalButton(
                                    shape = DshnShape.S,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    onClick = { requestIgnoreBatteryOptimizations(ctx) }
                                ) { Text(tr("设置", "Set"), style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    )
                }
            }

            item {
                SettingsGroup(tr("高级保活", "Advanced")) {
                    SettingsRow(
                        title = tr("解除幽灵进程限制", "Phantom process limit"),
                        subtitle = tr("Android 12+ 长耗时子进程防杀（可选）", "Prevents Android 12+ child-process cap kills"),
                        icon = Icons.Rounded.Terminal,
                        showChevron = false,
                        trailing = {
                            Icon(
                                if (showPhantomFix) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline
                            )
                        },
                        onClick = { showPhantomFix = !showPhantomFix }
                    )
                    AnimatedVisibility(
                        visible = showPhantomFix,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SettingsDivider(indent = 0.dp)
                            CopyableCodeBox(
                                text = phantomCmd,
                                label = tr("电脑 ADB 命令", "ADB command"),
                                onCopy = { vm.copyToClipboard("command", phantomCmd) }
                            )
                            if (rootAuth.status == RootAuthStatus.AUTHORIZED) {
                                Button(
                                    onClick = { vm.applyPhantomProcessFixViaRoot() },
                                    shape = DshnShape.S,
                                    modifier = Modifier.testTag("settings_phantom_root_fix_button")
                                ) { Text(tr("用 Root 一键解除", "Fix with Root")) }
                            }
                        }
                    }
                }
            }
        }
    }
}
