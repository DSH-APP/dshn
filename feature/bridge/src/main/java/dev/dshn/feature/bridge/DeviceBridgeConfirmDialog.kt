package dev.dshn.feature.bridge

import androidx.compose.runtime.Composable
import dev.dshn.app.bridge.BridgeConfirmDecision
import dev.dshn.app.bridge.DeviceBridgeMcpServer
import dev.dshn.app.bridge.PendingBridgeConfirmation
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.components.ApprovalMoreOption
import dev.dshn.core.ui.components.ApprovalRiskAssessment
import dev.dshn.core.ui.components.ApprovalRiskLevel
import dev.dshn.core.ui.components.DshnApprovalSheet
import dev.dshn.core.ui.tr

@Composable
internal fun bridgeCapabilityGroupLabel(group: String): String = when (group) {
    DeviceBridgeMcpServer.GROUP_VIRTUAL_DISPLAY -> tr("后台虚拟屏", "Virtual display")
    DeviceBridgeMcpServer.GROUP_SCREEN_CONTROL -> tr("屏幕操控", "Screen control")
    DeviceBridgeMcpServer.GROUP_ADB -> tr("无线 ADB", "Wireless ADB")
    DeviceBridgeMcpServer.GROUP_ROOT_READONLY -> tr("只读 Root", "Read-only Root")
    else -> group
}

/**
 * Classifies a device-bridge confirmation into the unified DSHN approval risk tiers (§11.4):
 * Root, ADB, screen control, and non-rememberable actions always require 900 ms hold-to-approve.
 */
internal fun classifyBridgeConfirmationRisk(req: PendingBridgeConfirmation): ApprovalRiskAssessment = when {
    req.isRootAction -> ApprovalRiskAssessment(
        level = ApprovalRiskLevel.HIGH,
        reasonZh = "高风险 · 宿主机 Root (uid=0)",
        reasonEn = "High risk · Host Root (uid=0)"
    )
    req.capabilityGroup == DeviceBridgeMcpServer.GROUP_ADB -> ApprovalRiskAssessment(
        level = ApprovalRiskLevel.HIGH,
        reasonZh = "高风险 · 无线 ADB 命令",
        reasonEn = "High risk · Wireless ADB"
    )
    req.capabilityGroup == DeviceBridgeMcpServer.GROUP_SCREEN_CONTROL -> ApprovalRiskAssessment(
        level = ApprovalRiskLevel.HIGH,
        reasonZh = "高风险 · 屏幕操控",
        reasonEn = "High risk · Screen control"
    )
    !req.canRemember -> ApprovalRiskAssessment(
        level = ApprovalRiskLevel.HIGH,
        reasonZh = "高风险 · 受保护设备操作",
        reasonEn = "High risk · Protected device action"
    )
    else -> ApprovalRiskAssessment(
        level = ApprovalRiskLevel.MEDIUM,
        reasonZh = "中风险 · 设备桥操作",
        reasonEn = "Medium risk · Device bridge action"
    )
}

@Composable
fun DeviceBridgeConfirmDialog(
    req: PendingBridgeConfirmation,
    onDecision: (BridgeConfirmDecision) -> Unit
) {
    val isRoot = req.isRootAction
    val groupLabel = bridgeCapabilityGroupLabel(req.capabilityGroup)
    val risk = classifyBridgeConfirmationRisk(req)

    val warningText = if (!req.canRemember && isRoot) {
        tr(
            "该高危 Root 命令受安全策略强制保护，每次执行均需按住确认。",
            "This privileged Root command requires mandatory hold confirmation under current security policy."
        )
    } else {
        tr(
            "屏幕上来自其他应用的内容可能包含诱导指令。请确认这个操作确实是你想让 DSH 做的。",
            req.promptInjectionWarning
        )
    }

    val moreOptions = if (req.canRemember) {
        listOf(
            ApprovalMoreOption(
                label = tr("允许并免确认「$groupLabel」", "Allow \"$groupLabel\" this session"),
                testTag = "bridge_confirm_allow_group_button"
            ) { onDecision(BridgeConfirmDecision.ALLOW_GROUP_FOR_SESSION) },
            ApprovalMoreOption(
                label = tr("本次运行允许全部设备操作", "Allow all device actions this session"),
                testTag = "bridge_confirm_allow_all_button",
                isWarning = true
            ) { onDecision(BridgeConfirmDecision.ALLOW_ALL_FOR_SESSION) }
        )
    } else {
        emptyList()
    }

    DshnApprovalSheet(
        requestKey = req.id,
        risk = risk,
        title = req.summary.ifBlank {
            if (isRoot) tr("确认以 Root 身份执行", "Confirm Root (uid=0) action")
            else tr("确认设备操作", "Confirm device action")
        },
        codeText = req.detail,
        toolName = req.tool,
        extraBadgeText = if (isRoot) tr("宿主机超级用户", "Host superuser") else null,
        extraBadgeTone = PillTone.ERROR,
        warningBannerText = warningText,
        warningBannerTone = if (isRoot) PillTone.ERROR else PillTone.WARNING,
        onAllowOnce = { onDecision(BridgeConfirmDecision.ALLOW_ONCE) },
        onReject = { onDecision(BridgeConfirmDecision.DENY) },
        onCancel = { onDecision(BridgeConfirmDecision.DENY) },
        moreOptions = moreOptions,
        allowOnceTestTag = "bridge_confirm_allow_button",
        rejectTestTag = "bridge_confirm_deny_button",
        showCancelButton = false
    )
}
