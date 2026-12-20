package dev.dshn.feature.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.dshn.app.runtime.AcpApprovalGrantScope
import dev.dshn.app.runtime.AcpPermissionApprovalStore
import dev.dshn.app.runtime.PendingAcpPermissionUi
import dev.dshn.app.runtime.UserQuestionAnswer
import dev.dshn.app.runtime.UserQuestionRequest
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.components.ApprovalCustomOption
import dev.dshn.core.ui.components.ApprovalMoreOption
import dev.dshn.core.ui.components.ApprovalRiskClassifier
import dev.dshn.core.ui.components.DshnApprovalSheet
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.tr
import dev.dshn.core.ui.DshnShape

@Composable
private fun permissionOptionLabel(kind: String?, fallback: String): String = when (kind) {
    "allow_once" -> tr("允许本次", "Allow once")
    "allow_always" -> tr("总是允许", "Always allow")
    "reject_once" -> tr("拒绝", "Reject")
    "reject_always" -> tr("总是拒绝", "Always reject")
    else -> fallback
}

private val WORKDIR_PREFIX_REGEX = Regex("^\\[[^\\]]+\\]\\s*")

@Composable
fun AcpPermissionDialog(
    req: PendingAcpPermissionUi,
    sessionLabel: String? = null,
    onSelect: (optionId: String, grantScope: AcpApprovalGrantScope) -> Unit,
    onCancel: () -> Unit
) {
    val allowOptionId = AcpPermissionApprovalStore.pickAllowOptionId(req.options)
    val rejectOptionId = AcpPermissionApprovalStore.pickRejectOptionId(req.options)
    val toolName = req.toolName?.takeIf { it.isNotBlank() }

    val fallbackTitle = req.title?.takeIf { it.isNotBlank() }
    val codeText = when {
        req.commandOrTarget.isNotBlank() -> req.commandOrTarget
        req.rawInputPreview.isNotBlank() -> req.rawInputPreview
        fallbackTitle != null -> fallbackTitle
        else -> tr("工具调用", "Tool call") + " ${req.toolCallId.orEmpty()}"
    }
    val heading = req.actionSummary.ifBlank {
        tr("DSH 请求执行操作", "DSH wants to run an action")
    }

    val effectiveCommand = req.rawCommand ?: req.commandOrTarget
        .takeIf { it.isNotBlank() }
        ?.let { WORKDIR_PREFIX_REGEX.replaceFirst(it, "") }
    val risk = remember(req.requestId, req.toolKind, toolName, effectiveCommand, req.requestedSandboxMode, req.rawInputPreview) {
        ApprovalRiskClassifier.classify(
            toolKind = req.toolKind,
            toolName = toolName,
            command = effectiveCommand,
            requestedSandboxMode = req.requestedSandboxMode,
            rawInputPreview = req.rawInputPreview
        )
    }

    val moreOptions = if (allowOptionId != null) {
        buildList {
            if (toolName != null) {
                add(
                    ApprovalMoreOption(
                        label = tr("本对话仅允许「$toolName」", "Allow \"$toolName\" in this chat"),
                        testTag = "acp_permission_allow_tool",
                        onClick = { onSelect(allowOptionId, AcpApprovalGrantScope.TOOL_IN_SESSION) }
                    )
                )
            }
            add(
                ApprovalMoreOption(
                    label = tr("允许并本对话免确认", "Allow for this chat"),
                    testTag = "acp_permission_allow_session",
                    onClick = { onSelect(allowOptionId, AcpApprovalGrantScope.ALL_IN_SESSION) }
                )
            )
            add(
                ApprovalMoreOption(
                    label = tr("始终自动允许（所有对话）", "Auto-allow all chats"),
                    testTag = "acp_permission_allow_always_global",
                    isWarning = true,
                    onClick = { onSelect(allowOptionId, AcpApprovalGrantScope.ALWAYS_ALL_CHATS) }
                )
            )
        }
    } else {
        emptyList()
    }

    val customOptions = if (allowOptionId == null) {
        req.options.sortedBy {
            when (it.kind) {
                "allow_once" -> 0
                "allow_always" -> 1
                "reject_once" -> 2
                "reject_always" -> 3
                else -> 4
            }
        }.map { opt ->
            val label = permissionOptionLabel(opt.kind, opt.name)
            when {
                opt.kind == "allow_once" -> ApprovalCustomOption(
                    label = label,
                    isPrimaryAllow = true,
                    testTag = "acp_permission_allow_once",
                    onClick = { onSelect(opt.optionId, AcpApprovalGrantScope.ONCE) }
                )
                opt.kind?.startsWith("allow") == true -> ApprovalCustomOption(
                    label = label,
                    isSecondaryAllow = true,
                    onClick = { onSelect(opt.optionId, AcpApprovalGrantScope.ALL_IN_SESSION) }
                )
                else -> ApprovalCustomOption(
                    label = label,
                    onClick = { onSelect(opt.optionId, AcpApprovalGrantScope.ONCE) }
                )
            }
        }
    } else {
        emptyList()
    }

    DshnApprovalSheet(
        requestKey = req.requestId,
        risk = risk,
        title = heading,
        codeText = codeText,
        onCancel = onCancel,
        sessionLabel = sessionLabel,
        toolName = toolName,
        requestedSandboxMode = req.requestedSandboxMode,
        justification = req.justification,
        hasStandardAllow = allowOptionId != null,
        hasStandardReject = rejectOptionId != null,
        onAllowOnce = allowOptionId?.let { id -> { onSelect(id, AcpApprovalGrantScope.ONCE) } },
        onReject = rejectOptionId?.let { id -> { onSelect(id, AcpApprovalGrantScope.ONCE) } },
        moreOptions = moreOptions,
        customOptions = customOptions
    )
}

