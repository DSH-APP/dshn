package dev.dshn.feature.bridge

import android.Manifest
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.ScreenSearchDesktop
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.bridge.AdbPairingStage
import dev.dshn.app.bridge.RootAuthStatus
import dev.dshn.app.bridge.WirelessAdbClient
import dev.dshn.app.data.VirtualDisplayResolutionPreset
import dev.dshn.app.security.RootPolicyMode
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.SwitchRow
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnPairingCodeField
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.components.PairingCodeState
import dev.dshn.core.ui.hasNotificationPermission
import dev.dshn.core.ui.openAccessibilitySettings
import dev.dshn.core.ui.openAppDetails
import dev.dshn.core.ui.openDeveloperOptions
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceBridgeScreen(
    vm: DeviceBridgeViewModel,
    onBack: () -> Unit,
    onOpenLab: () -> Unit
) {
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val accConnected by vm.accessibilityConnected.collectAsStateWithLifecycle()
    val endpoints by vm.discoveredAdbEndpoints.collectAsStateWithLifecycle()
    val scanning by vm.adbScanning.collectAsStateWithLifecycle()
    val pairing by vm.adbPairingState.collectAsStateWithLifecycle()
    val probe by vm.adbProbeState.collectAsStateWithLifecycle()
    val rootAuth by vm.rootAuthState.collectAsStateWithLifecycle()
    val rootAuthorizing by vm.rootAuthorizing.collectAsStateWithLifecycle()
    val vdState by vm.virtualDisplayState.collectAsStateWithLifecycle()
    val vdFrame by vm.virtualDisplayFrame.collectAsStateWithLifecycle()
    val bridgeSessionApprovals by vm.bridgeSessionApprovals.collectAsStateWithLifecycle()
    val audit by vm.auditEntries.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        vm.onEntered()
    }
    LaunchedEffect(vdState.active) {
        while (vdState.active) {
            vm.pollVirtualDisplayFrameOnce()
            delay(450)
        }
    }

    var confirmDisableConfirm by remember { mutableStateOf(false) }
    var confirmCustomRoot by remember { mutableStateOf(false) }
    var confirmClearAudit by remember { mutableStateOf(false) }
    var endpointDraft by remember(settings.lastAdbEndpoint) { mutableStateOf(settings.lastAdbEndpoint ?: "127.0.0.1:5555") }
    var pairingEndpointDraft by remember { mutableStateOf("") }
    var pairingCodeDraft by remember { mutableStateOf("") }
    var showManualPairing by rememberSaveable { mutableStateOf(false) }
    var showRootAdvanced by rememberSaveable { mutableStateOf(false) }
    var suDraft by remember(settings.customSuBinaryPath) { mutableStateOf(settings.customSuBinaryPath.orEmpty()) }
    var vdPkgDraft by remember { mutableStateOf("com.android.settings") }
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.startAdbPairingNotificationListener(ctx)
        }
    }

    LaunchedEffect(pairing.pairingHost, pairing.pairingPort) {
        val host = pairing.pairingHost
        if (!host.isNullOrBlank() && pairing.pairingPort in 1..65535) {
            pairingEndpointDraft = "$host:${pairing.pairingPort}"
        }
    }
    LaunchedEffect(pairing.connectedEndpoint) {
        val ep = pairing.connectedEndpoint
        if (!ep.isNullOrBlank()) {
            endpointDraft = ep
        }
    }

    val master = settings.bridgeEnabled
    val anyOn = master || settings.allowAccessibilityRead || settings.allowAccessibilityControl ||
        settings.allowAdbBridge || settings.allowRootBridge || settings.allowVirtualDisplay
    val rootAuthorized = rootAuth.status == RootAuthStatus.AUTHORIZED
    val vdSupported = Build.VERSION.SDK_INT >= 34

    SecondaryScaffold(
        title = tr("设备桥与 Root", "Device bridge & Root"),
        subtitle = tr("按需开启能力 · 敏感调用需确认并审计", "Off by default · risky calls require approval & audit"),
        onBack = onBack,
        actions = {
            TextButton(
                onClick = onOpenLab,
                modifier = Modifier.testTag("bridge_open_lab_action")
            ) { Text(tr("调试台", "Lab")) }
        }
    ) { inner ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (bridgeSessionApprovals.hasAnyGrant) {
                item(key = "session_grants") {
                    val summaryText = if (bridgeSessionApprovals.trustAllNonMandatory) {
                        tr("本次运行已记住常规设备操作免确认（高危 Root 仍需确认）", "Standard device actions remembered for this session")
                    } else {
                        val groups = bridgeSessionApprovals.trustedGroups
                            .map { bridgeCapabilityGroupLabel(it) }
                            .joinToString("、")
                        tr("本次免确认：$groups", "Remembered: $groups")
                    }
                    InfoBanner(
                        text = summaryText,
                        tone = PillTone.SUCCESS,
                        actionLabel = tr("重置", "Reset"),
                        onAction = { vm.clearBridgeSessionApprovals() }
                    )
                }
            }

            // 1. Capabilities Card (Sub-switches expand cleanly when master is enabled)
            item(key = "capabilities") {
                SettingsGroup(
                    tr("能力开关", "Capabilities"),
                    footer = if (!master) {
                        tr("开启总开关后，可分别配置屏幕无障碍、无线 ADB、虚拟屏或 Root 权限。", "Turn on the master switch to configure Accessibility, Wireless ADB, Virtual Display, or Root.")
                    } else null
                ) {
                    SwitchRow(
                        title = tr("启用设备桥", "Enable device bridge"),
                        subtitle = tr("关闭时自动停用全部子能力", "Master switch; turning off disables all sub-capabilities"),
                        icon = Icons.Rounded.PowerSettingsNew,
                        checked = master,
                        onCheckedChange = { v -> vm.setBridgeEnabled(v) }
                    )
                    AnimatedVisibility(
                        visible = master,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            SettingsDivider()
                            SwitchRow(
                                title = tr("读取屏幕与传感器", "Read screen & sensors"),
                                subtitle = tr("界面节点、截图与设备状态", "UI tree, screenshots, device state"),
                                icon = Icons.Rounded.ScreenSearchDesktop,
                                checked = settings.allowAccessibilityRead,
                                onCheckedChange = { v -> vm.updateSettings { it.copy(allowAccessibilityRead = v) } }
                            )
                            SettingsDivider()
                            SwitchRow(
                                title = tr("操控屏幕", "Control screen"),
                                subtitle = tr("点按、滑动、输入与系统导航", "Tap, swipe, type, back/home"),
                                icon = Icons.Rounded.TouchApp,
                                checked = settings.allowAccessibilityControl,
                                onCheckedChange = { v -> vm.updateSettings { it.copy(allowAccessibilityControl = v) } }
                            )
                            SettingsDivider()
                            SwitchRow(
                                title = tr("无线 ADB 命令", "Wireless ADB"),
                                subtitle = tr("常规命令放行，高危黑名单拦截", "Standard commands allowed; high-risk denylist"),
                                icon = Icons.Rounded.Cable,
                                checked = settings.allowAdbBridge,
                                onCheckedChange = { v -> vm.updateSettings { it.copy(allowAdbBridge = v) } }
                            )
                            SettingsDivider()
                            SwitchRow(
                                title = tr("Root 命令", "Root commands"),
                                subtitle = if (rootAuthorized) tr("已获 su 授权", "su authorized") else tr("开启后在下方申请授权", "Authorize su below"),
                                icon = Icons.Rounded.AdminPanelSettings,
                                iconTint = MaterialTheme.colorScheme.error,
                                checked = settings.allowRootBridge,
                                onCheckedChange = { v -> vm.updateSettings { it.copy(allowRootBridge = v) } }
                            )
                            if (vdSupported) {
                                SettingsDivider()
                                SwitchRow(
                                    title = tr("后台虚拟屏", "Background virtual display"),
                                    subtitle = tr("独立离屏运行（需 ADB 或 Root）", "Off-screen app control via ADB or Root"),
                                    icon = Icons.Rounded.ScreenSearchDesktop,
                                    checked = settings.allowVirtualDisplay,
                                    onCheckedChange = { v ->
                                        vm.updateSettings { it.copy(allowVirtualDisplay = v) }
                                        if (!v && vdState.active) vm.closeVirtualDisplay()
                                    }
                                )
                            }
                            SettingsDivider()
                            SwitchRow(
                                title = tr("高危操作逐次确认", "Confirm risky actions"),
                                subtitle = tr("建议始终保持开启", "Recommended"),
                                icon = Icons.Rounded.Shield,
                                checked = settings.requirePerCallConfirmation,
                                onCheckedChange = { v ->
                                    if (!v) confirmDisableConfirm = true
                                    else vm.updateSettings { it.copy(requirePerCallConfirmation = true) }
                                }
                            )
                        }
                    }
                }
                if (anyOn) {
                    OutlinedButton(
                        onClick = { vm.lockAllDeviceBridgeSwitches() },
                        shape = DshnShape.M,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .testTag("bridge_lock_all_button")
                    ) { Text(tr("一键全部关闭并撤销 Root", "Turn everything off & revoke Root")) }
                }
            }

            // 2. Accessibility (only shown when Read or Control is enabled, or service is connected)
            if (master && (settings.allowAccessibilityRead || settings.allowAccessibilityControl || accConnected)) {
                item(key = "accessibility") {
                    SettingsGroup(
                        tr("无障碍服务", "Accessibility"),
                        footer = if (!accConnected) {
                            tr("Android 13+ 侧载安装需先在「应用信息 › 右上角菜单」允许受限设置。", "On Android 13+, allow restricted settings in App info first.")
                        } else null
                    ) {
                        SettingsRow(
                            title = "DSHN Device Bridge",
                            subtitle = if (accConnected) tr("无障碍服务已连接", "Service active") else tr("尚未开启系统无障碍服务", "Enable in system Accessibility"),
                            icon = Icons.Rounded.TouchApp,
                            showChevron = false,
                            trailing = {
                                StatusPill(
                                    if (accConnected) tr("已连接", "Connected") else tr("未连接", "Off"),
                                    if (accConnected) PillTone.SUCCESS else PillTone.WARNING,
                                    showDot = true
                                )
                            }
                        )
                        Row(
                            Modifier.padding(start = 52.dp, end = 14.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { openAccessibilitySettings(ctx) },
                                shape = DshnShape.S,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text(tr("无障碍设置", "Accessibility"), style = MaterialTheme.typography.labelMedium) }
                            if (!accConnected) {
                                OutlinedButton(
                                    onClick = { openAppDetails(ctx) },
                                    shape = DshnShape.S,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text(tr("应用信息", "App info"), style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    }
                }
            }

            // 3. Wireless ADB (only shown when ADB or Virtual Display is enabled)
            if (master && (settings.allowAdbBridge || settings.allowVirtualDisplay)) {
                item(key = "wireless_adb") {
                    val pairingEndpoints = endpoints.filter { it.serviceType == WirelessAdbClient.SERVICE_PAIRING }
                    val connectEndpoints = endpoints.filter { it.serviceType != WirelessAdbClient.SERVICE_PAIRING }
                    val pairingBusy = pairing.stage == AdbPairingStage.PAIRING || pairing.stage == AdbPairingStage.CONNECTING
                    val pairingTone = when (pairing.stage) {
                        AdbPairingStage.PAIRED_AND_CONNECTED -> PillTone.SUCCESS
                        AdbPairingStage.PAIRED_ONLY,
                        AdbPairingStage.SEARCHING,
                        AdbPairingStage.PAIRING_SERVICE_FOUND,
                        AdbPairingStage.PAIRING,
                        AdbPairingStage.CONNECTING -> PillTone.INFO
                        AdbPairingStage.ERROR -> PillTone.ERROR
                        AdbPairingStage.IDLE -> if (probe.authorized) PillTone.SUCCESS else PillTone.NEUTRAL
                    }
                    val pairingBadge = when (pairing.stage) {
                        AdbPairingStage.SEARCHING -> tr("监听中", "Listening")
                        AdbPairingStage.PAIRING_SERVICE_FOUND -> tr("已发现端口", "Port found")
                        AdbPairingStage.PAIRING -> tr("配对中…", "Pairing…")
                        AdbPairingStage.CONNECTING -> tr("连接中…", "Connecting…")
                        AdbPairingStage.PAIRED_AND_CONNECTED -> tr("已连接", "Connected")
                        AdbPairingStage.PAIRED_ONLY -> tr("已配对", "Paired")
                        AdbPairingStage.ERROR -> tr("失败", "Failed")
                        AdbPairingStage.IDLE -> if (probe.authorized) tr("已连接", "Connected") else tr("未连接", "Disconnected")
                    }

                    SettingsGroup(
                        tr("无线 ADB", "Wireless ADB"),
                        footer = tr("开启通知监听后，到开发者选项点「使用配对码配对」，在通知栏输入 6 位码即可。", "Start listener, open Wireless debugging › Pair with code, and enter the 6-digit code in notification.")
                    ) {
                        SettingsRow(
                            title = if (probe.authorized || pairing.stage == AdbPairingStage.PAIRED_AND_CONNECTED) {
                                tr("无线调试已就绪", "Wireless ADB ready")
                            } else {
                                tr("本机无线调试", "On-device wireless ADB")
                            },
                            subtitle = when {
                                probe.probing -> probe.summary.takeIf { it.isNotBlank() }
                                pairing.stage == AdbPairingStage.SEARCHING ||
                                    pairing.stage == AdbPairingStage.PAIRING_SERVICE_FOUND ||
                                    pairing.stage == AdbPairingStage.PAIRING ||
                                    pairing.stage == AdbPairingStage.CONNECTING -> pairing.message.takeIf { it.isNotBlank() }
                                probe.authorized && probe.summary.isNotBlank() -> probe.summary
                                else -> probe.summary.takeIf { it.isNotBlank() }
                                    ?: pairing.message.takeIf { it.isNotBlank() }
                                    ?: settings.lastAdbEndpoint?.let { tr("上次：$it", "Last: $it") }
                            },
                            icon = Icons.Rounded.Cable,
                            iconTint = if (probe.isError || pairing.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            showChevron = false,
                            trailing = {
                                if (probe.probing || pairingBusy) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    StatusPill(pairingBadge, pairingTone, showDot = true)
                                }
                            }
                        )

                        Column(
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (pairing.serviceRunning) {
                                    OutlinedButton(
                                        onClick = { vm.stopAdbPairingNotificationListener(ctx) },
                                        shape = DshnShape.S,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                                        modifier = Modifier.testTag("bridge_adb_stop_pairing_listener")
                                    ) { Text(tr("停止监听", "Stop"), style = MaterialTheme.typography.labelMedium) }
                                } else {
                                    Button(
                                        onClick = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission(ctx)) {
                                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                vm.startAdbPairingNotificationListener(ctx)
                                            }
                                        },
                                        shape = DshnShape.S,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                                        modifier = Modifier.testTag("bridge_adb_start_pairing_listener")
                                    ) { Text(tr("配对通知监听", "Start listener"), style = MaterialTheme.typography.labelMedium) }
                                }
                                FilledTonalButton(
                                    onClick = { openDeveloperOptions(ctx) },
                                    shape = DshnShape.S,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                                    modifier = Modifier.testTag("bridge_open_dev_options")
                                ) { Text(tr("开发者选项", "Dev options"), style = MaterialTheme.typography.labelMedium) }
                                TextButton(
                                    onClick = { showManualPairing = !showManualPairing },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        if (showManualPairing) tr("收起手动", "Hide") else tr("手动配对", "Manual"),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = showManualPairing || pairingEndpoints.isNotEmpty(),
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsDivider(indent = 0.dp)
                                    if (pairingEndpoints.isNotEmpty()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            for (ep in pairingEndpoints) {
                                                DshnFilterChip(
                                                    selected = pairingEndpointDraft == "${ep.host}:${ep.port}",
                                                    onClick = { pairingEndpointDraft = "${ep.host}:${ep.port}" },
                                                    label = "${ep.host}:${ep.port}"
                                                )
                                            }
                                        }
                                    }
                                    DshnTextField(
                                        value = pairingEndpointDraft,
                                        onValueChange = { pairingEndpointDraft = it },
                                        label = tr("配对地址 (IP:端口)", "Pairing host:port"),
                                        placeholder = "127.0.0.1:37xxx",
                                        monospace = true,
                                        inputTestTag = "bridge_adb_pair_endpoint_input"
                                    )
                                    val otpState = when (pairing.stage) {
                                        AdbPairingStage.PAIRED_AND_CONNECTED,
                                        AdbPairingStage.PAIRED_ONLY -> PairingCodeState.Success
                                        AdbPairingStage.ERROR -> PairingCodeState.Error
                                        else -> PairingCodeState.Normal
                                    }
                                    DshnPairingCodeField(
                                        value = pairingCodeDraft,
                                        onValueChange = { pairingCodeDraft = it },
                                        state = otpState,
                                        enabled = !pairingBusy,
                                        modifier = Modifier.testTag("bridge_adb_pair_code_input")
                                    )
                                    val pairEndpointValid = remember(pairingEndpointDraft) {
                                        val (h, p) = parseHostPort(pairingEndpointDraft)
                                        h.isNotEmpty() && p in 1..65535
                                    }
                                    Button(
                                        enabled = !pairingBusy && pairEndpointValid && pairingCodeDraft.length >= 6,
                                        shape = DshnShape.S,
                                        onClick = {
                                            val (h, p) = parseHostPort(pairingEndpointDraft)
                                            vm.pairWirelessAdb(h, p, pairingCodeDraft)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("bridge_adb_pair_submit_button")
                                    ) {
                                        Text(if (pairingBusy) tr("配对中…", "Pairing…") else tr("配对并连接", "Pair & connect"))
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DshnTextField(
                                    value = endpointDraft,
                                    onValueChange = { endpointDraft = it },
                                    placeholder = "127.0.0.1:5555",
                                    monospace = true,
                                    inputTestTag = "bridge_adb_endpoint_input",
                                    modifier = Modifier.weight(1f)
                                )
                                val connectEndpointValid = remember(endpointDraft) {
                                    val (h, p) = parseHostPort(endpointDraft)
                                    h.isNotEmpty() && p in 1..65535
                                }
                                FilledTonalButton(
                                    enabled = connectEndpointValid && !probe.probing,
                                    shape = DshnShape.S,
                                    modifier = Modifier.testTag("bridge_adb_connect_button"),
                                    onClick = {
                                        val (host, port) = parseHostPort(endpointDraft)
                                        vm.testAdbConnection(host, port, settings.adbTransportMode)
                                    }
                                ) { Text(tr("连接", "Connect")) }
                                TextButton(
                                    onClick = { vm.toggleAdbDiscovery() },
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    if (scanning) {
                                        CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text(if (scanning) tr("停止", "Stop") else tr("扫描", "Scan"), style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            for (ep in connectEndpoints) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(DshnShape.S)
                                        .clickable {
                                            endpointDraft = "${ep.host}:${ep.port}"
                                            vm.testAdbConnection(ep.host, ep.port, settings.adbTransportMode)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Wifi, null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "${ep.host}:${ep.port}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(tr("连接", "Connect"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }

            // 4. Virtual Display (only shown when enabled on Android 14+)
            if (master && vdSupported && settings.allowVirtualDisplay) {
                item(key = "virtual_display") {
                    val vdTone = when {
                        vdState.active -> PillTone.SUCCESS
                        vdState.starting -> PillTone.INFO
                        !vdState.lastError.isNullOrBlank() -> PillTone.ERROR
                        else -> PillTone.NEUTRAL
                    }
                    val vdLabel = when {
                        vdState.active -> "#${vdState.displayId} · ${vdState.driver}"
                        vdState.starting -> tr("启动中…", "Starting…")
                        else -> tr("未启动", "Stopped")
                    }
                    SettingsGroup(tr("后台虚拟屏", "Background virtual display")) {
                        SettingsRow(
                            title = if (vdState.active) tr("虚拟屏运行中", "Virtual display active") else tr("独立离屏显示", "Off-screen display"),
                            subtitle = when {
                                vdState.active -> buildString {
                                    append("${vdState.width}×${vdState.height} @${vdState.dpi}dpi")
                                    append(if (vdState.rustEncoder) " · Rust JPEG" else " · Android JPEG")
                                    if (vdState.topComponent.isNotBlank()) append("\n${vdState.topComponent}")
                                }
                                !vdState.lastError.isNullOrBlank() -> vdState.lastError
                                else -> tr("不打扰主屏独立启动与操作应用", "Launch and interact with apps off-screen")
                            },
                            icon = Icons.Rounded.ScreenSearchDesktop,
                            showChevron = false,
                            trailing = { StatusPill(vdLabel, vdTone, showDot = true) }
                        )
                        Column(
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VirtualDisplayResolutionPreset.entries.forEach { preset ->
                                    DshnFilterChip(
                                        selected = settings.virtualDisplayPreset == preset,
                                        enabled = !vdState.starting,
                                        onClick = { vm.setVirtualDisplayPreset(preset) },
                                        label = tr(preset.labelZh, preset.labelEn),
                                        modifier = Modifier.testTag("vd_preset_${preset.name}")
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!vdState.active) {
                                    Button(
                                        enabled = !vdState.starting && (settings.allowRootBridge || settings.allowAdbBridge),
                                        shape = DshnShape.S,
                                        onClick = { vm.openVirtualDisplay() }
                                    ) {
                                        if (vdState.starting) {
                                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(tr("启动虚拟屏", "Start"))
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { vm.closeVirtualDisplay() },
                                        shape = DshnShape.S,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                    ) { Text(tr("关闭", "Stop")) }
                                    FilledTonalButton(
                                        onClick = { vm.sendVirtualDisplayKey("back") },
                                        shape = DshnShape.S
                                    ) { Text(tr("返回", "Back")) }
                                    FilledTonalButton(
                                        onClick = { vm.refreshVirtualDisplayFrame(skipUnchanged = false) },
                                        shape = DshnShape.S
                                    ) { Text(tr("刷新", "Refresh")) }
                                }
                            }
                            if (vdState.active) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DshnTextField(
                                        value = vdPkgDraft,
                                        onValueChange = { vdPkgDraft = it },
                                        placeholder = "com.android.settings",
                                        monospace = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        enabled = vdPkgDraft.contains('.'),
                                        shape = DshnShape.S,
                                        onClick = { vm.launchAppOnVirtualDisplay(vdPkgDraft.trim()) }
                                    ) { Text(tr("打开", "Launch")) }
                                }
                                val previewBmp = remember(vdFrame?.timestampMs) {
                                    vdFrame?.jpegBytes?.let { bytes ->
                                        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(vdState.width.toFloat() / vdState.height.toFloat())
                                        .clip(DshnShape.M)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .pointerInput(vdState.width, vdState.height) {
                                            detectTapGestures { offset ->
                                                if (size.width > 0 && size.height > 0) {
                                                    val vx = (offset.x / size.width) * vdState.width
                                                    val vy = (offset.y / size.height) * vdState.height
                                                    vm.tapOnVirtualDisplay(vx, vy)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (previewBmp != null) {
                                        Image(
                                            bitmap = previewBmp,
                                            contentDescription = tr("后台虚拟屏预览", "Virtual display preview"),
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            tr("等待首帧，可在上方打开应用", "Waiting for first frame"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Root Authorization (only shown when Root or Virtual Display is enabled, or already authorized)
            if ((master && (settings.allowRootBridge || settings.allowVirtualDisplay)) || rootAuthorized) {
                item(key = "root_auth") {
                    val (rootText, rootTone) = when (rootAuth.status) {
                        RootAuthStatus.AUTHORIZED -> tr("已授权", "Authorized") to PillTone.SUCCESS
                        RootAuthStatus.NO_SU_BINARY -> tr("未检测到 su", "No su") to PillTone.NEUTRAL
                        RootAuthStatus.DENIED -> tr("被拒绝", "Denied") to PillTone.ERROR
                        RootAuthStatus.REVOKED -> tr("已撤销", "Revoked") to PillTone.WARNING
                        RootAuthStatus.ERROR -> tr("出错", "Error") to PillTone.ERROR
                        RootAuthStatus.NOT_AUTHORIZED -> tr("未授权", "Not authorized") to PillTone.WARNING
                        RootAuthStatus.UNKNOWN -> tr("未检测", "Unknown") to PillTone.NEUTRAL
                    }
                    SettingsGroup(tr("Root 授权", "Root authorization")) {
                        SettingsRow(
                            title = tr("超级用户 (su)", "Superuser (su)"),
                            subtitle = buildString {
                                append(rootAuth.suBinaryPath ?: tr("未检测到 Magisk / KernelSU / APatch", "No su binary detected"))
                                if (rootAuth.suManagerHint.isNotBlank()) append(" · ").append(rootAuth.suManagerHint)
                            },
                            icon = Icons.Rounded.AdminPanelSettings,
                            iconTint = MaterialTheme.colorScheme.error,
                            showChevron = false,
                            trailing = { StatusPill(rootText, rootTone, showDot = true) }
                        )
                        Column(
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (rootAuthorized) {
                                    OutlinedButton(
                                        onClick = { vm.revokeRootAuthorization() },
                                        shape = DshnShape.S,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("bridge_root_revoke_button"),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                    ) { Text(tr("撤销授权", "Revoke"), style = MaterialTheme.typography.labelMedium) }
                                } else {
                                    Button(
                                        onClick = { vm.requestRootAuthorization() },
                                        enabled = !rootAuthorizing,
                                        shape = DshnShape.S,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("bridge_root_request_button")
                                    ) {
                                        if (rootAuthorizing) {
                                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            Spacer(Modifier.width(6.dp))
                                            Text(tr("等待授权…", "Waiting…"), style = MaterialTheme.typography.labelMedium)
                                        } else {
                                            Text(tr("申请授权", "Request Root"), style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                TextButton(onClick = { vm.probeRootEnvironment() }) {
                                    Text(tr("重新检测", "Detect"), style = MaterialTheme.typography.labelMedium)
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { showRootAdvanced = !showRootAdvanced }) {
                                    Text(
                                        if (showRootAdvanced) tr("收起策略", "Hide") else tr("策略与路径", "Policy"),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = showRootAdvanced,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsDivider(indent = 0.dp)
                                    PolicyOption(
                                        selected = settings.rootPolicyMode == RootPolicyMode.ALLOWLIST_ONLY,
                                        title = tr("仅白名单命令（推荐）", "Allow-list only (recommended)"),
                                        subtitle = tr("仅允许预设安全命令", "Predefined safe commands only")
                                    ) { vm.setRootPolicyMode(RootPolicyMode.ALLOWLIST_ONLY) }
                                    PolicyOption(
                                        selected = settings.rootPolicyMode == RootPolicyMode.CUSTOM_WITH_CONFIRM,
                                        title = tr("自定义命令 + 逐次确认", "Custom + mandatory approval"),
                                        subtitle = tr("每条命令均需手动批准", "Approve every command manually")
                                    ) {
                                        if (settings.rootPolicyMode != RootPolicyMode.CUSTOM_WITH_CONFIRM) confirmCustomRoot = true
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(
                                            15 to tr("15 分钟", "15m"),
                                            30 to tr("30 分钟", "30m"),
                                            60 to tr("1 小时", "1h"),
                                            0 to tr("长期", "Until revoked")
                                        ).forEach { (mins, label) ->
                                            DshnFilterChip(
                                                selected = settings.rootSessionTtlMinutes == mins,
                                                onClick = { vm.setRootSessionTtl(mins) },
                                                label = label
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        DshnTextField(
                                            value = suDraft,
                                            onValueChange = { suDraft = it },
                                            placeholder = tr("自定义 su 路径（留空自动）", "Custom su path (blank = auto)"),
                                            monospace = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilledTonalButton(
                                            shape = DshnShape.S,
                                            onClick = {
                                                vm.updateSettings { it.copy(customSuBinaryPath = suDraft.trim().ifEmpty { null }) }
                                                vm.probeRootEnvironment()
                                            }
                                        ) { Text(tr("保存", "Save")) }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. Recent Audit Activity (only shown when non-empty, or compact link to Lab)
            if (audit.isNotEmpty()) {
                item(key = "recent_audit") {
                    SettingsGroup(
                        tr("最近操作记录", "Recent activity"),
                        headerAction = {
                            TextButton(
                                onClick = { confirmClearAudit = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text(tr("清空", "Clear"), style = MaterialTheme.typography.labelSmall) }
                        }
                    ) {
                        audit.take(5).forEachIndexed { i, e ->
                            if (i > 0) SettingsDivider(indent = 14.dp)
                            val d = e.decision.lowercase()
                            val tone = when {
                                "block" in d || "denied" in d || "error" in d || "unauthorized" in d -> PillTone.ERROR
                                "allow" in d -> PillTone.SUCCESS
                                else -> PillTone.NEUTRAL
                            }
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${e.tool} · ${e.summary}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        timeFmt.format(Date(e.timestampMs)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                StatusPill(e.decision, tone)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDisableConfirm) {
        ConfirmDialog(
            title = tr("关闭逐次确认？", "Turn off confirmations?"),
            text = tr(
                "关闭后，Agent 执行点按、输入、ADB 和 Root 等操作时将不再询问你。屏幕上的内容可能诱导智能体做出危险操作。",
                "The agent will tap, type, and run ADB/Root commands without asking. On-screen content could trick the agent into harmful actions."
            ),
            confirmLabel = tr("仍然关闭", "Turn off"),
            destructive = true,
            onConfirm = { vm.updateSettings { it.copy(requirePerCallConfirmation = false) } },
            onDismiss = { confirmDisableConfirm = false }
        )
    }
    if (confirmClearAudit) {
        ConfirmDialog(
            title = tr("清空操作记录？", "Clear activity log?"),
            text = tr("所有设备桥与 Root 审计记录将被删除。", "All device bridge and Root audit entries will be deleted."),
            confirmLabel = tr("清空", "Clear"),
            destructive = true,
            onConfirm = { vm.clearAuditEntries() },
            onDismiss = { confirmClearAudit = false }
        )
    }
    if (confirmCustomRoot) {
        ConfirmDialog(
            title = tr("允许自定义 Root 命令？", "Allow custom Root commands?"),
            text = tr(
                "Agent 将可以请求执行任意 Root 命令（高危分区/系统命令仍会被拦截），每条都需要你手动确认。",
                "The agent may request arbitrary Root commands (destructive partition/system commands stay blocked). Each one needs your approval."
            ),
            confirmLabel = tr("允许", "Allow"),
            destructive = true,
            onConfirm = { vm.setRootPolicyMode(RootPolicyMode.CUSTOM_WITH_CONFIRM) },
            onDismiss = { confirmCustomRoot = false }
        )
    }
}

@Composable
private fun PolicyOption(selected: Boolean, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(DshnShape.S)
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(6.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
