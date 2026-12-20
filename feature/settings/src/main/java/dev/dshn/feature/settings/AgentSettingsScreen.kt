package dev.dshn.feature.settings

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.data.AgentProfile
import dev.dshn.app.data.AgentProfileTemplates
import dev.dshn.app.data.AgentRuntimeKind
import dev.dshn.app.data.formatArgvLine
import dev.dshn.app.data.formatEnvLines
import dev.dshn.app.data.newCustomAgentProfileId
import dev.dshn.app.data.parseArgvLine
import dev.dshn.app.data.parseEnvLines
import dev.dshn.app.data.resolveActiveAgentProfile
import dev.dshn.app.data.resolveAllAgentProfiles
import dev.dshn.app.data.validateAgentProfile
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnSecretField
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr

@Composable
fun AgentSettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val secretMasks by vm.agentSecretMasks.collectAsStateWithLifecycle()

    val allProfiles = remember(settings.customAgentProfiles) {
        resolveAllAgentProfiles(settings.customAgentProfiles)
    }
    val activeProfile = remember(settings.activeAgentProfileId, settings.customAgentProfiles) {
        resolveActiveAgentProfile(settings.activeAgentProfileId, settings.customAgentProfiles)
    }

    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var editingProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingProfile by remember { mutableStateOf<AgentProfile?>(null) }

    SecondaryScaffold(
        title = tr("Agent 引擎", "Agent engine"),
        subtitle = tr("默认使用内置 DSH，可切换其它支持 ACP stdio 的 Agent", "Built-in DSH by default; switch to any ACP stdio agent"),
        onBack = onBack
    ) { inner ->
        SettingsList(inner) {
            item {
                InfoBanner(
                    text = tr(
                        "切换 Agent 会自动重启容器运行时并新建会话。外部 ACP Agent（如 Codex、Claude Code、Gemini CLI）通过标准 ACP JSON-RPC stdio 通信；DSH 专属历史桥接、插件管理与上下文透视仅在内置 DSH 模式下可用。",
                        "Switching agents restarts the container runtime and starts a fresh session. External ACP agents communicate over standard ACP JSON-RPC stdio; DSH-specific history, plugins, and context inspection are available only with built-in DSH."
                    ),
                    tone = PillTone.INFO
                )
            }

            item {
                SettingsGroup(
                    title = tr("可用 Agent", "Available agents"),
                    headerAction = {
                        TextButton(
                            onClick = { showAddSheet = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("agent_add_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(tr("添加", "Add"), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                ) {
                    allProfiles.forEachIndexed { idx, profile ->
                        if (idx > 0) SettingsDivider(indent = 14.dp)
                        AgentProfileRow(
                            profile = profile,
                            selected = profile.id == activeProfile.id,
                            secretMask = secretMasks[profile.id],
                            onSelect = { vm.selectAgentProfile(profile.id) },
                            onEdit = if (!profile.isBuiltIn) ({ editingProfileId = profile.id }) else null,
                            onDelete = if (!profile.isBuiltIn) ({ deletingProfile = profile }) else null
                        )
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        AgentProfileFormSheet(
            existing = null,
            existingSecretMask = null,
            onSave = { profile, secret ->
                vm.saveCustomAgentProfile(profile, secret)
                showAddSheet = false
            },
            onClearSecret = {},
            onDismiss = { showAddSheet = false }
        )
    }

    val editingProfile = settings.customAgentProfiles.firstOrNull { it.id == editingProfileId }
    if (editingProfile != null) {
        AgentProfileFormSheet(
            existing = editingProfile,
            existingSecretMask = secretMasks[editingProfile.id],
            onSave = { profile, secret ->
                vm.saveCustomAgentProfile(profile, secret)
                editingProfileId = null
            },
            onClearSecret = { vm.clearAgentSecret(editingProfile.id) },
            onDismiss = { editingProfileId = null }
        )
    }

    deletingProfile?.let { target ->
        ConfirmDialog(
            title = tr("删除「${target.name}」？", "Delete \"${target.name}\"?"),
            text = tr(
                "将移除此 Agent 配置及其加密密钥。若当前正在使用它，会自动切回内置 DSH。",
                "Removes this agent profile and its encrypted key. If active, DSHN switches back to built-in DSH."
            ),
            confirmLabel = tr("删除", "Delete"),
            destructive = true,
            onConfirm = {
                vm.deleteCustomAgentProfile(target.id)
                deletingProfile = null
            },
            onDismiss = { deletingProfile = null }
        )
    }
}

@Composable
private fun AgentProfileRow(
    profile: AgentProfile,
    selected: Boolean,
    secretMask: String?,
    onSelect: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(interactionSource = interaction, pressedScale = DshnMotion.PressScaleLarge)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                role = Role.RadioButton
            ) {
                DshnHaptics.tick(view)
                onSelect()
            }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("agent_profile_${profile.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (profile.isBuiltIn) Icons.Rounded.SmartToy else Icons.Rounded.Terminal,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (profile.isBuiltIn) {
                    StatusPill(tr("默认 · 内置", "Built-in"), PillTone.INFO)
                } else {
                    StatusPill("ACP stdio", PillTone.NEUTRAL)
                }
            }
            val subtitle = buildString {
                if (profile.description.isNotBlank()) {
                    append(profile.description)
                } else {
                    append(profile.command)
                    if (profile.args.isNotEmpty()) append(" ").append(profile.args.joinToString(" "))
                }
                if (!profile.isBuiltIn && profile.secretEnvName.isNotBlank() && !secretMask.isNullOrBlank()) {
                    append(" · ${profile.secretEnvName}=$secretMask")
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = if (profile.isBuiltIn) FontFamily.Default else FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onEdit != null) {
            IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Edit, contentDescription = tr("编辑", "Edit"), modifier = Modifier.size(18.dp))
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = tr("删除", "Delete"),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = tr("当前使用", "Active"),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Spacer(Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AgentProfileFormSheet(
    existing: AgentProfile?,
    existingSecretMask: String?,
    onSave: (profile: AgentProfile, newSecret: String?) -> Unit,
    onClearSecret: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var command by rememberSaveable(existing?.id) { mutableStateOf(existing?.command.orEmpty()) }
    var argsText by rememberSaveable(existing?.id) { mutableStateOf(existing?.args?.let(::formatArgvLine).orEmpty()) }
    var cwd by rememberSaveable(existing?.id) { mutableStateOf(existing?.defaultCwd.orEmpty()) }
    var envText by rememberSaveable(existing?.id) { mutableStateOf(formatEnvLines(existing?.env.orEmpty())) }
    var secretEnvName by rememberSaveable(existing?.id) { mutableStateOf(existing?.secretEnvName.orEmpty()) }
    var secretValue by rememberSaveable(existing?.id) { mutableStateOf("") }
    var description by rememberSaveable(existing?.id) { mutableStateOf(existing?.description.orEmpty()) }

    val candidate = remember(existing?.id, name, command, argsText, cwd, envText, secretEnvName, description) {
        AgentProfile(
            id = existing?.id ?: "preview",
            name = name.trim(),
            kind = AgentRuntimeKind.CUSTOM_ACP_STDIO,
            command = command.trim(),
            args = parseArgvLine(argsText),
            env = parseEnvLines(envText),
            secretEnvName = secretEnvName.trim(),
            defaultCwd = cwd.trim().ifEmpty { null },
            description = description.trim()
        )
    }
    val validationError = remember(candidate) {
        if (name.isBlank() && command.isBlank()) null else validateAgentProfile(candidate)
    }
    val hasExistingSecret = !existingSecretMask.isNullOrBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (existing == null) tr("添加 ACP Agent", "Add ACP agent") else tr("编辑 ACP Agent", "Edit ACP agent"),
                style = MaterialTheme.typography.titleLarge
            )

            if (existing == null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (tpl in AgentProfileTemplates.ALL) {
                        val tplDescription = tr(tpl.descriptionZh, tpl.descriptionEn)
                        DshnFilterChip(
                            selected = tpl.command.isNotEmpty() && command == tpl.command && argsText == tpl.argsText,
                            onClick = {
                                name = tpl.name
                                command = tpl.command
                                argsText = tpl.argsText
                                secretEnvName = tpl.secretEnvName
                                description = tplDescription
                            },
                            label = tpl.chipLabel
                        )
                    }
                }
            }

            DshnTextField(
                value = name,
                onValueChange = { name = it },
                label = tr("显示名称", "Display name"),
                placeholder = "Codex (ACP)",
                inputTestTag = "agent_form_name_input"
            )
            DshnTextField(
                value = command,
                onValueChange = { command = it },
                label = tr("容器内可执行命令", "Container executable command"),
                placeholder = "/opt/node24/bin/npx",
                monospace = true,
                inputTestTag = "agent_form_command_input"
            )
            DshnTextField(
                value = argsText,
                onValueChange = { argsText = it },
                label = tr("启动参数（支持引号）", "Arguments (supports quotes)"),
                placeholder = "-y @zed-industries/codex-acp",
                monospace = true,
                inputTestTag = "agent_form_args_input"
            )
            DshnTextField(
                value = cwd,
                onValueChange = { cwd = it },
                label = tr("默认工作目录（选填）", "Default working directory (optional)"),
                placeholder = "/root",
                monospace = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false)
            )
            DshnTextField(
                value = envText,
                onValueChange = { envText = it },
                label = tr("环境变量（每行 KEY=VALUE，选填）", "Env vars (KEY=VALUE per line, optional)"),
                placeholder = "LOG_LEVEL=info",
                singleLine = false,
                maxLines = 4,
                monospace = true
            )
            DshnTextField(
                value = secretEnvName,
                onValueChange = { secretEnvName = it },
                label = tr("密钥环境变量名（选填）", "Secret env var name (optional)"),
                placeholder = "OPENAI_API_KEY",
                monospace = true
            )
            DshnSecretField(
                value = secretValue,
                onValueChange = { secretValue = it },
                label = if (existing != null && hasExistingSecret) {
                    tr("密钥值（当前 $existingSecretMask，留空不修改）", "Secret value (leave blank to keep $existingSecretMask)")
                } else {
                    tr("密钥值（Keystore 加密保存，不写入配置）", "Secret value (encrypted via Keystore)")
                },
                placeholder = "sk-...",
                inputTestTag = "agent_form_secret_input"
            )
            if (!validationError.isNullOrBlank()) {
                Text(
                    text = validationError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (existing != null && hasExistingSecret) {
                    TextButton(
                        onClick = onClearSecret,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text(tr("清除密钥", "Clear key")) }
                }
                TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) }
                FilledTonalButton(
                    enabled = name.isNotBlank() && command.isNotBlank() && validationError == null,
                    shape = DshnShape.S,
                    modifier = Modifier.testTag("agent_form_save_button"),
                    onClick = {
                        val finalProfile = candidate.copy(
                            id = existing?.id ?: newCustomAgentProfileId()
                        )
                        onSave(finalProfile, secretValue.trim().takeIf { it.isNotEmpty() })
                    }
                ) {
                    Text(if (existing == null) tr("添加", "Add") else tr("保存", "Save"))
                }
            }
        }
    }
}
