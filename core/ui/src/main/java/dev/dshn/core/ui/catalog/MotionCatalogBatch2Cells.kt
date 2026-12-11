package dev.dshn.core.ui.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.components.AgentDotState
import dev.dshn.core.ui.components.ApprovalMoreOption
import dev.dshn.core.ui.components.ApprovalRiskClassifier
import dev.dshn.core.ui.components.DshnApprovalSheet
import dev.dshn.core.ui.components.DshnContextRing
import dev.dshn.core.ui.components.DshnCopyButton
import dev.dshn.core.ui.components.DshnHoldToConfirmButton
import dev.dshn.core.ui.components.DshnRollingNumber
import dev.dshn.core.ui.components.DshnSendButton
import dev.dshn.core.ui.components.DshnStatusDot
import dev.dshn.core.ui.components.DshnTaskRail
import dev.dshn.core.ui.components.DshnThinkingBlock
import dev.dshn.core.ui.components.DshnToolCallCard
import dev.dshn.core.ui.components.DshnToolStatus
import dev.dshn.core.ui.components.DshnTypingDots
import dev.dshn.core.ui.components.SendButtonMode
import dev.dshn.core.ui.components.TaskRailCometTone
import dev.dshn.core.ui.components.TaskRailNodeState
import dev.dshn.core.ui.components.TaskRailStep
import dev.dshn.core.ui.tr

