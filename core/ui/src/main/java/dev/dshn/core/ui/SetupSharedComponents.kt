package dev.dshn.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GppGood
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.dshn.app.data.AcpApprovalPolicy
import dev.dshn.app.data.PermissionTier
import dev.dshn.core.ui.components.DshnSecretField
import dev.dshn.core.ui.components.DshnSelfCheckItem
import dev.dshn.core.ui.components.DshnSelfCheckRow
import dev.dshn.core.ui.components.DshnSetupProgress
import dev.dshn.core.ui.components.SelfCheckStatus
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import java.util.Locale

data class EnvCheckUi(
    val title: String,
    val detail: String,
    val ok: Boolean,
    val warn: Boolean = false
)

@Composable
fun buildEnvironmentChecks(
    rootfsReady: Boolean,
    nodeVersion: String,
    nodeCompatible: Boolean,
    dshVersion: String,
    dshAtTarget: Boolean,
    targetDshVersion: String,
    assetBundleHash: String
): List<EnvCheckUi> {
    val nodeOk = nodeVersion.isNotBlank() && nodeCompatible
    val dshInstalled = dshVersion.isNotBlank()
    return listOf(
        EnvCheckUi(
            tr("Ubuntu 运行环境", "Ubuntu environment"),
            if (rootfsReady) tr("已就绪", "Ready") else tr("未找到", "Not found"),
            rootfsReady
        ),
        EnvCheckUi(
            "Node.js",
            when {
                nodeVersion.isBlank() -> tr("未检测到", "Not detected")
                nodeOk -> nodeVersion
                else -> tr("$nodeVersion（需要 ≥ 24.9）", "$nodeVersion (needs ≥ 24.9)")
            },
            nodeOk
        ),
        EnvCheckUi(
            "DeepSeek Harness",
            when {
                !dshInstalled -> tr("未安装", "Not installed")
                dshAtTarget -> dshVersion
                else -> tr(
                    "$dshVersion（建议更新到 $targetDshVersion）",
                    "$dshVersion (update to $targetDshVersion recommended)"
                )
            },
            dshInstalled,
            warn = dshInstalled && !dshAtTarget
        ),
        EnvCheckUi(
            tr("桥接组件", "Bridge components"),
            if (assetBundleHash.isNotBlank()) tr("已同步", "Synced") else tr("等待运行环境", "Waiting for runtime"),
            assetBundleHash.isNotBlank()
        )
    )
}

@Composable
fun BundledEnvProgressCard(
    stageIndex: Int,
    stageCount: Int,
    stageLabelZh: String,
    stageLabelEn: String,
    bytesDone: Long,
    totalBytes: Long,
    fraction: Float,
    modifier: Modifier = Modifier
) {
    val semantic = LocalDshnColors.current
    val doneMb = bytesDone / (1024f * 1024f)
    val totalMb = totalBytes / (1024f * 1024f)
    val stageText = tr(stageLabelZh, stageLabelEn).ifBlank {
        tr("正在解压内置运行环境…", "Unpacking bundled runtime…")
    }
    val detailLine = buildString {
        if (stageCount > 0) append("$stageIndex/$stageCount · ")
        append(stageText)
        if (totalBytes > 1024L * 1024L) {
            append(" · ")
            append(String.format(Locale.US, "%.0f / %.0f MB", doneMb, totalMb))
        }
    }
    Surface(
        shape = DshnShape.L,
        color = semantic.heroBg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = modifier.fillMaxWidth()
    ) {
        DshnSetupProgress(
            title = tr("正在初始化内置环境", "Initializing bundled runtime"),
            fraction = fraction,
            detail = detailLine,
            indeterminate = totalBytes <= 0L,
            modifier = Modifier.padding(DshnSpace.X4)
        )
    }
}

@Composable
fun CheckRow(c: EnvCheckUi, checking: Boolean, multilineDetail: Boolean = false) {
    val status = when {
        checking -> SelfCheckStatus.Running
        c.ok && c.warn -> SelfCheckStatus.Warn
        c.ok -> SelfCheckStatus.Passed
        else -> SelfCheckStatus.Failed
    }
    DshnSelfCheckRow(
        item = DshnSelfCheckItem(
            id = c.title,
            title = c.title,
            detail = c.detail,
            status = status
        ),
        multilineDetail = multilineDetail
    )
}

