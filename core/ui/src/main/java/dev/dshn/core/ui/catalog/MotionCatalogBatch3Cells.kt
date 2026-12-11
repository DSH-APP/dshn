package dev.dshn.core.ui.catalog

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.BrandMark
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.SwitchRow
import dev.dshn.core.ui.components.ConfigTestStatus
import dev.dshn.core.ui.components.DshnAttachMenuAnchor
import dev.dshn.core.ui.components.DshnConfigTestButton
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnHoldToSpeakOrb
import dev.dshn.core.ui.components.DshnPairingCodeField
import dev.dshn.core.ui.components.DshnSecretFlipPreview
import dev.dshn.core.ui.components.DshnSelfCheckItem
import dev.dshn.core.ui.components.DshnSelfCheckList
import dev.dshn.core.ui.components.DshnSessionSkeletonList
import dev.dshn.core.ui.components.DshnSetupProgress
import dev.dshn.core.ui.components.DshnSwitch
import dev.dshn.core.ui.components.PairingCodeState
import dev.dshn.core.ui.components.SelfCheckStatus
import dev.dshn.core.ui.motion.LocalDisplayRefreshInfo
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Interactive Batch 3 (P1) & Batch 4 (P2) + 60 Hz / 120 Hz pacing cells for [MotionCatalogScreen].
 *
 * Every continuous loop starts idle (or opt-in) so the §9.5 10-second GPU idle check still holds.
 */
internal fun LazyListScope.batch3And4CatalogCells() {
    item(key = "b3_refresh_rate") { RefreshRateMonitorCell() }
    item(key = "b3_switches_chips") { SwitchAndChipCatalogCell() }
    item(key = "b3_attach_menu") { AttachMenuCatalogCell() }
    item(key = "b3_secret_and_test") { SecretAndConfigTestCatalogCell() }
    item(key = "b3_voice_orb") { VoiceOrbCatalogCell() }
    item(key = "b3_setup_progress") { SetupProgressCatalogCell() }
    item(key = "b3_self_check") { SelfCheckCatalogCell() }
    item(key = "b4_pairing_code") { PairingCodeCatalogCell() }
    item(key = "b4_skeleton_brand") { SkeletonAndBrandCatalogCell() }
}

