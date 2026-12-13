package dev.dshn.feature.chat

import androidx.compose.material3.SwipeToDismissBoxValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionDrawerLogicTest {

    @Test
    fun swipeArchiveBackgroundHiddenAtRestAndStartToEnd() {
        assertFalse(shouldShowSwipeArchiveBackground(SwipeToDismissBoxValue.Settled))
        assertFalse(shouldShowSwipeArchiveBackground(SwipeToDismissBoxValue.StartToEnd))
    }

    @Test
    fun swipeArchiveBackgroundShownOnlyOnEndToStartDrag() {
        assertTrue(shouldShowSwipeArchiveBackground(SwipeToDismissBoxValue.EndToStart))
    }

    @Test
    fun resolveSessionRowPreviewDeduplicatesTitleAndPrefersItemPreview() {
        assertNull(
            resolveSessionRowPreview(
                title = "请分析这张图片",
                itemPreview = "请分析这张图片",
                isActive = false,
                activePreview = null
            )
        )
        assertEquals(
            "这是一张展示会话列表界面的手机截图",
            resolveSessionRowPreview(
                title = "请分析这张图片",
                itemPreview = "这是一张展示会话列表界面的手机截图",
                isActive = false,
                activePreview = null
            )
        )
        assertEquals(
            "实时回复摘要",
            resolveSessionRowPreview(
                title = "帮我查一下 DNS",
                itemPreview = null,
                isActive = true,
                activePreview = "实时回复摘要"
            )
        )
        assertNull(
            resolveSessionRowPreview(
                title = "帮我查一下 DNS",
                itemPreview = null,
                isActive = false,
                activePreview = "实时回复摘要"
            )
        )
    }

    @Test
    fun formatSessionRowMetaHidesDefaultRootAndShowsCustomCwdAndMessageCount() {
        assertEquals(
            "12-10 14:47 · 6 条消息",
            formatSessionRowMeta(
                cwd = "/root",
                timestampLabel = "12-10 14:47",
                messageCount = 6,
                msgCountLabel = { "$it 条消息" }
            )
        )
        assertEquals(
            "/sdcard/Download · 12-10 14:47 · 2 msgs",
            formatSessionRowMeta(
                cwd = "/sdcard/Download",
                timestampLabel = "12-10 14:47",
                messageCount = 2,
                msgCountLabel = { "$it msgs" }
            )
        )
        assertEquals(
            "12-11 00:49",
            formatSessionRowMeta(
                cwd = "/root",
                timestampLabel = "12-11 00:49",
                messageCount = 0,
                msgCountLabel = { "$it 条消息" }
            )
        )
    }
}
