package dev.dshn.app.viewer

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.dshn.app.data.SettingsStore
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnTheme
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.openUrl
import dev.dshn.core.ui.resolveIsDarkTheme
import dev.dshn.core.ui.tr
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

/**
 * Isolated `:webview` process activity that renders plugin-supplied static HTML panels and
 * container-generated `.html` reports inside a hardened sandbox.
 *
 * Security boundaries:
 * - Runs in `android:process=":webview"` so renderer crashes never affect `:app` or `:runtime`.
 * - Never loads `file://` directly; serves files via `https://plugin-local.dshn.invalid/...`
 *   with canonical path confinement and `Content-Security-Policy` headers.
 * - Zero `addJavascriptInterface` bridges; blocks `file://`, `content://`, `intent://`, `javascript:`.
 */
class PluginHtmlViewerActivity : ComponentActivity() {

    private var activeWebView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled", "Deprecated")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settingsStore = SettingsStore(this)
        val settings = settingsStore.current()
        val containerPath = intent.getStringExtra(EXTRA_CONTAINER_PATH).orEmpty()
        val explicitTitle = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
        val bundleName = intent.getStringExtra(EXTRA_BUNDLE_NAME)?.takeIf { it.isNotBlank() } ?: "local"
        val panelId = intent.getStringExtra(EXTRA_PANEL_ID)?.takeIf { it.isNotBlank() } ?: "preview"
        val allowNetwork = intent.getBooleanExtra(EXTRA_ALLOW_NETWORK, false)

        val rootFilesDir = File(filesDir.absolutePath.replaceFirst("/data/user/0/", "/data/data/"))
        val rootfs = File(rootFilesDir, "linux/ubuntu")
        val extraWs = settings.extraWorkspaceBindHostPath?.takeIf { it.isNotBlank() }?.let { File(it) }
        val resolution = PluginHtmlSecurity.resolveContainerHtmlTargetDetailed(rootfs, containerPath, extraWs)
        val resolved = (resolution as? HtmlTargetResolution.Ready)?.let { it.panelRootDir to it.entryFile }
        val initialTitle = explicitTitle ?: containerPath.substringAfterLast('/').ifBlank { "HTML" }

