package dev.dshn.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.data.AppLocaleMode
import dev.dshn.app.data.AppThemeMode
import dev.dshn.app.runtime.RuntimeLifecycleState
import dev.dshn.core.ui.BrandMark
import dev.dshn.core.ui.ChoiceDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.SwitchRow
import dev.dshn.core.ui.ThemeQuickToggleButton
import dev.dshn.core.ui.appVersionName
import dev.dshn.core.ui.components.AgentDotState
import dev.dshn.core.ui.components.DshnStatusDot
import dev.dshn.core.ui.motion.rememberSystemAnimationsEnabled
import dev.dshn.core.ui.tierLabel
import dev.dshn.core.ui.tr

@Composable
internal fun SettingsList(inner: PaddingValues, content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(inner),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        content = content
    )
}

@Composable
internal fun runtimeStateText(state: RuntimeLifecycleState): Pair<String, PillTone> = when (state) {
    RuntimeLifecycleState.HEALTHY -> tr("运行中", "Running") to PillTone.SUCCESS
    RuntimeLifecycleState.STARTING -> tr("正在启动", "Starting") to PillTone.WARNING
    RuntimeLifecycleState.DEGRADED -> tr("运行不稳定", "Degraded") to PillTone.WARNING
    RuntimeLifecycleState.STOPPING -> tr("正在停止", "Stopping") to PillTone.NEUTRAL
    RuntimeLifecycleState.STOPPED -> tr("未启动", "Stopped") to PillTone.NEUTRAL
    RuntimeLifecycleState.ERROR -> tr("出错", "Error") to PillTone.ERROR
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsHomeScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
    onOpenModel: () -> Unit,
    onOpenPermission: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenDeviceBridge: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBackground: () -> Unit,
    onOpenEnvironment: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onReopenSetup: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hasApiKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val hasDeepSeekAccount by vm.hasDeepSeekAccount.collectAsStateWithLifecycle()
    val hasThirdParty by vm.hasConfiguredThirdPartyProvider.collectAsStateWithLifecycle()
    val hasAnyCredential by vm.hasAnyModelCredential.collectAsStateWithLifecycle()
    val manifest by vm.envManifest.collectAsStateWithLifecycle()
    val envInstall by vm.envInstallProgress.collectAsStateWithLifecycle()
    val runtime by vm.runtimeStatus.collectAsStateWithLifecycle()
    var showTheme by remember { mutableStateOf(false) }
    var showLang by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.onSettingsHomeEntered()
    }

    val themeName = when (settings.themeMode) {
        AppThemeMode.LIGHT -> tr("浅色", "Light")
        AppThemeMode.DARK -> tr("深色", "Dark")
        AppThemeMode.SYSTEM -> tr("跟随系统", "System")
    }
    val langName = when (settings.localeMode) {
        AppLocaleMode.ZH -> "简体中文"
        AppLocaleMode.EN -> "English"
        AppLocaleMode.SYSTEM -> tr("跟随系统", "System")
    }
    val versionText = remember(ctx) { "v${appVersionName(ctx)}" }

    SecondaryScaffold(
        title = tr("设置", "Settings"),
        onBack = onBack,
        actions = {
            ThemeQuickToggleButton(
                onToggle = { currentlyDark ->
                    vm.setThemeMode(if (currentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
                }
            )
        }
    ) { inner ->
        SettingsList(inner) {
            item {
                val semantic = LocalDshnColors.current
                val cs = MaterialTheme.colorScheme
                Surface(
                    shape = DshnShape.L,
                    color = semantic.heroBg,
                    border = BorderStroke(1.dp, cs.primary.copy(alpha = if (semantic.isDark) 0.24f else 0.14f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BrandMark(size = 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("DSHN", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    buildString {
                                        append(versionText)
                                        if (manifest.dshVersion.isNotBlank()) append(" · DSH ").append(manifest.dshVersion)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val credPillLabel = when {
                                hasDeepSeekAccount && hasApiKey -> tr("官方账号 + Key", "Account + Key")
                                hasDeepSeekAccount -> tr("官方账号已登录", "Signed in")
                                hasApiKey -> tr("官方 Key 已设置", "API key set")
                                hasThirdParty -> tr("第三方接口就绪", "3rd-party ready")
                                else -> tr("未配置凭证", "No model key")
                            }
                            StatusPill(
                                credPillLabel,
                                if (hasAnyCredential) PillTone.SUCCESS else PillTone.WARNING,
                                showDot = true
                            )
                            val runtimeUp = runtime.state == RuntimeLifecycleState.HEALTHY || runtime.state == RuntimeLifecycleState.DEGRADED
                            val (rt, tone) = when {
                                envInstall.inProgress -> tr("初始化 ${(envInstall.fraction * 100).toInt()}%", "Unpacking ${(envInstall.fraction * 100).toInt()}%") to PillTone.INFO
                                !manifest.rootfsReady && !runtimeUp -> tr("环境未就绪", "Env not ready") to PillTone.WARNING
                                else -> runtimeStateText(runtime.state)
                            }
                            val runtimeDotState = when {
                                envInstall.inProgress -> AgentDotState.Booting
                                !manifest.rootfsReady && !runtimeUp -> AgentDotState.Idle
                                runtime.state == RuntimeLifecycleState.HEALTHY || runtime.state == RuntimeLifecycleState.DEGRADED -> AgentDotState.Ready
                                runtime.state == RuntimeLifecycleState.STARTING || runtime.state == RuntimeLifecycleState.STOPPING -> AgentDotState.Booting
                                runtime.state == RuntimeLifecycleState.ERROR -> AgentDotState.Error
                                else -> AgentDotState.Idle
                            }
                            val (rtBg, rtFg) = when (tone) {
                                PillTone.SUCCESS -> semantic.successContainer to semantic.onSuccessContainer
                                PillTone.INFO -> cs.primaryContainer to cs.onPrimaryContainer
                                PillTone.WARNING -> semantic.warningContainer to semantic.onWarningContainer
                                PillTone.ERROR -> cs.errorContainer to cs.onErrorContainer
                                PillTone.NEUTRAL -> cs.surfaceVariant to cs.onSurfaceVariant
                            }
                            Surface(color = rtBg, shape = DshnShape.Full) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    DshnStatusDot(state = runtimeDotState, dotSize = 7.dp, stateLabel = rt)
                                    Text(
                                        text = rt,
                                        color = rtFg,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                val systemAnimationsOn = rememberSystemAnimationsEnabled()
                SettingsGroup(
                    tr("外观与交互", "Display & motion"),
                    footer = if (!systemAnimationsOn) {
                        tr("系统已开启「移除动画」，当前全局按减少动效显示。", "System animations are off; reduced motion is active.")
                    } else null
                ) {
                    SettingsRow(
                        tr("外观", "Appearance"),
                        icon = Icons.Rounded.Palette,
                        value = themeName,
                        onClick = { showTheme = true }
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("语言", "Language"),
                        icon = Icons.Rounded.Language,
                        value = langName,
                        onClick = { showLang = true }
                    )
                    SettingsDivider()
                    SwitchRow(
                        title = tr("减少动效", "Reduce motion"),
                        subtitle = tr("关闭循环光效与弹性形变", "Disable decorative loops and spring morphs"),
                        icon = Icons.Rounded.MotionPhotosOff,
                        checked = settings.reduceMotion,
                        onCheckedChange = { vm.setReduceMotion(it) }
                    )
                }
            }

            item {
                val modelSummary = when {
                    hasDeepSeekAccount && hasApiKey -> tr("账号 + Key", "Account + Key")
                    hasDeepSeekAccount -> tr("官方账号", "Account")
                    hasApiKey -> tr("官方 Key", "Official key")
                    hasThirdParty -> tr("第三方接口", "3rd-party")
                    else -> tr("未配置", "Not set")
                }
                val thirdPartyCount = settings.thirdPartyProviders.size
                SettingsGroup(tr("智能体", "Agent")) {
                    SettingsRow(
                        tr("模型与 API Key", "Model & API key"),
                        icon = Icons.Rounded.Key,
                        value = if (thirdPartyCount > 0) "$modelSummary · +$thirdPartyCount" else modelSummary,
                        onClick = onOpenModel
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("执行权限与工作目录", "Permissions & workspace"),
                        icon = Icons.Rounded.Security,
                        value = tierLabel(settings.permissionMode),
                        onClick = onOpenPermission
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("插件管理", "Plugins"),
                        icon = Icons.Rounded.Extension,
                        onClick = onOpenPlugins
                    )
                }
            }

            item {
                SettingsGroup(tr("设备与系统", "Device & system")) {
                    SettingsRow(
                        tr("设备桥与 Root", "Device bridge & Root"),
                        icon = Icons.Rounded.DeveloperBoard,
                        value = if (settings.bridgeEnabled) tr("已开启", "On") else tr("已关闭", "Off"),
                        onClick = onOpenDeviceBridge
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("容器终端", "Terminal"),
                        icon = Icons.Rounded.Terminal,
                        onClick = onOpenTerminal
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("后台运行", "Background"),
                        icon = Icons.Rounded.BatteryChargingFull,
                        onClick = onOpenBackground
                    )
                }
            }

            item {
                SettingsGroup(tr("环境与关于", "Runtime & about")) {
                    SettingsRow(
                        tr("运行环境", "Runtime environment"),
                        icon = Icons.Rounded.Storage,
                        value = if (manifest.rootfsReady) {
                            manifest.dshVersion.takeIf { it.isNotBlank() }?.let { "DSH $it" } ?: tr("已就绪", "Ready")
                        } else {
                            tr("未就绪", "Not ready")
                        },
                        onClick = onOpenEnvironment
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("日志与诊断", "Logs & diagnostics"),
                        icon = Icons.Rounded.BugReport,
                        onClick = onOpenDiagnostics
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("重新运行设置向导", "Run setup wizard"),
                        icon = Icons.Rounded.RocketLaunch,
                        onClick = onReopenSetup
                    )
                    SettingsDivider()
                    SettingsRow(
                        tr("关于 DSHN", "About DSHN"),
                        icon = Icons.Rounded.Info,
                        value = versionText,
                        onClick = onOpenAbout
                    )
                }
            }
        }
    }

    if (showTheme) {
        ChoiceDialog(
            title = tr("外观", "Appearance"),
            options = listOf(
                AppThemeMode.LIGHT to tr("浅色", "Light"),
                AppThemeMode.DARK to tr("深色", "Dark"),
                AppThemeMode.SYSTEM to tr("跟随系统", "System")
            ),
            selected = settings.themeMode,
            onSelect = { vm.setThemeMode(it) },
            onDismiss = { showTheme = false }
        )
    }
    if (showLang) {
        ChoiceDialog(
            title = tr("语言", "Language"),
            options = listOf(
                AppLocaleMode.SYSTEM to tr("跟随系统", "System"),
                AppLocaleMode.ZH to "简体中文",
                AppLocaleMode.EN to "English"
            ),
            selected = settings.localeMode,
            onSelect = { vm.setLocaleMode(it) },
            onDismiss = { showLang = false }
        )
    }
}
