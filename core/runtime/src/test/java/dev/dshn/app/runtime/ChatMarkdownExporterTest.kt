package dev.dshn.app.runtime

import dev.dshn.app.acp.HistoryBlock
import dev.dshn.app.acp.HistoryTurn
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMarkdownExporterTest {

    @Test
    fun formatsUiMessagesWithThinkingToolsAndTripleBacktickSafeFence() {
        val md = ChatMarkdownExporter.formatUiMessages(
            title = "测试对话",
            sessionId = "sess-123",
            cwd = "/root/demo",
            messages = listOf(
                UiChatMessage(
                    id = "m1",
                    role = "user",
                    text = "请查看当前目录",
                    images = listOf(
                        UiImageAttachment(id = "img1", mimeType = "image/png", base64Data = "", displayName = "shot.png")
                    )
                ),
                UiChatMessage(
                    id = "m2",
                    role = "assistant",
                    thinking = "先执行 ls 命令",
                    tools = listOf(
                        UiToolCall(
                            toolCallId = "tc1",
                            title = "bash",
                            status = "completed",
                            inputSummary = """{"cmd":"ls"}""",
                            outputSummary = "```sh\nREADME.md\n```"
                        )
                    ),
                    text = "当前目录包含 `README.md`。"
                )
            ),
            isZh = true
        )

        assertTrue(md.contains("# 测试对话"))
        assertTrue(md.contains("`sess-123`"))
        assertTrue(md.contains("`/root/demo`"))
        assertTrue(md.contains("## 用户"))
        assertTrue(md.contains("[图片附件: shot.png]"))
        assertTrue(md.contains("## 助手"))
        assertTrue(md.contains("<summary>思考过程</summary>"))
        assertTrue(md.contains("工具调用：`bash`（已完成）"))
        // Output containing ``` must use ~~~~ fence
        assertTrue(md.contains("~~~~\n```sh\nREADME.md\n```\n~~~~"))
        assertTrue(md.contains("当前目录包含 `README.md`。"))
    }

    @Test
    fun formatsHistoryTurnsInEnglishAndSanitizesFileName() {
        val md = ChatMarkdownExporter.formatHistoryTurns(
            title = "Refactor / Auth: v2?",
            sessionId = "session-abcdef",
            cwd = "/root",
            turns = listOf(
                HistoryTurn(id = "t1", role = "user", text = "Hello"),
                HistoryTurn(
                    id = "t2",
                    role = "assistant",
                    text = "Done",
                    tools = listOf(HistoryBlock.ToolUse("c1", "read", "{}", "ok", isError = false))
                )
            ),
            isZh = false
        )
        assertTrue(md.contains("## User"))
        assertTrue(md.contains("## Assistant"))
        assertTrue(md.contains("Tool: `read` (completed)"))

        val fileName = ChatMarkdownExporter.buildExportFileName("Refactor / Auth: v2?\nextra", "session-abcdef", 1797000000000L)
        assertTrue(fileName.startsWith("DSHN-"))
        assertTrue(fileName.endsWith(".md"))
        assertFalse(fileName.contains("/"))
        assertFalse(fileName.contains(":"))
        assertFalse(fileName.contains("?"))
        assertFalse(fileName.contains("\n"))
    }
}