@Composable
fun UserQuestionDialog(
    req: UserQuestionRequest,
    sessionLabel: String? = null,
    onSubmit: (List<UserQuestionAnswer>) -> Unit,
    onCancel: () -> Unit
) {
    val selections = remember(req.requestId) { mutableStateMapOf<String, Set<String>>() }
    val customAnswers = remember(req.requestId) { mutableStateMapOf<String, String>() }

    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(tr("DSH 需要你的选择", "DSH has a question")) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (!sessionLabel.isNullOrBlank()) {
                    StatusPill(
                        text = tr("对话：$sessionLabel", "Chat: $sessionLabel"),
                        tone = PillTone.INFO,
                        showDot = true
                    )
                }
                for (q in req.questions) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!q.header.isNullOrBlank()) {
                            Text(q.header!!, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(q.question, style = MaterialTheme.typography.titleSmall)
                        if (!q.detail.isNullOrBlank()) {
                            Text(q.detail!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val cur = selections[q.id].orEmpty()
                        for (opt in q.options) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DshnShape.S)
                                    .clickable {
                                        selections[q.id] = if (q.multiSelect) {
                                            if (opt.label in cur) cur - opt.label else cur + opt.label
                                        } else {
                                            setOf(opt.label)
                                        }
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (q.multiSelect) {
                                    Checkbox(checked = opt.label in cur, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                                } else {
                                    RadioButton(selected = opt.label in cur, onClick = null, modifier = Modifier.padding(8.dp))
                                }
                                Column {
                                    Text(opt.label, style = MaterialTheme.typography.bodyMedium)
                                    if (!opt.description.isNullOrBlank()) {
                                        Text(
                                            opt.description!!,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        DshnTextField(
                            value = customAnswers[q.id].orEmpty(),
                            onValueChange = { customAnswers[q.id] = it },
                            placeholder = tr("补充说明（选填）", "Custom answer (optional)"),
                            singleLine = false,
                            maxLines = 3
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val answers = req.questions.map { q ->
                        UserQuestionAnswer(
                            id = q.id,
                            selected = selections[q.id].orEmpty().toList(),
                            custom = customAnswers[q.id]?.takeIf { it.isNotBlank() }
                        )
                    }
                    onSubmit(answers)
                },
                modifier = Modifier.testTag("user_question_submit")
            ) { Text(tr("提交", "Submit")) }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("user_question_skip")) {
                Text(tr("跳过", "Skip"))
            }
        }
    )
}

@Composable
internal fun NewChatInDirDialog(
    initial: String,
    hasWorkspaceBind: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var dir by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
        title = { Text(tr("在指定目录新建对话", "New chat in folder")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    tr("DSH 会把这个容器内目录作为工作目录。", "DSH will use this container folder as its working directory."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DshnTextField(
                    value = dir,
                    onValueChange = { dir = it },
                    label = tr("容器内路径", "Container path"),
                    placeholder = "/root",
                    monospace = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val presets = buildList {
                        add("/root")
                        if (hasWorkspaceBind) add("/mnt/workspace")
                        add("/tmp")
                    }
                    for (p in presets) {
                        DshnFilterChip(
                            selected = dir.trim() == p,
                            onClick = { dir = p },
                            label = p
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(dir.trim().ifEmpty { "/root" }) }) { Text(tr("新建", "Create")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } }
    )
}
