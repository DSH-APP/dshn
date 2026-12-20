package dev.dshn.app.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorLocalizerTest {

    @Test
    fun localizesCommonRuntimeAndNetworkErrorsToChinese() {
        val transport = ErrorLocalizer.localize("Internal error: turn failed: DeepSeek Messages transport failed", isZh = true)
        assertTrue(transport.contains("网络请求失败"))
        assertTrue(transport.contains("飞行模式"))
        assertTrue(transport.contains("DeepSeek Messages transport failed"))

        assertTrue(ErrorLocalizer.localize("Error: HTTP 401 Unauthorized", isZh = true).contains("鉴权失败"))
        assertTrue(ErrorLocalizer.localize("HTTP 402 Insufficient Balance", isZh = true).contains("余额"))
        assertTrue(ErrorLocalizer.localize("HTTP 429 rate limit exceeded", isZh = true).contains("频繁"))
        assertTrue(ErrorLocalizer.localize("HTTP 503 Service Unavailable", isZh = true).contains("服务端暂时异常"))
        assertTrue(
            ErrorLocalizer.localize("sandbox mode \"workspace-write\" is requested but no sandbox backend is usable", isZh = true)
                .contains("Root chroot")
        )
        assertTrue(ErrorLocalizer.localize("chroot: Function not implemented", isZh = true).contains("seccomp"))
        assertTrue(ErrorLocalizer.localize("ENOSPC: no space left on device", isZh = true).contains("存储空间不足"))
        assertTrue(ErrorLocalizer.localize("No su binary found", isZh = true).contains("未检测到 su"))
        assertTrue(ErrorLocalizer.localize("turn failed: already in flight", isZh = true).contains("仍在处理中"))
        assertTrue(ErrorLocalizer.localize("maximum context length exceeded", isZh = true).contains("上下文长度"))
        assertTrue(ErrorLocalizer.localize("DSHN_CHROOT_ERR: rootfs missing /bin/sh", isZh = true).contains("缺少 /bin/sh"))
        assertTrue(ErrorLocalizer.localize("Root chroot failed (exit=112)", isZh = true).contains("挂载失败"))
        assertTrue(
            ErrorLocalizer.localize("compaction-basic: reserves 4096 completion tokens and 65536 headroom tokens of its 32768-token context window, leaving no pressure budget", isZh = true)
                .contains("headroomTokens")
        )
        assertTrue(
            ErrorLocalizer.localize("reasoning_effort \"medium\" is not supported by the chat template", isZh = true)
                .contains("reasoningEfforts")
        )
    }

    @Test
    fun preservesCleanEnglishWhenIsZhIsFalse() {
        assertEquals(
            "DeepSeek Messages transport failed",
            ErrorLocalizer.localize("Internal error: turn failed: DeepSeek Messages transport failed", isZh = false)
        )
    }
}
