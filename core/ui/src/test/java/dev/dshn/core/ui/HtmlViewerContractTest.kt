package dev.dshn.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HtmlViewerContractTest {
    @Test
    fun extractsUniqueSafeHtmlPathsAndSkipsSecretsOrTraversal() {
        val text = """
            已生成报告 `/root/reports/summary.html`，也可查看 file:///mnt/workspace/demo/index.htm。
            重复引用：/root/reports/summary.html
            忽略穿越：/root/../etc/evil.html
            忽略敏感：/root/files/security/secrets.enc.html
            忽略其它目录：/tmp/other.html
            第三个：/root/charts/a.html
            第四个超限：/root/charts/b.html
        """.trimIndent()

        assertEquals(
            listOf(
                "/root/reports/summary.html",
                "/mnt/workspace/demo/index.htm",
                "/root/charts/a.html"
            ),
            extractHtmlPreviewPaths(text)
        )
        assertEquals(emptyList<String>(), extractHtmlPreviewPaths(""))
        assertEquals(emptyList<String>(), extractHtmlPreviewPaths(text, maxItems = 0))
    }
}