/** Step-by-step instructions for pushing the Ubuntu rootfs with a computer (manual bootstrap path). */
@Composable
fun RootfsPrepGuide(
    targetDshVersion: String,
    requiredAllowScripts: String,
    onCopy: (String) -> Unit
) {
    val pkg = LocalContext.current.packageName
    val push = "adb push ubuntu-24.04-server-cloudimg-arm64-root.tar /data/local/tmp/"
    val extract = "adb shell run-as $pkg mkdir -p files/linux/ubuntu\n" +
        "adb shell run-as $pkg tar -xf /data/local/tmp/ubuntu-24.04-server-cloudimg-arm64-root.tar -C files/linux/ubuntu"
    val dsh = "npm install -g --allow-scripts=$requiredAllowScripts @deepseek-ai/dsh@$targetDshVersion"
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GuideStep(1, tr("下载 Ubuntu 24.04 arm64 根文件系统，并核对官方 SHA256。", "Download the Ubuntu 24.04 arm64 root filesystem and verify its official SHA256."))
        GuideStep(2, tr("用数据线连接电脑，开启 USB 调试，推送到手机：", "Connect via USB with debugging on, then push it:"))
        CopyableCodeBox(push, onCopy = { onCopy(push) })
        GuideStep(3, tr("解压到 DSHN 的私有目录：", "Extract into DSHN's private folder:"))
        CopyableCodeBox(extract, onCopy = { onCopy(extract) })
        GuideStep(4, tr("把 Node.js 24 放到容器的 /opt/node24，然后在 DSHN 终端里安装 DSH：", "Place Node.js 24 at /opt/node24 in the container, then install DSH from the DSHN terminal:"))
        CopyableCodeBox(dsh, onCopy = { onCopy(dsh) })
        GuideStep(5, tr("回到这里点「重新检测」。", "Come back and tap \"Check again\"."))
    }
}

