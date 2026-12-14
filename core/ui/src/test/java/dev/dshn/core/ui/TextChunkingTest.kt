package dev.dshn.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkingTest {

    @Test
    fun shortTextReturnsSingleChunkWithoutCopyingSplits() {
        val text = "短暂思考一下就完成了。"
        assertEquals(listOf(text), chunkTextForCompose(text, maxChunkChars = 1_600))
    }

    @Test
    fun hugeDeepThinkingTraceSplitsIntoSafeBoundedChunks() {
        val para = "这是一段深度推理过程，用来验证 47,284 字超长思考文本不会触发 Compose Constraints 高度溢出崩溃。\n"
        val huge = buildString {
            repeat(900) {
                append(para)
                if (it % 10 == 9) append('\n')
            }
        }
        assertTrue(huge.length > 47_284)

        val chunks = chunkTextForCompose(huge, maxChunkChars = 1_600)
        assertTrue("Expected multiple chunks for 47k+ char trace", chunks.size >= 30)
        for (chunk in chunks) {
            assertTrue("Chunk exceeded maxChunkChars: ${chunk.length}", chunk.length <= 1_600)
            assertTrue("Chunk should not be blank", chunk.isNotEmpty())
        }
        // Rejoining preserves all meaningful content without dropping sections.
        val nonWsOriginal = huge.filterNot { it.isWhitespace() }
        val nonWsRejoined = chunks.joinToString("").filterNot { it.isWhitespace() }
        assertEquals(nonWsOriginal, nonWsRejoined)
    }

    @Test
    fun neverSplitsUtf16SurrogatePairs() {
        val emoji = "\uD83D\uDE80" // rocket emoji (2 UTF-16 code units)
        val text = emoji.repeat(100) // 200 UTF-16 chars, no whitespace
        val chunks = chunkTextForCompose(text, maxChunkChars = 65) // odd limit lands mid-surrogate
        for (chunk in chunks) {
            assertTrue(chunk.length <= 65)
            assertTrue("Leading low surrogate indicates split pair", !Character.isLowSurrogate(chunk.first()))
            assertTrue("Trailing high surrogate indicates split pair", !Character.isHighSurrogate(chunk.last()))
        }
        assertEquals(text, chunks.joinToString(""))
    }
}
