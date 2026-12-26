package dev.dshn.app.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PluginHtmlSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun buildAndResolveVirtualUrlInsidePanelRoot() {
        val panelRoot = tempFolder.newFolder("panel")
        val index = File(panelRoot, "index.html").apply { writeText("<h1>ok</h1>") }
        val assetDir = File(panelRoot, "assets").apply { mkdirs() }
        val appJs = File(assetDir, "app.js").apply { writeText("console.log(1)") }

        val url = PluginHtmlSecurity.buildVirtualUrl("@scope/my-plugin", "dash", "index.html")
        assertTrue(url.startsWith("${PluginHtmlSecurity.VIRTUAL_ORIGIN}/"))
        val resolved = PluginHtmlSecurity.resolveVirtualResource(url, panelRoot)
        assertEquals(index.canonicalFile, resolved)

        val assetUrl = PluginHtmlSecurity.buildVirtualUrl("@scope/my-plugin", "dash", "assets/app.js")
        assertEquals(appJs.canonicalFile, PluginHtmlSecurity.resolveVirtualResource(assetUrl, panelRoot))

        // Directory URL falls back to index.html inside panel root.
        assertEquals(
            index.canonicalFile,
            PluginHtmlSecurity.resolveVirtualResource("${PluginHtmlSecurity.VIRTUAL_ORIGIN}/a/b/", panelRoot)
        )
    }

    @Test
    fun resolveVirtualResourceBlocksTraversalWrongHostAndSecrets() {
        val panelRoot = tempFolder.newFolder("panel")
        val outside = File(tempFolder.root, "outside.html").apply { writeText("secret") }
        assertTrue(outside.exists())
        File(panelRoot, "secrets.enc").apply { writeText("enc") }
        File(panelRoot, "index.html").apply { writeText("ok") }

        assertNull(PluginHtmlSecurity.resolveVirtualResource("http://plugin-local.dshn.invalid/a/b/index.html", panelRoot))
        assertNull(PluginHtmlSecurity.resolveVirtualResource("https://evil.example/a/b/index.html", panelRoot))
        assertNull(PluginHtmlSecurity.resolveVirtualResource("https://plugin-local.dshn.invalid/a/b/../outside.html", panelRoot))
        assertNull(PluginHtmlSecurity.resolveVirtualResource("https://plugin-local.dshn.invalid/a/b/%2e%2e/outside.html", panelRoot))
        assertNull(PluginHtmlSecurity.resolveVirtualResource("https://plugin-local.dshn.invalid/a/b/secrets.enc", panelRoot))
        assertNull(PluginHtmlSecurity.resolveVirtualResource("https://plugin-local.dshn.invalid/a/b/a%2Fb.html", panelRoot))
    }

    @Test
    fun resolveContainerHtmlTargetConfinesToAllowedRoots() {
        val rootfs = tempFolder.newFolder("rootfs")
        val report = File(rootfs, "root/reports/out.html").apply {
            parentFile?.mkdirs()
            writeText("<p>hi</p>")
        }
        val wsHost = tempFolder.newFolder("workspace")
        val wsHtml = File(wsHost, "demo/page.htm").apply {
            parentFile?.mkdirs()
            writeText("<p>ws</p>")
        }
        File(rootfs, "etc/passwd.html").apply {
            parentFile?.mkdirs()
            writeText("nope")
        }
        File(rootfs, "root/files/security/leak.html").apply {
            parentFile?.mkdirs()
            writeText("nope")
        }

        val resolvedRoot = PluginHtmlSecurity.resolveContainerHtmlTarget(rootfs, "/root/reports/out.html")
        assertNotNull(resolvedRoot)
        assertEquals(report.parentFile!!.canonicalFile, resolvedRoot!!.first)
        assertEquals(report.canonicalFile, resolvedRoot.second)

        val resolvedWs = PluginHtmlSecurity.resolveContainerHtmlTarget(
            rootfs,
            "file:///mnt/workspace/demo/page.htm",
            extraWorkspaceHostDir = wsHost
        )
        assertNotNull(resolvedWs)
        assertEquals(wsHtml.canonicalFile, resolvedWs!!.second)

        assertNull(PluginHtmlSecurity.resolveContainerHtmlTarget(rootfs, "/etc/passwd.html"))
        assertNull(PluginHtmlSecurity.resolveContainerHtmlTarget(rootfs, "/root/../etc/passwd.html"))
        assertNull(PluginHtmlSecurity.resolveContainerHtmlTarget(rootfs, "/root/files/security/leak.html"))
        assertNull(PluginHtmlSecurity.resolveContainerHtmlTarget(rootfs, "/root/reports/out.txt"))

        val missing = PluginHtmlSecurity.resolveContainerHtmlTargetDetailed(rootfs, "/root/pelican-bicycle.html")
        assertTrue(missing is HtmlTargetResolution.Failed)
        assertEquals(HtmlTargetError.NOT_FOUND, (missing as HtmlTargetResolution.Failed).error)

        val blocked = PluginHtmlSecurity.resolveContainerHtmlTargetDetailed(rootfs, "/etc/passwd.html")
        assertEquals(HtmlTargetError.BLOCKED_SANDBOX, (blocked as HtmlTargetResolution.Failed).error)

        val wrongExt = PluginHtmlSecurity.resolveContainerHtmlTargetDetailed(rootfs, "/root/reports/out.txt")
        assertEquals(HtmlTargetError.UNSUPPORTED_EXTENSION, (wrongExt as HtmlTargetResolution.Failed).error)
    }

    @Test
    fun mimeTypesCspAndNavigationClassification() {
        assertEquals("text/html", PluginHtmlSecurity.mimeTypeForPath("index.HTML"))
        assertEquals("text/javascript", PluginHtmlSecurity.mimeTypeForPath("main.mjs"))
        assertEquals("image/svg+xml", PluginHtmlSecurity.mimeTypeForPath("logo.svg"))
        assertEquals("application/wasm", PluginHtmlSecurity.mimeTypeForPath("mod.wasm"))
        assertTrue(PluginHtmlSecurity.isTextMime("text/html"))
        assertTrue(PluginHtmlSecurity.isTextMime("application/json"))
        assertFalse(PluginHtmlSecurity.isTextMime("image/png"))

        val offlineCsp = PluginHtmlSecurity.buildCspHeader(allowNetwork = false)
        assertTrue(offlineCsp.contains("connect-src 'none'"))
        assertTrue(offlineCsp.contains("object-src 'none'"))
        val onlineCsp = PluginHtmlSecurity.buildCspHeader(allowNetwork = true)
        assertTrue(onlineCsp.contains("connect-src 'self' https: http: data: blob:"))

        assertEquals(
            NavigationAction.ALLOW_INTERNAL,
            PluginHtmlSecurity.classifyNavigation("https://plugin-local.dshn.invalid/p/v/index.html")
        )
        assertEquals(NavigationAction.ALLOW_INTERNAL, PluginHtmlSecurity.classifyNavigation("about:blank"))
        assertEquals(NavigationAction.PROMPT_EXTERNAL, PluginHtmlSecurity.classifyNavigation("https://example.com"))
        assertEquals(NavigationAction.BLOCK, PluginHtmlSecurity.classifyNavigation("file:///etc/passwd"))
        assertEquals(NavigationAction.BLOCK, PluginHtmlSecurity.classifyNavigation("javascript:alert(1)"))
        assertEquals(NavigationAction.BLOCK, PluginHtmlSecurity.classifyNavigation("intent://scan"))
    }
}