        setContent {
            val isDark = resolveIsDarkTheme(settings.themeMode)
            LaunchedEffect(isDark) {
                if (isDark) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    )
                }
            }

            DshnTheme(themeMode = settings.themeMode, localeMode = settings.localeMode) {
                val semantic = LocalDshnColors.current
                var pageTitle by remember { mutableStateOf(initialTitle) }
                var progress by remember { mutableIntStateOf(0) }
                var jsEnabled by remember { mutableStateOf(true) }
                var menuExpanded by remember { mutableStateOf(false) }
                var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
                val initialResolutionError = when (resolution) {
                    is HtmlTargetResolution.Ready -> null
                    is HtmlTargetResolution.Failed -> when (resolution.error) {
                        HtmlTargetError.NOT_FOUND -> tr(
                            "找不到该文件：${resolution.containerPath}\n\n文件可能已被删除，或在旧版升级运行环境时未保留。可让助手重新生成，或在「存储与数据管理 → 浏览容器文件」中查看。",
                            "File not found: ${resolution.containerPath}\n\nIt may have been deleted or removed during an earlier runtime upgrade. Regenerate it or check Storage & data → Container files."
                        )
                        HtmlTargetError.UNREADABLE -> tr(
                            "无权读取该文件：${resolution.containerPath}\n\n若文件由 Root chroot 进程创建，请重启或切换运行环境恢复文件属主后重试。",
                            "File is not readable (permission denied): ${resolution.containerPath}"
                        )
                        HtmlTargetError.BLOCKED_SANDBOX -> tr(
                            "路径超出允许的本地 HTML 沙箱范围或属于受保护文件：${resolution.containerPath}",
                            "Path is outside the allowed HTML sandbox or points to a protected file: ${resolution.containerPath}"
                        )
                        HtmlTargetError.UNSUPPORTED_EXTENSION -> tr(
                            "仅支持预览 .html / .htm 页面：${resolution.containerPath}",
                            "Only .html / .htm files can be previewed: ${resolution.containerPath}"
                        )
                        HtmlTargetError.NOT_A_FILE -> tr(
                            "目标路径不是普通文件：${resolution.containerPath}",
                            "Target path is not a regular file: ${resolution.containerPath}"
                        )
                        HtmlTargetError.INVALID_PATH -> tr(
                            "无效的容器路径：${resolution.containerPath}",
                            "Invalid container path: ${resolution.containerPath}"
                        )
                    }
                }
                var renderError by remember(initialResolutionError) {
                    mutableStateOf(initialResolutionError)
                }
                var reloadNonce by remember { mutableIntStateOf(0) }

                BackHandler {
                    val wv = activeWebView
                    if (wv != null && wv.canGoBack()) {
                        wv.goBack()
                    } else {
                        finish()
                    }
                }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.statusBarsPadding()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { finish() }) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = tr("返回", "Back")
                                        )
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = pageTitle,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (bundleName == "local") containerPath else bundleName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            StatusPill(
                                                text = if (allowNetwork) tr("受控联网", "Network") else tr("离线沙箱", "Offline"),
                                                tone = if (allowNetwork) PillTone.WARNING else PillTone.SUCCESS
                                            )
                                        }
                                    }
                                    Box {
                                        IconButton(onClick = { menuExpanded = true }) {
                                            Icon(Icons.Rounded.MoreVert, contentDescription = tr("更多操作", "More"))
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false },
                                            shape = DshnShape.M,
                                            containerColor = MaterialTheme.colorScheme.surface
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(tr("刷新", "Reload")) },
                                                leadingIcon = { Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp)) },
                                                onClick = {
                                                    menuExpanded = false
                                                    renderError = if (resolved == null) renderError else null
                                                    reloadNonce++
                                                    activeWebView?.reload()
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        if (jsEnabled) tr("禁用 JavaScript", "Disable JavaScript")
                                                        else tr("启用 JavaScript", "Enable JavaScript")
                                                    )
                                                },
                                                leadingIcon = { Icon(Icons.Rounded.Code, null, modifier = Modifier.size(18.dp)) },
                                                onClick = {
                                                    menuExpanded = false
                                                    jsEnabled = !jsEnabled
                                                    activeWebView?.settings?.javaScriptEnabled = jsEnabled
                                                    activeWebView?.reload()
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr("清除缓存与站点数据", "Clear cache & storage")) },
                                                leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(18.dp)) },
                                                onClick = {
                                                    menuExpanded = false
                                                    activeWebView?.clearCache(true)
                                                    CookieManager.getInstance().removeAllCookies(null)
                                                    activeWebView?.reload()
                                                }
                                            )
                                        }
                                    }
                                }

                                if (progress in 1..99) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(2.dp)
                                            .background(semantic.cardBorder)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(progress / 100f)
                                                .fillMaxHeight()
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                } else {
                                    HorizontalDivider(color = semantic.cardBorder)
                                }
                            }
                        }
                    }
                ) { inner ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(inner)
                    ) {
                        val errText = renderError
                        if (resolved == null || errText != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = tr("无法加载 HTML 页面", "Unable to load HTML page"),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = errText.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (resolved != null) {
                                    Spacer(Modifier.height(16.dp))
                                    Button(
                                        onClick = {
                                            renderError = null
                                            reloadNonce++
                                        },
                                        shape = DshnShape.S
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr("重试", "Retry"))
                                    }
                                }
                            }
                        } else {
                            val (panelRootDir, entryFile) = resolved
                            val entryUrl = remember(bundleName, panelId, entryFile.name, reloadNonce) {
                                PluginHtmlSecurity.buildVirtualUrl(bundleName, panelId, entryFile.name)
                            }
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        activeWebView = this
                                        configureSandboxedSettings(this.settings, jsEnabled)
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                                progress = newProgress
                                            }

                                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                                if (!title.isNullOrBlank() && !title.startsWith("https://${PluginHtmlSecurity.VIRTUAL_HOST}")) {
                                                    pageTitle = title
                                                }
                                            }

                                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldInterceptRequest(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): WebResourceResponse? {
                                                val reqUrl = request?.url?.toString() ?: return forbiddenResponse()
                                                if (request.url?.host.equals(PluginHtmlSecurity.VIRTUAL_HOST, ignoreCase = true)) {
                                                    val targetFile = PluginHtmlSecurity.resolveVirtualResource(reqUrl, panelRootDir)
                                                        ?: return notFoundResponse()
                                                    return serveFileResponse(targetFile, allowNetwork)
                                                }
                                                return if (allowNetwork) null else forbiddenResponse()
                                            }

                                            override fun shouldOverrideUrlLoading(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): Boolean {
                                                val target = request?.url?.toString() ?: return true
                                                return when (PluginHtmlSecurity.classifyNavigation(target)) {
                                                    NavigationAction.ALLOW_INTERNAL -> false
                                                    NavigationAction.PROMPT_EXTERNAL -> {
                                                        pendingExternalUrl = target
                                                        true
                                                    }
                                                    NavigationAction.BLOCK -> true
                                                }
                                            }

                                            override fun onRenderProcessGone(
                                                view: WebView?,
                                                detail: RenderProcessGoneDetail?
                                            ): Boolean {
                                                activeWebView?.destroy()
                                                activeWebView = null
                                                renderError = if (detail?.didCrash() == true) {
                                                    "WebView renderer crashed (main app and runtime are unaffected)."
                                                } else {
                                                    "WebView renderer was reclaimed by the system."
                                                }
                                                return true
                                            }
                                        }
                                        loadUrl(entryUrl)
                                    }
                                },
                                update = { wv ->
                                    if (wv.settings.javaScriptEnabled != jsEnabled) {
                                        wv.settings.javaScriptEnabled = jsEnabled
                                    }
                                }
                            )
                        }
                    }
                }

                pendingExternalUrl?.let { externalUrl ->
                    ConfirmDialog(
                        title = tr("在外部浏览器中打开链接？", "Open link in external browser?"),
                        text = externalUrl,
                        confirmLabel = tr("打开", "Open"),
                        onConfirm = {
                            pendingExternalUrl = null
                            openUrl(this@PluginHtmlViewerActivity, externalUrl)
                        },
                        onDismiss = { pendingExternalUrl = null }
                    )
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "Deprecated")
    @Suppress("DEPRECATION")
    private fun configureSandboxedSettings(ws: WebSettings, jsEnabled: Boolean) {
        ws.javaScriptEnabled = jsEnabled
        ws.domStorageEnabled = true
        ws.databaseEnabled = false
        ws.allowFileAccess = false
        ws.allowContentAccess = false
        ws.allowFileAccessFromFileURLs = false
        ws.allowUniversalAccessFromFileURLs = false
        ws.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        ws.setGeolocationEnabled(false)
        ws.builtInZoomControls = true
        ws.displayZoomControls = false
        ws.useWideViewPort = true
        ws.loadWithOverviewMode = true
        ws.cacheMode = WebSettings.LOAD_NO_CACHE
    }

    private fun serveFileResponse(file: File, allowNetwork: Boolean): WebResourceResponse {
        val mime = PluginHtmlSecurity.mimeTypeForPath(file.name)
        val encoding = if (PluginHtmlSecurity.isTextMime(mime)) "UTF-8" else null
        val headers = LinkedHashMap<String, String>()
        headers["X-Content-Type-Options"] = "nosniff"
        headers["Referrer-Policy"] = "no-referrer"
        if (mime == "text/html") {
            headers["Content-Security-Policy"] = PluginHtmlSecurity.buildCspHeader(allowNetwork)
        }
        return WebResourceResponse(
            mime,
            encoding,
            200,
            "OK",
            headers,
            FileInputStream(file)
        )
    }

    private fun notFoundResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        404,
        "Not Found",
        mapOf("X-Content-Type-Options" to "nosniff"),
        ByteArrayInputStream("Not found".toByteArray(Charsets.UTF_8))
    )

    private fun forbiddenResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        403,
        "Forbidden",
        mapOf("X-Content-Type-Options" to "nosniff"),
        ByteArrayInputStream("Blocked by DSHN offline sandbox".toByteArray(Charsets.UTF_8))
    )

    override fun onDestroy() {
        activeWebView?.let { wv ->
            runCatching {
                wv.stopLoading()
                wv.clearHistory()
                wv.destroy()
            }
        }
        activeWebView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CONTAINER_PATH = "container_path"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BUNDLE_NAME = "bundle_name"
        const val EXTRA_PANEL_ID = "panel_id"
        const val EXTRA_ALLOW_NETWORK = "allow_network"

        fun createIntent(
            context: Context,
            containerPath: String,
            title: String? = null,
            bundleName: String? = null,
            panelId: String? = null,
            allowNetwork: Boolean = false
        ): Intent = Intent(context, PluginHtmlViewerActivity::class.java).apply {
            putExtra(EXTRA_CONTAINER_PATH, containerPath)
            if (!title.isNullOrBlank()) putExtra(EXTRA_TITLE, title)
            if (!bundleName.isNullOrBlank()) putExtra(EXTRA_BUNDLE_NAME, bundleName)
            if (!panelId.isNullOrBlank()) putExtra(EXTRA_PANEL_ID, panelId)
            putExtra(EXTRA_ALLOW_NETWORK, allowNetwork)
        }
    }
}
