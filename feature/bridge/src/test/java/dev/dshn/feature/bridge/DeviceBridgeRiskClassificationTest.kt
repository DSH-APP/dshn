package dev.dshn.feature.bridge

import dev.dshn.app.bridge.DeviceBridgeMcpServer
import dev.dshn.app.bridge.PendingBridgeConfirmation
import dev.dshn.core.ui.components.ApprovalRiskLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceBridgeRiskClassificationTest {

    @Test
    fun rootActionIsAlwaysHighRisk() {
        val req = PendingBridgeConfirmation(
            id = "req-root",
            tool = "device_root_exec",
            summary = "Run id as root",
            detail = "id",
            isRootAction = true,
            capabilityGroup = DeviceBridgeMcpServer.GROUP_ROOT_READONLY,
            canRemember = false
        )
        assertEquals(ApprovalRiskLevel.HIGH, classifyBridgeConfirmationRisk(req).level)
    }

    @Test
    fun wirelessAdbActionIsHighRisk() {
        val req = PendingBridgeConfirmation(
            id = "req-adb",
            tool = "device_adb_exec",
            summary = "Run getprop",
            detail = "getprop ro.product.model",
            isRootAction = false,
            capabilityGroup = DeviceBridgeMcpServer.GROUP_ADB,
            canRemember = true
        )
        assertEquals(ApprovalRiskLevel.HIGH, classifyBridgeConfirmationRisk(req).level)
    }

    @Test
    fun screenControlActionIsHighRisk() {
        val req = PendingBridgeConfirmation(
            id = "req-screen",
            tool = "device_tap",
            summary = "Tap screen",
            detail = "(100, 200)",
            isRootAction = false,
            capabilityGroup = DeviceBridgeMcpServer.GROUP_SCREEN_CONTROL,
            canRemember = true
        )
        assertEquals(ApprovalRiskLevel.HIGH, classifyBridgeConfirmationRisk(req).level)
    }

    @Test
    fun nonRememberableActionIsHighRisk() {
        val req = PendingBridgeConfirmation(
            id = "req-protected",
            tool = "device_custom",
            summary = "Protected op",
            detail = "",
            isRootAction = false,
            capabilityGroup = "custom",
            canRemember = false
        )
        assertEquals(ApprovalRiskLevel.HIGH, classifyBridgeConfirmationRisk(req).level)
    }

    @Test
    fun rememberableVirtualDisplayActionIsMediumRisk() {
        val req = PendingBridgeConfirmation(
            id = "req-vd",
            tool = "device_virtual_display_open",
            summary = "Open virtual display",
            detail = "720x1280",
            isRootAction = false,
            capabilityGroup = DeviceBridgeMcpServer.GROUP_VIRTUAL_DISPLAY,
            canRemember = true
        )
        assertEquals(ApprovalRiskLevel.MEDIUM, classifyBridgeConfirmationRisk(req).level)
    }
}
