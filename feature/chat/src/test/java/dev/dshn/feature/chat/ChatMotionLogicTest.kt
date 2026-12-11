package dev.dshn.feature.chat

import dev.dshn.app.runtime.UiChatMessage
import dev.dshn.app.runtime.UiToolCall
import dev.dshn.core.ui.components.DshnToolStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMotionLogicTest {

    @Test
    fun newMessageTrackerSkipsHistoryAndReplaysOnlyTrulyNewMessages() {
        val tracker = NewMessageTracker(listOf("h1", "h2"))
        assertFalse(tracker.consumeShouldRise("h1"))
        assertFalse(tracker.consumeShouldRise("h2"))

        // Newly sent user + assistant messages rise once, then never replay after scrolling back.
        assertTrue(tracker.consumeShouldRise("u3"))
        assertTrue(tracker.consumeShouldRise("a3"))
        assertFalse(tracker.consumeShouldRise("u3"))
        assertFalse(tracker.consumeShouldRise("a3"))
    }

    @Test
    fun newMessageTrackerSuppressesAsyncHistoryBatchAfterSessionSwitch() {
        val tracker = NewMessageTracker(emptyList())
        val restored = listOf(
            UiChatMessage(id = "m1", role = "user", text = "hi"),
            UiChatMessage(id = "m2", role = "assistant", text = "hello", isStreaming = false)
        )
        tracker.onMessagesSnapshot(restored)
        assertFalse(tracker.consumeShouldRise("m1"))
        assertFalse(tracker.consumeShouldRise("m2"))

        // Subsequent live message in the same chat still rises.
        assertTrue(tracker.consumeShouldRise("m3"))
    }

    @Test
    fun newMessageTrackerAllowsFirstTurnSentInEmptyChat() {
        val tracker = NewMessageTracker(emptyList())
        val firstTurn = listOf(
            UiChatMessage(id = "u1", role = "user", text = "hi"),
            UiChatMessage(id = "a1", role = "assistant", isStreaming = true)
        )
        tracker.onMessagesSnapshot(firstTurn)
        assertTrue(tracker.consumeShouldRise("u1"))
        assertTrue(tracker.consumeShouldRise("a1"))
    }

    @Test
    fun resolveLitToolCallIdEnforcesSingleLightPerScreen() {
        val t1 = UiToolCall(toolCallId = "t1", title = "bash", status = "in_progress")
        val t2 = UiToolCall(toolCallId = "t2", title = "read", status = "in_progress")
        val t3 = UiToolCall(toolCallId = "t3", title = "write", status = "completed")
        val msg = UiChatMessage(id = "a1", role = "assistant", tools = listOf(t1, t2, t3), isStreaming = true)

        // Among parallel running tools, only the latest running tool gets the single screen light.
        assertEquals("t2", resolveLitToolCallId(listOf(msg), waitingToolCallId = null))

        // A tool awaiting user confirmation always overrides running tools.
        assertEquals("t1", resolveLitToolCallId(listOf(msg), waitingToolCallId = "t1"))

        // Non-streaming completed history never lights up.
        val doneMsg = msg.copy(isStreaming = false)
        assertNull(resolveLitToolCallId(listOf(doneMsg), waitingToolCallId = null))
    }

    @Test
    fun resolveToolVisualStatusMapsEveryLifecycleState() {
        val running = UiToolCall("c1", "bash", "in_progress")
        assertEquals(DshnToolStatus.Running, resolveToolVisualStatus(running, null))
        assertEquals(DshnToolStatus.WaitingApproval, resolveToolVisualStatus(running, "c1"))
        assertEquals(DshnToolStatus.Done, resolveToolVisualStatus(running.copy(status = "completed"), null))
        assertEquals(DshnToolStatus.Failed, resolveToolVisualStatus(running.copy(status = "failed"), null))
        assertEquals(DshnToolStatus.Failed, resolveToolVisualStatus(running.copy(isError = true), null))
        assertEquals(DshnToolStatus.Unknown, resolveToolVisualStatus(running.copy(outcomeUnknown = true), null))
    }
}
