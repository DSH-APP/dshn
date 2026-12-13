package dev.dshn.app.runtime

import dev.dshn.app.acp.PermissionOption
import kotlinx.serialization.Serializable

@Serializable
data class UiImageAttachment(
    val id: String,
    val mimeType: String,
    val base64Data: String,
    val displayName: String = "",
    /**
     * DSH attachment reference (JSON object text) for a picture restored from session history. Such images
     * keep [base64Data] empty; the bytes are read on demand through the session bridge.
     */
    val attachmentRef: String? = null
)

data class UiToolCall(
    val toolCallId: String,
    val title: String,
    val status: String,
    val inputSummary: String = "",
    val outputSummary: String = "",
    val isError: Boolean = false,
    val outcomeUnknown: Boolean = false,
    val kind: String? = null,
    val startedAtMs: Long = 0L,
    val finishedAtMs: Long = 0L
)

data class UiChatMessage(
    val id: String,
    val role: String, // "user", "assistant", "system"
    val text: String = "",
    val thinking: String = "",
    val images: List<UiImageAttachment> = emptyList(),
    val tools: List<UiToolCall> = emptyList(),
    val isStreaming: Boolean = false,
    val isUnknownOutcomeBanner: Boolean = false,
    val isError: Boolean = false,
    val thinkingStartedAtMs: Long = 0L,
    val thinkingFinishedAtMs: Long = 0L
)

data class PendingAcpPermissionUi(
    val requestId: String,
    val sessionId: String,
    val toolCallId: String?,
    val title: String?,
    val options: List<PermissionOption>,
    val toolName: String? = null,
    val actionSummary: String = "",
    val commandOrTarget: String = "",
    val requestedSandboxMode: String? = null,
    val justification: String? = null,
    val rawInputPreview: String = "",
    val toolKind: String? = null,
    val rawCommand: String? = null
)

/** Per-session Plan Mode state mirrored from DSH 0.3.0-rc.1 `ctx.planMode`. */
data class UiPlanModeState(
    val available: Boolean = false,
    val active: Boolean = false,
    val pending: Boolean? = null
) {
    /** Effective state the user selected (pending takes precedence until next step commits). */
    val effectiveActive: Boolean get() = pending ?: active
}

/** One checklist item from DSH 0.3.0-rc.1 `todo_write` (`todo/write` session event). */
data class UiTodoItem(
    val content: String,
    val status: String // "pending" | "in_progress" | "completed"
)

/** Persisted same-session autonomous Goal snapshot mirrored from DSH 0.3.0-rc.1 `ctx.goals`. */
data class UiGoalState(
    val id: String,
    val revision: Int = 1,
    val objective: String,
    val phase: String, // "active" | "paused" | "blocked" | "complete"
    val roundsStarted: Int = 0,
    val maxGoalRounds: Int = 0,
    val activation: String = "disarmed",
    val blockedMessage: String? = null
)
