package dev.dshn.app.runtime

import dev.dshn.app.acp.HistoryTurn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Formats an active or historical DSHN conversation into a clean, self-contained Markdown document
 * for SAF export or Android share sheets.
 */
object ChatMarkdownExporter {

    private const val MAX_TOOL_PAYLOAD_CHARS = 8_000

    fun formatUiMessages(
        title: String,
        sessionId: String?,
        cwd: String?,
        messages: List<UiChatMessage>,
        exportedAtMs: Long = System.currentTimeMillis(),
        isZh: Boolean = true
    ): String = buildString {
        appendHeader(
            title = title,
            sessionId = sessionId,
            cwd = cwd,
            turnCount = messages.size,
            exportedAtMs = exportedAtMs,
            isZh = isZh
        )
        for (msg in messages) {
            appendRoleHeading(msg.role, isZh)
            if (msg.images.isNotEmpty()) {
                val label = if (isZh) "图片附件" else "Image attachment"
                for ((idx, img) in msg.images.withIndex()) {
                    val desc = img.displayName.ifBlank { "${img.mimeType} #${idx + 1}" }
                    append("> [$label: $desc]\n")
                }
                append("\n")
            }
            if (msg.thinking.isNotBlank()) {
                appendDetails(
                    summary = if (isZh) "思考过程" else "Reasoning",
                    body = msg.thinking.trim()
                )
            }
            if (msg.tools.isNotEmpty()) {
                for (tool in msg.tools) {
                    val statusTag = when {
                        tool.outcomeUnknown -> if (isZh) "结果未知" else "unknown"
                        tool.isError || tool.status == "failed" -> if (isZh) "失败" else "failed"
                        tool.status == "completed" -> if (isZh) "已完成" else "completed"
                        else -> tool.status.ifBlank { "running" }
                    }
                    val toolBody = buildString {
                        if (tool.inputSummary.isNotBlank()) {
                            append(if (isZh) "**输入**\n" else "**Input**\n")
                            appendCodeFence(truncate(tool.inputSummary.trim()))
                        }
                        if (tool.outputSummary.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(if (isZh) "**输出**\n" else "**Output**\n")
                            appendCodeFence(truncate(tool.outputSummary.trim()))
                        }
                    }
                    val toolSummary = if (isZh) {
                        "工具调用：`${tool.title}`（$statusTag）"
                    } else {
                        "Tool: `${tool.title}` ($statusTag)"
                    }
                    if (toolBody.isNotBlank()) {
                        appendDetails(toolSummary, toolBody)
                    } else {
                        append("- $toolSummary\n\n")
                    }
                }
            }
            if (msg.text.isNotBlank()) {
                append(msg.text.trimEnd()).append("\n\n")
            }
            append("---\n\n")
        }
    }

    fun formatHistoryTurns(
        title: String,
        sessionId: String,
        cwd: String?,
        turns: List<HistoryTurn>,
        exportedAtMs: Long = System.currentTimeMillis(),
        isZh: Boolean = true
    ): String {
        val uiEquivalent = turns.mapIndexed { idx, turn ->
            UiChatMessage(
                id = turn.id.ifBlank { "turn-$idx" },
                role = turn.role,
                text = turn.text,
                thinking = turn.thinking,
                images = turn.images.mapIndexed { i, img ->
                    UiImageAttachment(
                        id = "img-$idx-$i",
                        mimeType = img.mediaType,
                        base64Data = "",
                        displayName = img.name.ifBlank { img.mediaType },
                        attachmentRef = img.refJson
                    )
                },
                tools = turn.tools.map { tool ->
                    UiToolCall(
                        toolCallId = tool.id,
                        title = tool.name,
                        status = when {
                            tool.outcomeUnknown -> "unknown"
                            tool.isError -> "failed"
                            tool.result != null -> "completed"
                            else -> "pending"
                        },
                        inputSummary = tool.arguments,
                        outputSummary = tool.result.orEmpty(),
                        isError = tool.isError,
                        outcomeUnknown = tool.outcomeUnknown
                    )
                }
            )
        }
        return formatUiMessages(
            title = title,
            sessionId = sessionId,
            cwd = cwd,
            messages = uiEquivalent,
            exportedAtMs = exportedAtMs,
            isZh = isZh
        )
    }

    fun buildExportFileName(
        title: String?,
        sessionId: String?,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(exportedAtMs))
        val rawBase = title?.trim()?.takeIf { it.isNotEmpty() }
            ?: sessionId?.trim()?.take(16)?.takeIf { it.isNotEmpty() }
            ?: "chat"
        val cleaned = rawBase
            .replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1F\\r\\n]+"), "_")
            .replace(Regex("\\s+"), "-")
            .trim('_', '-', '.', ' ')
            .take(40)
            .ifEmpty { "chat" }
        return "DSHN-$cleaned-$stamp.md"
    }

    private fun StringBuilder.appendHeader(
        title: String,
        sessionId: String?,
        cwd: String?,
        turnCount: Int,
        exportedAtMs: Long,
        isZh: Boolean
    ) {
        val cleanTitle = title.trim().ifEmpty { if (isZh) "DSHN 对话导出" else "DSHN Chat Export" }
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(exportedAtMs))
        append("# ").append(cleanTitle).append("\n\n")
        if (isZh) {
            if (!sessionId.isNullOrBlank()) append("- **会话 ID**：`").append(sessionId).append("`\n")
            if (!cwd.isNullOrBlank()) append("- **工作目录**：`").append(cwd).append("`\n")
            append("- **消息数**：").append(turnCount).append("\n")
            append("- **导出时间**：").append(ts).append("\n\n")
        } else {
            if (!sessionId.isNullOrBlank()) append("- **Session ID**: `").append(sessionId).append("`\n")
            if (!cwd.isNullOrBlank()) append("- **Workspace**: `").append(cwd).append("`\n")
            append("- **Messages**: ").append(turnCount).append("\n")
            append("- **Exported**: ").append(ts).append("\n\n")
        }
        append("---\n\n")
    }

    private fun StringBuilder.appendRoleHeading(role: String, isZh: Boolean) {
        val label = when (role.lowercase(Locale.ROOT)) {
            "user" -> if (isZh) "用户" else "User"
            "assistant" -> if (isZh) "助手" else "Assistant"
            else -> if (isZh) "系统" else "System"
        }
        append("## ").append(label).append("\n\n")
    }

    private fun StringBuilder.appendDetails(summary: String, body: String) {
        append("<details>\n<summary>").append(summary).append("</summary>\n\n")
        append(body).append("\n\n</details>\n\n")
    }

    private fun StringBuilder.appendCodeFence(content: String) {
        val fence = if (content.contains("```")) "~~~~" else "```"
        append(fence).append("\n").append(content).append("\n").append(fence).append("\n")
    }

    private fun truncate(raw: String): String {
        if (raw.length <= MAX_TOOL_PAYLOAD_CHARS) return raw
        return raw.take(MAX_TOOL_PAYLOAD_CHARS) + "\n… [truncated ${raw.length - MAX_TOOL_PAYLOAD_CHARS} chars]"
    }
}