@Composable
private fun RefreshRateMonitorCell() {
    val info = LocalDisplayRefreshInfo.current
    var sampling by remember { mutableStateOf(false) }
    var measuredHz by remember { mutableFloatStateOf(0f) }
    var avgFrameMs by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(sampling) {
        if (!sampling) {
            measuredHz = 0f
            avgFrameMs = 0f
            return@LaunchedEffect
        }
        var last = -1L
        var accMs = 0.0
        var count = 0
        loopFramesNanos { now ->
            if (last >= 0L) {
                val dtMs = (now - last) / 1_000_000.0
                if (dtMs in 2.0..100.0) {
                    accMs += dtMs
                    count++
                    if (count >= 20) {
                        val mean = (accMs / count).toFloat()
                        avgFrameMs = mean
                        measuredHz = if (mean > 0f) 1000f / mean else 0f
                        accMs = 0.0
                        count = 0
                    }
                }
            }
            last = now
        }
    }

    CatalogCell(
        title = tr("60Hz / 120Hz 刷新率自适应", "60 Hz / 120 Hz refresh adaptation"),
        spec = tr(
            "纳秒帧时钟 + 120Hz 弹簧尾阈 (0.0005) + API 35 动态高刷投票（空闲零请求）",
            "Nanosecond frame clock · 0.0005 unit spring threshold · API 35 ARR voting (0 idle frames)"
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)
        ) {
            StatusPill(
                text = String.format(Locale.US, "%.0f Hz", info.currentHz),
                tone = if (info.isHighRefreshRate) PillTone.SUCCESS else PillTone.INFO,
                showDot = true
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    tr("上限", "Max"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline()
                )
                Text(
                    String.format(Locale.US, "%.0fHz", info.maxSupportedHz),
                    style = DshnType.NumberSmall,
                    modifier = Modifier.alignByBaseline()
                )
                Text(
                    tr(" · 帧预算", " · budget"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline()
                )
                Text(
                    String.format(Locale.US, "%.2fms", info.frameBudgetMs),
                    style = DshnType.NumberSmall,
                    modifier = Modifier.alignByBaseline()
                )
            }
        }
        SwitchRow(
            title = tr("实时帧间隔采样", "Live frame-pacing probe"),
            subtitle = if (sampling && measuredHz > 0f) {
                String.format(Locale.US, "%.1f fps · %.2f ms/frame", measuredHz, avgFrameMs)
            } else {
                tr("默认关闭以保持空闲 0 帧；开启可观察 60/120Hz 实测帧率", "Off by default for 0-frame idle check")
            },
            checked = sampling,
            onCheckedChange = { sampling = it }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwitchAndChipCatalogCell() {
    var sw1 by remember { mutableStateOf(false) }
    var sw2 by remember { mutableStateOf(true) }
    var tools by remember { mutableStateOf(true) }
    var vision by remember { mutableStateOf(false) }
    var audio by remember { mutableStateOf(false) }

    CatalogCell(
        title = tr("开关与芯片（P1）", "Switches & chips (P1)"),
        spec = tr(
            "开关 Snappy 滑块按压拉长 + TOGGLE_ON/OFF 触感；芯片对勾 Snappy 滑入",
            "Snappy thumb stretch + TOGGLE_ON/OFF haptics · Snappy chip checkmark slide-in"
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(tr("读取剪贴板", "Read clipboard"), style = MaterialTheme.typography.bodyMedium)
            DshnSwitch(checked = sw1, onCheckedChange = { sw1 = it })
        }
        SettingsDivider(indent = 0.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(tr("高危操作逐次确认", "Confirm risky actions"), style = MaterialTheme.typography.bodyMedium)
            DshnSwitch(checked = sw2, onCheckedChange = { sw2 = it })
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2),
            verticalArrangement = Arrangement.spacedBy(DshnSpace.X2)
        ) {
            DshnFilterChip(selected = tools, onClick = { tools = !tools }, label = tr("工具调用", "Tools"))
            DshnFilterChip(selected = vision, onClick = { vision = !vision }, label = tr("识图", "Vision"))
            DshnFilterChip(selected = audio, onClick = { audio = !audio }, label = tr("语音", "Audio"))
        }
    }
}

@Composable
private fun AttachMenuCatalogCell() {
    var expanded by remember { mutableStateOf(false) }
    var lastPick by remember { mutableStateOf("") }

    CatalogCell(
        title = tr("附件菜单（P1）", "Attach menu (P1)"),
        spec = tr(
            "“+” Bouncy 旋转 45° 成“×”，相册/相机/文件自触发点 30ms 错开弹出",
            "+ rotates 45° to × (Bouncy) · 3 items pop from anchor with 30 ms stagger"
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X3)
        ) {
            DshnAttachMenuAnchor(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                onPickAlbum = { lastPick = "相册 / Album" },
                onPickCamera = { lastPick = "相机 / Camera" },
                onPickFile = { lastPick = "文件 / File" }
            )
            Text(
                text = if (lastPick.isBlank()) tr("点击左侧 + 试看弹出与收起", "Tap + on the left to test")
                else tr("已选择：$lastPick", "Picked: $lastPick"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SecretAndConfigTestCatalogCell() {
    val timing = currentMotionTiming()
    var testStatus by remember { mutableStateOf(ConfigTestStatus.Idle) }
    var latency by remember { mutableStateOf<Long?>(null) }
    var runNonce by remember { mutableIntStateOf(0) }
    var expectSuccess by remember { mutableStateOf(true) }
    var fieldErrorNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(runNonce) {
        if (runNonce == 0) return@LaunchedEffect
        testStatus = ConfigTestStatus.Testing
        latency = null
        delay(timing.work(1100).toLong())
        if (expectSuccess) {
            latency = 312L
            testStatus = ConfigTestStatus.Success
        } else {
            fieldErrorNonce++
            testStatus = ConfigTestStatus.Failed
        }
        delay(timing.work(2200).toLong())
        testStatus = ConfigTestStatus.Idle
        latency = null
    }

    CatalogCell(
        title = tr("API Key 翻转与测试配置（P1）", "Secret field & ConfigTestButton (P1)"),
        spec = tr(
            "显示/隐藏逐字翻转 8ms 错开 · 测试缩成圆形转圈，成功变绿，失败只抖一次",
            "8 ms staggered char flip · morphs to spinner, green OK, or single error shake"
        )
    ) {
        DshnSecretFlipPreview(
            value = "sk-demo-7f3a-0000",
            isError = testStatus == ConfigTestStatus.Failed,
            errorShakeTrigger = fieldErrorNonce.takeIf { it > 0 }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X3)
        ) {
            DshnConfigTestButton(
                status = testStatus,
                latencyMs = latency,
                onClick = {
                    expectSuccess = true
                    runNonce++
                }
            )
            Text(
                text = when (testStatus) {
                    ConfigTestStatus.Idle -> tr("示例值，非真实 Key", "Sample value, not a real key")
                    ConfigTestStatus.Testing -> tr("正在连接…", "Connecting…")
                    ConfigTestStatus.Success -> tr("模型可用", "Model ready")
                    ConfigTestStatus.Failed -> tr("401：Key 无效（示例）", "401: Invalid key (demo)")
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (testStatus == ConfigTestStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
            DshnFilterChip(
                selected = false,
                showCheckmark = false,
                onClick = { expectSuccess = true; runNonce++ },
                label = tr("测试（成功）", "Test (OK)")
            )
            DshnFilterChip(
                selected = false,
                showCheckmark = false,
                onClick = { expectSuccess = false; runNonce++ },
                label = tr("测试（失败）", "Test (Fail)")
            )
        }
    }
}

@Composable
private fun VoiceOrbCatalogCell() {
    CatalogCell(
        title = tr("语音输入球（P1）", "Voice orb (P1)"),
        spec = tr(
            "按住说话，跟随音量 Snappy 缩放 · 4 拍流光旋转 + GESTURE_START/END 触感",
            "Volume-reactive Snappy scale · 4-beat sweep · GESTURE_START/END haptics"
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            DshnHoldToSpeakOrb()
        }
    }
}

@Composable
private fun SetupProgressCatalogCell() {
    val timing = currentMotionTiming()
    var step by remember { mutableIntStateOf(40) }
    var playing by remember { mutableStateOf(false) }
    val sampleFiles = remember {
        listOf(
            "usr/bin/bash",
            "usr/lib/aarch64-linux-gnu/libc.so.6",
            "opt/node24/bin/node",
            "opt/pnpm/pnpm.cjs",
            "opt/dsh/dist/cli.mjs",
            "etc/ssl/certs/ca-certificates.crt"
        )
    }

    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        step = 0
        while (step < 40) {
            delay(timing.work(90).toLong())
            step++
        }
        playing = false
    }

    CatalogCell(
        title = tr("首次启动分段进度（P1）", "Setup segmented progress (P1)"),
        spec = tr(
            "20 段进度 + 青色呼吸光头 + 等宽数字滚动计数",
            "20 segments · cyan breathing head · tabular rolling counter"
        )
    ) {
        DshnSetupProgress(
            title = tr("正在解压 Ubuntu 24.04", "Unpacking Ubuntu 24.04"),
            fraction = step / 40f,
            counterText = String.format(Locale.US, "%02d / 40", step),
            detail = if (step >= 40) tr("已完成（点下方重播）", "Completed (tap Play to replay)")
            else sampleFiles[step % sampleFiles.size]
        )
        TextButton(onClick = { playing = true }) {
            Text(tr("播放解压演示", "Play unpack demo"))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelfCheckCatalogCell() {
    val timing = currentMotionTiming()
    val names = listOf(
        tr("容器启动", "Container boot"),
        tr("Node 版本", "Node version"),
        tr("Node 脚本", "Node script"),
        "pnpm",
        tr("DSH 握手", "DSH handshake")
    )
    var items by remember {
        mutableStateOf(
            names.mapIndexed { i, title ->
                DshnSelfCheckItem(id = "cat_chk_$i", title = title, status = SelfCheckStatus.Idle)
            }
        )
    }
    val failDetailText = tr("clone3 被 Android 14 seccomp 拦截", "clone3 trapped by Android 14 seccomp")
    var runNonce by remember { mutableIntStateOf(0) }
    var simulateFail by remember { mutableStateOf(false) }

    LaunchedEffect(runNonce) {
        if (runNonce == 0) return@LaunchedEffect
        items = names.mapIndexed { i, title ->
            DshnSelfCheckItem(id = "cat_chk_$i", title = title, status = SelfCheckStatus.Idle)
        }
        for (i in names.indices) {
            items = items.mapIndexed { idx, it ->
                if (idx == i) it.copy(status = SelfCheckStatus.Running) else it
            }
            val dur = 280 + ((i * 137) % 260)
            delay(timing.work(dur).toLong())
            if (simulateFail && i == 2) {
                items = items.mapIndexed { idx, it ->
                    when {
                        idx == i -> it.copy(
                            status = SelfCheckStatus.Failed,
                            detail = failDetailText,
                            exitCode = 159
                        )
                        idx > i -> it.copy(status = SelfCheckStatus.Skipped)
                        else -> it
                    }
                }
                break
            } else {
                items = items.mapIndexed { idx, it ->
                    if (idx == i) {
                        it.copy(
                            status = SelfCheckStatus.Passed,
                            metricText = String.format(Locale.US, "%.2fs", dur / 1000f)
                        )
                    } else {
                        it
                    }
                }
            }
        }
    }

    CatalogCell(
        title = tr("环境自检列表（P1）", "Self-check list (P1)"),
        spec = tr(
            "逐项转圈再打勾，失败只抖一次并写明 exit=159，后续标跳过",
            "Sequential checkmarks · failure shakes once with exit=159 · remaining marked skipped"
        )
    ) {
        Surface(
            shape = DshnShape.S,
            color = LocalDshnColors.current.subtleBg,
            border = BorderStroke(1.dp, LocalDshnColors.current.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            DshnSelfCheckList(items = items)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
            DshnFilterChip(
                selected = false,
                showCheckmark = false,
                onClick = { simulateFail = false; runNonce++ },
                label = tr("运行自检", "Run checks")
            )
            DshnFilterChip(
                selected = false,
                showCheckmark = false,
                onClick = { simulateFail = true; runNonce++ },
                label = tr("模拟 Android 14 失败", "Simulate exit=159")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairingCodeCatalogCell() {
    val timing = currentMotionTiming()
    var code by remember { mutableStateOf("") }
    var state by remember { mutableStateOf(PairingCodeState.Normal) }
    var demoNonce by remember { mutableIntStateOf(0) }
    var demoSuccess by remember { mutableStateOf(true) }

    LaunchedEffect(demoNonce) {
        if (demoNonce == 0) return@LaunchedEffect
        code = ""
        state = PairingCodeState.Normal
        val target = if (demoSuccess) "482913" else "482910"
        for (i in 1..target.length) {
            delay(timing.work(120).toLong())
            code = target.take(i)
        }
        delay(timing.work(120).toLong())
        state = if (demoSuccess) PairingCodeState.Success else PairingCodeState.Error
        if (!demoSuccess) {
            delay(timing.work(1200).toLong())
            code = ""
            state = PairingCodeState.Normal
        }
    }

    CatalogCell(
        title = tr("无线调试 6 位配对码（P2）", "6-digit pairing code (P2)"),
        spec = tr(
            "逐格 Bouncy 点亮 · 成功 40ms 错开绿色波浪 · 错误单次抖动并清空",
            "Per-cell Bouncy pop · 40 ms staggered green wave · single error shake"
        )
    ) {
        DshnPairingCodeField(
            value = code,
            onValueChange = {
                code = it
                state = PairingCodeState.Normal
            },
            state = state
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
            DshnFilterChip(
                selected = false,
                showCheckmark = false,
                onClick = { demoSuccess = true; demoNonce++ },
                label = tr("演示正确", "Demo OK")
            )
            DshnFilterChip(
                selected = false,
                showCheckmark = false,
                onClick = { demoSuccess = false; demoNonce++ },
                label = tr("演示错误", "Demo Error")
            )
            DshnFilterChip(
                selected = false,
                showCheckmark = false,
                onClick = { code = ""; state = PairingCodeState.Normal },
                label = tr("清空", "Clear")
            )
        }
    }
}

@Composable
private fun SkeletonAndBrandCatalogCell() {
    var brandReplay by remember { mutableIntStateOf(0) }
    var showSkeleton by remember { mutableStateOf(false) }

    CatalogCell(
        title = tr("品牌描边与骨架屏（P2）", "Brand stroke & skeleton (P2)"),
        spec = tr(
            "品牌图标启动描边一次；骨架屏微光默认关闭（点开可验流光与减少动效静态态）",
            "One-shot brand stroke draw · opt-in shimmer skeleton"
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X3)
        ) {
            androidx.compose.runtime.key(brandReplay) {
                BrandMark(size = 56.dp, animated = brandReplay > 0)
            }
            Column(Modifier.weight(1f)) {
                Text("DSHN BrandMark", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { brandReplay++ }) {
                    Text(tr("重播描边动画", "Replay stroke draw"))
                }
            }
        }
        Spacer(Modifier.height(DshnSpace.X1))
        SwitchRow(
            title = tr("预览会话骨架屏", "Preview session skeleton"),
            checked = showSkeleton,
            onCheckedChange = { showSkeleton = it }
        )
        if (showSkeleton) {
            Surface(
                shape = DshnShape.S,
                color = LocalDshnColors.current.subtleBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                DshnSessionSkeletonList(count = 3)
            }
        }
    }
}
