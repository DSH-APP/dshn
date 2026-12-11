package dev.dshn.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.dshn.app.data.ModelCapabilityCatalog
import dev.dshn.app.data.ModelCheckStatus
import dev.dshn.app.data.ThirdPartyModelEntry
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.LocalIsZh
import dev.dshn.core.ui.components.DshnConfigTestButton
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnSelfCheckItem
import dev.dshn.core.ui.components.DshnSelfCheckList
import dev.dshn.core.ui.components.DshnSwitch
import dev.dshn.core.ui.components.SelfCheckStatus
import dev.dshn.core.ui.components.resolveConfigTestStatus
import dev.dshn.core.ui.tr

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThirdPartyModelEditorDialog(
    providerBaseUrl: String,
    model: ThirdPartyModelEntry,
    onSave: (ThirdPartyModelEntry) -> Unit,
    onTestModel: (ThirdPartyModelEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val inferred = remember(model.id) { ModelCapabilityCatalog.inferDefaults(model.id) }
    var nameDraft by remember(model.id) { mutableStateOf(model.name) }
    var contextDraft by remember(model.id) {
        mutableStateOf((model.contextWindow ?: inferred.contextWindow).toString())
    }
    var maxTokDraft by remember(model.id) {
        mutableStateOf((model.maxTokens ?: inferred.maxTokens).toString())
    }
    var supportsTools by remember(model.id) { mutableStateOf(model.supportsTools) }
    var supportsImage by remember(model.id) { mutableStateOf(model.supportsImage) }
    var supportsAudio by remember(model.id) { mutableStateOf(model.supportsAudio) }
    var supportsReasoning by remember(model.id) { mutableStateOf(model.supportsReasoning) }
    var maxTokensField by remember(model.id) { mutableStateOf(model.compatMaxTokensField) }
    var strictMode by remember(model.id) { mutableStateOf(model.compatSupportsStrictMode) }
    var devRole by remember(model.id) { mutableStateOf(model.compatSupportsDeveloperRole) }
    var supportsStore by remember(model.id) { mutableStateOf(model.compatSupportsStore) }

    fun buildEdited(): ThirdPartyModelEntry = model.copy(
        name = nameDraft.trim().ifEmpty { model.id },
        contextWindow = contextDraft.trim().toIntOrNull()?.takeIf { it > 0 } ?: inferred.contextWindow,
        maxTokens = maxTokDraft.trim().toIntOrNull()?.takeIf { it > 0 } ?: inferred.maxTokens,
        supportsTools = supportsTools,
        supportsImage = supportsImage,
        supportsAudio = supportsAudio,
        supportsReasoning = supportsReasoning,
        compatMaxTokensField = maxTokensField,
        compatSupportsStrictMode = strictMode,
        compatSupportsDeveloperRole = devRole,
        compatSupportsStore = supportsStore
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(tr("模型上下文与工具配置", "Model context & tools"), style = MaterialTheme.typography.titleMedium)
                Text(
                    model.id,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true,
                    label = { Text(tr("显示名称", "Display name")) },
                    shape = DshnShape.S,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(tr("上下文窗口 (Context Window)", "Context Window (tokens)"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, value) in listOf("32K" to 32_768, "64K" to 65_536, "128K" to 128_000, "200K" to 200_000, "1M" to 1_048_576)) {
                        DshnFilterChip(
                            selected = contextDraft.trim().toIntOrNull() == value,
                            onClick = { contextDraft = value.toString() },
                            label = label
                        )
                    }
                }
                OutlinedTextField(
                    value = contextDraft,
                    onValueChange = { s -> contextDraft = s.filter { it.isDigit() } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(tr("上下文 Token 上限", "Max context tokens")) },
                    shape = DshnShape.S,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(tr("单次最大输出 (Max Tokens)", "Max Output Tokens"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, value) in listOf("4K" to 4_096, "8K" to 8_192, "16K" to 16_384, "32K" to 32_768, "64K" to 65_536)) {
                        DshnFilterChip(
                            selected = maxTokDraft.trim().toIntOrNull() == value,
                            onClick = { maxTokDraft = value.toString() },
                            label = label
                        )
                    }
                }
                OutlinedTextField(
                    value = maxTokDraft,
                    onValueChange = { s -> maxTokDraft = s.filter { it.isDigit() } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(tr("最大输出 Token 数", "Max output tokens")) },
                    shape = DshnShape.S,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(tr("模型能力", "Capabilities"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DshnFilterChip(
                        selected = supportsTools,
                        onClick = { supportsTools = !supportsTools },
                        label = tr("工具调用", "Tools")
                    )
                    DshnFilterChip(
                        selected = supportsImage,
                        onClick = { supportsImage = !supportsImage },
                        label = tr("识图 (Vision)", "Vision")
                    )
                    DshnFilterChip(
                        selected = supportsAudio,
                        onClick = { supportsAudio = !supportsAudio },
                        label = tr("语音 / 音频", "Audio")
                    )
                    DshnFilterChip(
                        selected = supportsReasoning,
                        onClick = { supportsReasoning = !supportsReasoning },
                        label = tr("深度思考", "Reasoning")
                    )
                }

                Text(tr("OpenAI 网关兼容参数", "OpenAI Gateway Compatibility"), style = MaterialTheme.typography.labelLarge)
                val autoField = if (ModelCapabilityCatalog.isOfficialOpenAiHost(providerBaseUrl)) "max_completion_tokens" else "max_tokens"
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DshnFilterChip(
                        selected = maxTokensField.isEmpty(),
                        onClick = { maxTokensField = "" },
                        label = tr("自动 ($autoField)", "Auto ($autoField)")
                    )
                    DshnFilterChip(
                        selected = maxTokensField == "max_tokens",
                        onClick = { maxTokensField = "max_tokens" },
                        label = "max_tokens"
                    )
                    DshnFilterChip(
                        selected = maxTokensField == "max_completion_tokens",
                        onClick = { maxTokensField = "max_completion_tokens" },
                        label = "max_completion_tokens"
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("工具严格 Schema (strict)", "Strict tool schemas"), style = MaterialTheme.typography.bodySmall)
                        Text(
                            tr("第三方中转建议保持关闭，防止工具调用报 400", "Keep off for most third-party relays to avoid 400 errors"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DshnSwitch(checked = strictMode, onCheckedChange = { strictMode = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("发送 store 字段", "Send OpenAI store flag"), style = MaterialTheme.typography.bodySmall)
                        Text(
                            tr("非 OpenAI 官方接口建议关闭", "Keep off for non-OpenAI endpoints"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DshnSwitch(checked = supportsStore, onCheckedChange = { supportsStore = it })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DshnFilterChip(
                        selected = devRole == null,
                        onClick = { devRole = null },
                        label = tr("developer角色:自动", "dev role: auto")
                    )
                    DshnFilterChip(
                        selected = devRole == false,
                        onClick = { devRole = false },
                        label = tr("用 system", "Use system")
                    )
                    DshnFilterChip(
                        selected = devRole == true,
                        onClick = { devRole = true },
                        label = tr("用 developer", "Use developer")
                    )
                }
            }
        },
        dismissButton = null,
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            val edited = buildEdited()
                            onSave(edited)
                            onTestModel(edited)
                        }
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("保存并测试", "Save & Test"))
                    }
                    Button(onClick = { onSave(buildEdited()) }) {
                        Text(tr("保存", "Save"))
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelConfigTestDialog(
    state: ModelTestUiState,
    onUpdateOptions: (modelId: String?, testTools: Boolean?, testVision: Boolean?, testAudio: Boolean?) -> Unit,
    onRunTest: () -> Unit,
    onApplySuggestedPatch: () -> Unit,
    onCopyReport: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val isZh = LocalIsZh.current
    val semantic = LocalDshnColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(tr("模型配置测试工具", "Model Config Tester"), style = MaterialTheme.typography.titleMedium)
                Text(
                    state.targetLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = state.modelId,
                    onValueChange = { onUpdateOptions(it, null, null, null) },
                    enabled = !state.running,
                    singleLine = true,
                    label = { Text(tr("待测试模型 ID", "Model ID to test")) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    shape = DshnShape.S,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("model_tester_model_input")
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DshnFilterChip(
                        selected = state.testTools,
                        enabled = !state.running,
                        onClick = { onUpdateOptions(null, !state.testTools, null, null) },
                        label = tr("测工具调用", "Test tools")
                    )
                    DshnFilterChip(
                        selected = state.testVision,
                        enabled = !state.running,
                        onClick = { onUpdateOptions(null, null, !state.testVision, null) },
                        label = tr("测识图", "Test vision")
                    )
                    DshnFilterChip(
                        selected = state.testAudio,
                        enabled = !state.running,
                        onClick = { onUpdateOptions(null, null, null, !state.testAudio) },
                        label = tr("测语音", "Test audio")
                    )
                }

                if (state.running) {
                    Surface(
                        shape = DshnShape.M,
                        color = semantic.subtleBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                tr("正在依次测试接口连通性、对话、工具与多模态能力…", "Testing connectivity, completion, tools, and modalities…"),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                state.report?.let { report ->
                    Text(
                        tr(
                            "测试完成 · 通过 ${report.passedCount} 项 · 失败 ${report.failedCount} 项 · 总耗时 ${report.totalLatencyMs} ms",
                            "Done · ${report.passedCount} passed · ${report.failedCount} failed · ${report.totalLatencyMs} ms"
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (report.allCorePassed) semantic.success else MaterialTheme.colorScheme.error
                    )

                    Surface(
                        shape = DshnShape.S,
                        color = semantic.subtleBg,
                        border = BorderStroke(1.dp, semantic.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        DshnSelfCheckList(
                            items = report.checks.mapIndexed { idx, item ->
                                DshnSelfCheckItem(
                                    id = "model_check_$idx",
                                    title = if (isZh) item.titleZh else item.titleEn,
                                    detail = if (isZh) item.detailZh else item.detailEn,
                                    status = when (item.status) {
                                        ModelCheckStatus.PASS -> SelfCheckStatus.Passed
                                        ModelCheckStatus.WARN -> SelfCheckStatus.Warn
                                        ModelCheckStatus.FAIL -> SelfCheckStatus.Failed
                                        ModelCheckStatus.SKIPPED -> SelfCheckStatus.Skipped
                                    },
                                    metricText = item.latencyMs.takeIf { it > 0L }?.let { "$it ms" }
                                )
                            },
                            multilineDetail = true,
                            hapticOnFailure = false
                        )
                    }

                    if (report.suggestedPatch != null && state.targetProviderId != null) {
                        FilledTonalButton(
                            onClick = onApplySuggestedPatch,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("一键应用检测到的能力与兼容参数", "Apply detected capabilities & compat fixes"))
                        }
                    }

                    TextButton(
                        onClick = {
                            val summary = buildString {
                                appendLine("DSHN Model Config Test: ${report.targetLabel} / ${report.modelId}")
                                appendLine("Base URL: ${report.baseUrl}")
                                appendLine("Total: ${report.totalLatencyMs} ms")
                                for (c in report.checks) {
                                    appendLine("[${c.status}] ${if (isZh) c.titleZh else c.titleEn} (${c.latencyMs}ms): ${if (isZh) c.detailZh else c.detailEn}")
                                }
                            }
                            onCopyReport(summary)
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("复制诊断报告", "Copy report"))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("关闭", "Close")) }
        },
        confirmButton = {
            val testStatus = resolveConfigTestStatus(
                running = state.running,
                hasReport = state.report != null,
                passed = state.report?.allCorePassed == true
            )
            DshnConfigTestButton(
                status = testStatus,
                enabled = state.modelId.isNotBlank(),
                idleLabel = tr("开始测试", "Run test"),
                successLabel = tr("可用", "OK"),
                failedLabel = tr("重试测试", "Retry"),
                latencyMs = state.report?.totalLatencyMs,
                onClick = onRunTest,
                modifier = Modifier.testTag("model_tester_run_button")
            )
        }
    )
}