/** Interactive preview cells for Batch 2 (chat core P0 components) inside [MotionCatalogScreen]. */
internal fun LazyListScope.batch2CatalogCells() {
    item(key = "b2_status_dots") { StatusDotAndTypingCell() }
    item(key = "b2_send_ring") { SendAndContextRingCell() }
    item(key = "b2_thinking_rail") { ThinkingAndTaskRailCell() }
    item(key = "b2_approval") { ApprovalAndHoldCell() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusDotAndTypingCell() {
    var errorReplayKey by remember { mutableIntStateOf(0) }
    CatalogCell(
        title = tr("第 2 批 · 状态点 · 三点 · 复制对勾", "Batch 2 · StatusDot · TypingDots · Copy"),
        spec = tr("状态点 5 态共用节拍；三点 1 拍错开 0.15 拍；复制对勾 Bouncy", "5-state status dot on shared beat; 1-beat typing dots; Bouncy copy check")
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X4),
            verticalArrangement = Arrangement.spacedBy(DshnSpace.X2)
        ) {
            listOf(
                AgentDotState.Idle to tr("未启动", "Idle"),
                AgentDotState.Booting to tr("启动中", "Booting"),
                AgentDotState.Ready to tr("就绪", "Ready"),
                AgentDotState.Busy to tr("工作中", "Busy")
            ).forEach { (st, label) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DshnStatusDot(state = st)
                    Text(label, style = DshnType.LabelSmall)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                androidx.compose.runtime.key(errorReplayKey) {
                    DshnStatusDot(state = AgentDotState.Error)
                }
                Text(tr("出错", "Error"), style = DshnType.LabelSmall)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
                DshnTypingDots(color = MaterialTheme.colorScheme.primary)
                Text(tr("三点按 1 拍跳动", "1-beat typing dots"), style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { errorReplayKey++ }) {
                    Text(tr("重播出错", "Replay error"))
                }
                Spacer(Modifier.width(DshnSpace.X1))
                DshnCopyButton(onCopy = {})
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SendAndContextRingCell() {
    var sendMode by remember { mutableStateOf(SendButtonMode.Mic) }
    var ringPct by remember { mutableFloatStateOf(0.18f) }

    CatalogCell(
        title = tr("第 2 批 · 发送按钮 · 上下文圆环与滚动数字", "Batch 2 · SendButton · ContextRing · RollingNumber"),
        spec = tr("麦克风 / 发送（文字蓝）/ 停止（外圈转）；圆环 Gentle + 80%/95% 阈值", "Mic / Send (text blue) / Stop (spinning arc); Gentle ring + 80%/95% thresholds")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DshnSendButton(
                mode = sendMode,
                enabled = true,
                onClick = {
                    sendMode = when (sendMode) {
                        SendButtonMode.Mic -> SendButtonMode.Send
                        SendButtonMode.Send -> SendButtonMode.Stop
                        SendButtonMode.Stop -> SendButtonMode.Mic
                        SendButtonMode.Recording -> SendButtonMode.Mic
                    }
                }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    SendButtonMode.Mic to tr("没字", "Mic"),
                    SendButtonMode.Send to tr("有字", "Send"),
                    SendButtonMode.Stop to tr("生成中", "Stop"),
                    SendButtonMode.Recording to tr("录音", "Rec")
                ).forEach { (m, label) ->
                    FilterChip(selected = sendMode == m, onClick = { sendMode = m }, label = { Text(label) })
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
                DshnContextRing(fraction = ringPct, size = 32.dp, strokeWidth = 3.dp)
                DshnRollingNumber(text = "${(ringPct * 100).toInt()}%")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.18f to "18%", 0.62f to "62%", 0.86f to "86%", 0.97f to "97%").forEach { (v, label) ->
                    FilterChip(selected = ringPct == v, onClick = { ringPct = v }, label = { Text(label) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThinkingAndTaskRailCell() {
    var activeStep by remember { mutableIntStateOf(0) } // 0 = done/idle (safe for 10s GPU idle check), 1 = think, 2 = run, 3 = wait, 4 = fail
    val thinkLive = activeStep == 1
    val tool1Status = when (activeStep) {
        2 -> DshnToolStatus.Running
        else -> DshnToolStatus.Done
    }
    val tool2Status = when (activeStep) {
        3 -> DshnToolStatus.WaitingApproval
        4 -> DshnToolStatus.Failed
        else -> DshnToolStatus.Done
    }
    val activeStepId = when (activeStep) {
        1 -> "think"
        2 -> "t1"
        3, 4 -> "t2"
        else -> null
    }
    val cometTone = when (activeStep) {
        1 -> TaskRailCometTone.Thinking
        3 -> TaskRailCometTone.Waiting
        else -> TaskRailCometTone.Live
    }

    CatalogCell(
        title = tr("第 2 批 · 思考块 · 任务线 · 工具卡", "Batch 2 · ThinkingBlock · TaskRail · ToolCard"),
        spec = tr("22dp 任务线 + Gentle 光点滑移；同屏只亮一处；默认静止方便 GPU 静置测试", "22dp task rail + Gentle comet; single screen light; idle by default for GPU test")
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                0 to tr("已完成", "Idle"),
                1 to tr("思考中", "Thinking"),
                2 to tr("运行命令", "Running"),
                3 to tr("等你确认", "Waiting"),
                4 to tr("失败抖动", "Failed")
            ).forEach { (idx, label) ->
                FilterChip(selected = activeStep == idx, onClick = { activeStep = idx }, label = { Text(label) })
            }
        }

        DshnTaskRail(
            steps = listOf(
                TaskRailStep(
                    id = "think",
                    nodeState = if (thinkLive) TaskRailNodeState.Active else TaskRailNodeState.Past
                ) {
                    DshnThinkingBlock(
                        id = "catalog-think",
                        thinking = tr("先查看 uploads 目录体积，再确认哪些 tmp_ 文件可以清理。", "Inspect uploads folder size first, then identify tmp_ files to delete."),
                        live = thinkLive
                    )
                },
                TaskRailStep(
                    id = "t1",
                    nodeState = if (tool1Status == DshnToolStatus.Running) TaskRailNodeState.Active else TaskRailNodeState.Past
                ) {
                    DshnToolCallCard(
                        id = "catalog-t1",
                        title = "bash",
                        status = tool1Status,
                        isLit = activeStep == 2,
                        commandPreview = "du -sh uploads/*",
                        inputSummary = "{\"command\":\"du -sh uploads/*\"}",
                        outputSummary = "4.2M  uploads/tmp_*.png",
                        icon = Icons.Rounded.Terminal
                    )
                },
                TaskRailStep(
                    id = "t2",
                    nodeState = when (tool2Status) {
                        DshnToolStatus.Failed -> TaskRailNodeState.Failed
                        DshnToolStatus.WaitingApproval -> TaskRailNodeState.Active
                        else -> TaskRailNodeState.Past
                    }
                ) {
                    DshnToolCallCard(
                        id = "catalog-t2",
                        title = "delete",
                        status = tool2Status,
                        isLit = activeStep == 3,
                        commandPreview = "rm uploads/tmp_*.png",
                        inputSummary = "{\"command\":\"rm uploads/tmp_*.png\"}",
                        icon = Icons.Rounded.DeleteOutline
                    )
                }
            ),
            activeStepId = activeStepId,
            cometTone = cometTone,
            turnActive = activeStep in 1..3
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalAndHoldCell() {
    var sheetKind by remember { mutableStateOf<String?>(null) }
    var lastOutcome by remember { mutableStateOf("") }
    var holdResetKey by remember { mutableIntStateOf(0) }
    var forceA11y by remember { mutableStateOf(false) }

    CatalogCell(
        title = tr("第 2 批 · 按住批准与审批底部面板", "Batch 2 · HoldToConfirm & ApprovalSheet"),
        spec = tr("900ms 线性填满（1/3、2/3 触感）；减少动效不缩短；读屏/键盘点两次", "900 ms linear fill (ticks at 1/3 & 2/3); never shortened; 2-tap assistive path")
    ) {
        androidx.compose.runtime.key(holdResetKey, forceA11y) {
            DshnHoldToConfirmButton(
                onConfirmed = {
                    lastOutcome = "Approved (${if (forceA11y) "2-tap" else "hold"})"
                },
                forceAssistiveMode = forceA11y
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = forceA11y,
                onClick = { forceA11y = !forceA11y; holdResetKey++ },
                label = { Text(tr("模拟读屏点两次", "Simulate 2-tap")) }
            )
            OutlinedButton(onClick = { holdResetKey++; lastOutcome = "" }) {
                Text(tr("重置按钮", "Reset"))
            }
            OutlinedButton(onClick = { sheetKind = "high" }) {
                Text(tr("高风险面板", "High-risk sheet"))
            }
            OutlinedButton(onClick = { sheetKind = "low" }) {
                Text(tr("低风险面板", "Low-risk sheet"))
            }
        }
        if (lastOutcome.isNotEmpty()) {
            Text(lastOutcome, style = DshnType.CodeSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (sheetKind == "high") {
        DshnApprovalSheet(
            requestKey = "catalog-high",
            risk = ApprovalRiskClassifier.classify(toolKind = "execute", toolName = "bash", command = "rm uploads/tmp_01.png uploads/tmp_02.png"),
            title = tr("允许 Agent 删除 2 个临时文件？", "Allow Agent to delete 2 temp files?"),
            codeText = "rm uploads/tmp_01.png uploads/tmp_02.png",
            toolName = "bash",
            onCancel = { sheetKind = null; lastOutcome = "Cancelled" },
            onAllowOnce = { sheetKind = null; lastOutcome = "High-risk approved once" },
            onReject = { sheetKind = null; lastOutcome = "Rejected" },
            moreOptions = listOf(
                ApprovalMoreOption(tr("本对话仅允许「bash」", "Allow \"bash\" in this chat")) {
                    sheetKind = null; lastOutcome = "Tool allowed in chat"
                },
                ApprovalMoreOption(tr("允许并本对话免确认", "Allow for this chat")) {
                    sheetKind = null; lastOutcome = "Chat auto-approved"
                },
                ApprovalMoreOption(tr("始终自动允许（所有对话）", "Auto-allow all chats"), isWarning = true) {
                    sheetKind = null; lastOutcome = "Global auto-approved"
                }
            )
        )
    } else if (sheetKind == "low") {
        DshnApprovalSheet(
            requestKey = "catalog-low",
            risk = ApprovalRiskClassifier.classify(toolKind = "read", toolName = "read"),
            title = tr("允许 Agent 读取 uploads 目录里的文件？", "Allow Agent to read files in uploads?"),
            codeText = "/root/uploads/photo_a.jpg",
            toolName = "read",
            onCancel = { sheetKind = null; lastOutcome = "Cancelled" },
            onAllowOnce = { sheetKind = null; lastOutcome = "Low-risk approved once" },
            onReject = { sheetKind = null; lastOutcome = "Rejected" },
            moreOptions = listOf(
                ApprovalMoreOption(tr("本对话仅允许「read」", "Allow \"read\" in this chat")) {
                    sheetKind = null; lastOutcome = "Tool allowed in chat"
                },
                ApprovalMoreOption(tr("允许并本对话免确认", "Allow for this chat")) {
                    sheetKind = null; lastOutcome = "Chat auto-approved"
                }
            )
        )
    }
}