@Composable
private fun GuideStep(n: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(22.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text("$n", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun ApiKeyField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = "API Key"
) {
    val trimmed = value.trim()
    val looksOdd = trimmed.isNotEmpty() && !trimmed.startsWith("sk-")
    DshnSecretField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = "sk-…",
        supportingText = if (looksOdd) {
            {
                Text(
                    tr("DeepSeek 的 Key 通常以 sk- 开头，请确认是否粘贴正确", "DeepSeek keys usually start with sk-"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else null,
        inputTestTag = "api_key_input",
        modifier = modifier
    )
}

@Composable
fun tierLabel(tier: PermissionTier): String = when (tier) {
    PermissionTier.READ_ONLY -> tr("只读", "Read only")
    PermissionTier.WORKSPACE_WRITE -> tr("工作区可写", "Workspace write")
    PermissionTier.DANGER_FULL_ACCESS -> tr("完全访问", "Full access")
}

@Composable
private fun tierDescription(tier: PermissionTier): String = when (tier) {
    PermissionTier.READ_ONLY -> tr(
        "只能查看文件，不能修改，也不能运行命令。适合让它帮你读代码、解释问题。",
        "Can read files only — no edits, no commands. Good for reviewing and explaining."
    )
    PermissionTier.WORKSPACE_WRITE -> tr(
        "可以在工作目录中读写文件；超出范围或执行 bash 命令时会请求你授权，授权后可选择本对话免重复弹窗。",
        "Can read and write files in the workspace. Escalated actions or bash commands ask for approval once and can be remembered per chat."
    )
    PermissionTier.DANGER_FULL_ACCESS -> tr(
        "可以在容器里直接运行 bash 命令，能完成大多数编程任务。容器不是安全沙箱，请只交给它你信任的任务。",
        "Can run bash directly in the container — needed for most coding tasks. The container is not a security sandbox."
    )
}

/** Selectable cards for the three DSH execution tiers. */
@Composable
fun PermissionTierCards(selected: PermissionTier, onSelect: (PermissionTier) -> Unit) {
    val semantic = LocalDshnColors.current
    val timing = currentMotionTiming()
    val view = LocalView.current
    val order = listOf(PermissionTier.READ_ONLY, PermissionTier.WORKSPACE_WRITE, PermissionTier.DANGER_FULL_ACCESS)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (tier in order) {
            val isSel = selected == tier
            val danger = tier == PermissionTier.DANGER_FULL_ACCESS
            val accent = if (danger) semantic.warning else MaterialTheme.colorScheme.primary
            val interactionSource = remember { MutableInteractionSource() }
            val bg by animateColorAsState(
                targetValue = if (isSel) (if (danger) semantic.warningContainer else semantic.heroBg) else MaterialTheme.colorScheme.surface,
                animationSpec = timing.tween(DshnMotion.Short),
                label = "tierBg_${tier.name}"
            )
            val border by animateColorAsState(
                targetValue = if (isSel) accent else semantic.cardBorder,
                animationSpec = timing.tween(DshnMotion.Short),
                label = "tierBorder_${tier.name}"
            )
            Surface(
                onClick = {
                    DshnHaptics.tick(view)
                    onSelect(tier)
                },
                interactionSource = interactionSource,
                shape = DshnShape.L,
                color = bg,
                border = BorderStroke(if (isSel) 1.5.dp else 1.dp, border),
                modifier = Modifier
                    .fillMaxWidth()
                    .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScaleLarge)
                    .testTag("permission_tier_${tier.name.lowercase()}")
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                    RadioButton(selected = isSel, onClick = null, modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                when (tier) {
                                    PermissionTier.READ_ONLY -> Icons.Rounded.Visibility
                                    PermissionTier.WORKSPACE_WRITE -> Icons.Rounded.Folder
                                    PermissionTier.DANGER_FULL_ACCESS -> Icons.Rounded.Terminal
                                },
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(tierLabel(tier), style = MaterialTheme.typography.titleMedium)
                            if (tier == PermissionTier.WORKSPACE_WRITE) {
                                Spacer(Modifier.width(8.dp))
                                StatusPill(tr("默认", "Default"), PillTone.INFO)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            tierDescription(tier),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun acpApprovalPolicyLabel(policy: AcpApprovalPolicy): String = when (policy) {
    AcpApprovalPolicy.REMEMBER_IN_SESSION -> tr("本对话授权后免确认", "Remember per chat")
    AcpApprovalPolicy.AUTO_APPROVE_ALL -> tr("始终自动允许", "Auto-allow all")
    AcpApprovalPolicy.ASK_EVERY_TIME -> tr("每次都弹窗确认", "Ask every time")
}

@Composable
private fun acpApprovalPolicyDescription(policy: AcpApprovalPolicy): String = when (policy) {
    AcpApprovalPolicy.REMEMBER_IN_SESSION -> tr(
        "首次请求操作时弹窗，你可以一键选择「本对话免确认」或「仅允许该工具」，之后不再重复弹窗。",
        "Prompts once, then lets you trust the tool or the whole chat so you aren't interrupted repeatedly."
    )
    AcpApprovalPolicy.AUTO_APPROVE_ALL -> tr(
        "跳过工具执行授权弹窗，DSH 请求操作时自动放行，适合连续编码与自动化任务。",
        "Skips tool permission prompts and auto-approves requests immediately — ideal for continuous coding tasks."
    )
    AcpApprovalPolicy.ASK_EVERY_TIME -> tr(
        "最严格模式：不记住历史授权，每次工具提权或敏感调用都弹出确认框。",
        "Strictest mode: never remembers prior grants; every tool approval request prompts again."
    )
}

/** Selectable cards for the ACP tool approval prompt policy. */
@Composable
fun AcpApprovalPolicyCards(selected: AcpApprovalPolicy, onSelect: (AcpApprovalPolicy) -> Unit) {
    val semantic = LocalDshnColors.current
    val timing = currentMotionTiming()
    val view = LocalView.current
    val order = listOf(
        AcpApprovalPolicy.REMEMBER_IN_SESSION,
        AcpApprovalPolicy.AUTO_APPROVE_ALL,
        AcpApprovalPolicy.ASK_EVERY_TIME
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (policy in order) {
            val isSel = selected == policy
            val isAuto = policy == AcpApprovalPolicy.AUTO_APPROVE_ALL
            val accent = if (isAuto) semantic.warning else MaterialTheme.colorScheme.primary
            val interactionSource = remember { MutableInteractionSource() }
            val bg by animateColorAsState(
                targetValue = if (isSel) (if (isAuto) semantic.warningContainer else semantic.heroBg) else MaterialTheme.colorScheme.surface,
                animationSpec = timing.tween(DshnMotion.Short),
                label = "policyBg_${policy.name}"
            )
            val border by animateColorAsState(
                targetValue = if (isSel) accent else semantic.cardBorder,
                animationSpec = timing.tween(DshnMotion.Short),
                label = "policyBorder_${policy.name}"
            )
            Surface(
                onClick = {
                    DshnHaptics.tick(view)
                    onSelect(policy)
                },
                interactionSource = interactionSource,
                shape = DshnShape.L,
                color = bg,
                border = BorderStroke(if (isSel) 1.5.dp else 1.dp, border),
                modifier = Modifier
                    .fillMaxWidth()
                    .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScaleLarge)
                    .testTag("acp_approval_policy_${policy.name.lowercase()}")
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                    RadioButton(selected = isSel, onClick = null, modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                when (policy) {
                                    AcpApprovalPolicy.REMEMBER_IN_SESSION -> Icons.Rounded.GppGood
                                    AcpApprovalPolicy.AUTO_APPROVE_ALL -> Icons.Rounded.FlashOn
                                    AcpApprovalPolicy.ASK_EVERY_TIME -> Icons.Rounded.Shield
                                },
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(acpApprovalPolicyLabel(policy), style = MaterialTheme.typography.titleMedium)
                            if (policy == AcpApprovalPolicy.REMEMBER_IN_SESSION) {
                                Spacer(Modifier.width(8.dp))
                                StatusPill(tr("推荐", "Recommended"), PillTone.INFO)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            acpApprovalPolicyDescription(policy),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
