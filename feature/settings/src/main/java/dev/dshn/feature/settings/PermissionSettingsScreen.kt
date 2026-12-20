package dev.dshn.feature.settings

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GppGood
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.data.AcpApprovalPolicy
import dev.dshn.app.data.PermissionTier
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.acpApprovalPolicyLabel
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tierLabel
import dev.dshn.core.ui.tr

@Composable
fun PermissionSettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val semantic = LocalDshnColors.current
    var cwd by remember(settings.defaultCwd) { mutableStateOf(settings.defaultCwd) }
    var bind by remember(settings.extraWorkspaceBindHostPath) { mutableStateOf(settings.extraWorkspaceBindHostPath.orEmpty()) }

    SecondaryScaffold(
        title = tr("执行权限与工作目录", "Permissions & workspace"),
        onBack = onBack
    ) { inner ->
        SettingsList(inner) {
            // 1. Execution Tier (clean single grouped card instead of 3 separate heavy cards)
            item {
                val tiers = listOf(
                    PermissionTier.READ_ONLY,
                    PermissionTier.WORKSPACE_WRITE,
                    PermissionTier.DANGER_FULL_ACCESS
                )
                SettingsGroup(
                    tr("执行权限", "Execution tier"),
                    footer = tr("切换权限等级后需要重启运行环境生效。", "Restart the runtime after switching execution tiers.")
                ) {
                    tiers.forEachIndexed { idx, tier ->
                        if (idx > 0) SettingsDivider(indent = 46.dp)
                        val danger = tier == PermissionTier.DANGER_FULL_ACCESS
                        CompactChoiceRow(
                            title = tierLabel(tier),
                            subtitle = when (tier) {
                                PermissionTier.READ_ONLY -> tr("仅读取文件，不可修改或执行命令", "Read files only; no edits or shell")
                                PermissionTier.WORKSPACE_WRITE -> tr("可读写工作区；命令与越界访问需授权", "Read/write workspace; shell asks for approval")
                                PermissionTier.DANGER_FULL_ACCESS -> tr("可直接在容器内执行命令与读写文件", "Direct container shell & file access")
                            },
                            icon = when (tier) {
                                PermissionTier.READ_ONLY -> Icons.Rounded.Visibility
                                PermissionTier.WORKSPACE_WRITE -> Icons.Rounded.Folder
                                PermissionTier.DANGER_FULL_ACCESS -> Icons.Rounded.Terminal
                            },
                            accent = if (danger) semantic.warning else MaterialTheme.colorScheme.primary,
                            badge = if (tier == PermissionTier.WORKSPACE_WRITE) tr("默认", "Default") else null,
                            selected = settings.permissionMode == tier,
                            testTag = "permission_tier_${tier.name.lowercase()}",
                            onClick = { vm.setPermissionTier(tier) }
                        )
                    }
                }
            }

            // 2. Tool Approval Policy (clean single grouped card)
            item {
                val policies = listOf(
                    AcpApprovalPolicy.REMEMBER_IN_SESSION,
                    AcpApprovalPolicy.AUTO_APPROVE_ALL,
                    AcpApprovalPolicy.ASK_EVERY_TIME
                )
                SettingsGroup(
                    tr("工具授权确认", "Tool approval prompts"),
                    footer = tr("立即生效，也可在对话输入框底部随时切换。", "Applies immediately; also switchable in the chat composer.")
                ) {
                    policies.forEachIndexed { idx, policy ->
                        if (idx > 0) SettingsDivider(indent = 46.dp)
                        val isAuto = policy == AcpApprovalPolicy.AUTO_APPROVE_ALL
                        CompactChoiceRow(
                            title = acpApprovalPolicyLabel(policy),
                            subtitle = when (policy) {
                                AcpApprovalPolicy.REMEMBER_IN_SESSION -> tr("首次弹窗后可记住本对话免确认", "Prompt once, then optionally remember per chat")
                                AcpApprovalPolicy.AUTO_APPROVE_ALL -> tr("自动放行工具请求，适合连续编码", "Auto-approve tool requests without prompts")
                                AcpApprovalPolicy.ASK_EVERY_TIME -> tr("不记住授权，每次操作均弹窗确认", "Prompt on every tool approval request")
                            },
                            icon = when (policy) {
                                AcpApprovalPolicy.REMEMBER_IN_SESSION -> Icons.Rounded.GppGood
                                AcpApprovalPolicy.AUTO_APPROVE_ALL -> Icons.Rounded.FlashOn
                                AcpApprovalPolicy.ASK_EVERY_TIME -> Icons.Rounded.Shield
                            },
                            accent = if (isAuto) semantic.warning else MaterialTheme.colorScheme.primary,
                            selected = settings.acpApprovalPolicy == policy,
                            testTag = "acp_approval_policy_${policy.name.lowercase()}",
                            onClick = { vm.setAcpApprovalPolicy(policy) }
                        )
                    }
                }
            }

            // 3. Workspace Paths (compact DshnTextField inputs)
            item {
                SettingsGroup(
                    tr("工作目录", "Workspace"),
                    footer = tr("宿主机目录挂载到容器内 /mnt/workspace，修改后需重启环境。", "Host folder mounts at /mnt/workspace; restart runtime after changes.")
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DshnTextField(
                            value = cwd,
                            onValueChange = { cwd = it },
                            label = tr("新对话默认目录（容器内）", "Default chat folder (container)"),
                            placeholder = "/root",
                            monospace = true
                        )
                        DshnTextField(
                            value = bind,
                            onValueChange = { bind = it },
                            label = tr("映射宿主机目录（选填）", "Mount host folder (optional)"),
                            placeholder = tr("留空不映射，例如 /sdcard/Download", "Leave empty for none"),
                            monospace = true
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            OutlinedButton(
                                onClick = { vm.restartRuntime() },
                                shape = DshnShape.S,
                                modifier = Modifier.testTag("settings_restart_runtime_button")
                            ) { Text(tr("重启环境", "Restart")) }
                            Button(
                                onClick = { vm.saveWorkspaceSettings(cwd, bind) },
                                shape = DshnShape.S,
                                modifier = Modifier.testTag("settings_save_workspace_button")
                            ) { Text(tr("保存", "Save")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactChoiceRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    testTag: String,
    badge: String? = null,
    onClick: () -> Unit
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScaleLarge)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                role = Role.RadioButton
            ) {
                DshnHaptics.tick(view)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 11.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    StatusPill(badge, PillTone.INFO)
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = tr("已选择", "Selected"),
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Spacer(Modifier.size(20.dp))
        }
    }
}
