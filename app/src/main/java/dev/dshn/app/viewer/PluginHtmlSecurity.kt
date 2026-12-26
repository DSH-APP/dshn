package dev.dshn.app.viewer

import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

enum class NavigationAction {
    ALLOW_INTERNAL,
    PROMPT_EXTERNAL,
    BLOCK
}

enum class HtmlTargetError {
    INVALID_PATH,
    UNSUPPORTED_EXTENSION,
    BLOCKED_SANDBOX,
    NOT_FOUND,
    NOT_A_FILE,
    UNREADABLE
}

sealed interface HtmlTargetResolution {
    data class Ready(val panelRootDir: File, val entryFile: File) : HtmlTargetResolution
    data class Failed(val error: HtmlTargetError, val containerPath: String) : HtmlTargetResolution
}

/**
 * Pure-JVM security helpers for [PluginHtmlViewerActivity].
 *
 * Enforces the invariants from `docs/architecture/plugin-html-viewer-plan.md`:
 * - Virtual HTTPS origin (`https://plugin-local.dshn.invalid/...`) instead of `file://`.
 * - Canonical path confinement (blocks `..`, symlink escapes, NUL bytes, and DSHN secret paths).
 * - Default offline CSP header (`connect-src 'none'` unless panel explicitly enables network).
 * - Strict navigation classification (blocks `file://`, `content://`, `intent://`, `javascript:`).
 */
object PluginHtmlSecurity {
    const val VIRTUAL_HOST = "plugin-local.dshn.invalid"
    const val VIRTUAL_ORIGIN = "https://$VIRTUAL_HOST"

    private val PROTECTED_MARKERS = listOf(
        "files/security",
        "secrets.enc",
        "adb_identity.enc",
        "audit.jsonl",
        ".credentials.yaml",
        "agent_secrets.enc",
        "third_party_keys.enc",
        "deepseek_account.enc"
    )

    fun containsProtectedMarker(path: String): Boolean {
        val norm = path.replace('\\', '/').lowercase()
        return PROTECTED_MARKERS.any { norm.contains(it) }
    }

    fun buildVirtualUrl(bundleName: String, panelId: String, entryRelPath: String): String {
        val safeBundle = encodeSegment(bundleName.ifBlank { "local" })
        val safePanel = encodeSegment(panelId.ifBlank { "preview" })
        val cleanRel = entryRelPath.replace('\\', '/').trimStart('/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/") { encodeSegment(it) }
        return "$VIRTUAL_ORIGIN/$safeBundle/$safePanel/$cleanRel"
    }

    private fun encodeSegment(seg: String): String =
        URLEncoder.encode(seg, Charsets.UTF_8.name()).replace("+", "%20")

    private fun decodeSegment(seg: String): String? = runCatching {
        URLDecoder.decode(seg.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrNull()

    /**
     * Resolves an intercepted `https://plugin-local.dshn.invalid/<bundle>/<panel>/<rel...>` URL
     * strictly inside [panelRootDir]. Returns `null` on any escape, invalid path, or missing file.
     */
    fun resolveVirtualResource(requestUrl: String, panelRootDir: File): File? {
        val uri = runCatching { URI(requestUrl) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.host.equals(VIRTUAL_HOST, ignoreCase = true)) return null
        val rawPath = uri.rawPath ?: return null
        if (rawPath.indexOf('\u0000') >= 0) return null

        val parts = rawPath.trimStart('/').split('/')
        // Expected: <bundle>/<panel>/<relative-path...>
        if (parts.size < 3) return null
        val relDecodedParts = mutableListOf<String>()
        for (i in 2 until parts.size) {
            val decoded = decodeSegment(parts[i]) ?: return null
            if (decoded.isEmpty() || decoded == ".") continue
            if (decoded == ".." || decoded.contains('/') || decoded.contains('\\') || decoded.indexOf('\u0000') >= 0) {
                return null
            }
            relDecodedParts.add(decoded)
        }
        val relPath = relDecodedParts.joinToString("/")
        if (containsProtectedMarker(relPath)) return null

        val canonicalRoot = runCatching { panelRootDir.canonicalFile }.getOrNull() ?: return null
        var candidate = if (relPath.isEmpty()) canonicalRoot else File(canonicalRoot, relPath)
        candidate = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        if (!isSameOrInside(canonicalRoot, candidate)) return null
        if (containsProtectedMarker(candidate.path)) return null
        if (candidate.isDirectory) {
            val idx = runCatching { File(candidate, "index.html").canonicalFile }.getOrNull() ?: return null
            if (!isSameOrInside(canonicalRoot, idx) || containsProtectedMarker(idx.path)) return null
            candidate = idx
        }
        return candidate.takeIf { it.isFile }
    }

    /**
     * Resolves a container path (e.g. `/root/report.html` or `/mnt/workspace/demo/index.html`)
     * to a host `(panelRootDir, entryFile)` pair strictly confined inside allowed container roots.
     */
    fun resolveContainerHtmlTarget(
        rootfs: File,
        containerPath: String,
        extraWorkspaceHostDir: File? = null
    ): Pair<File, File>? = when (val res = resolveContainerHtmlTargetDetailed(rootfs, containerPath, extraWorkspaceHostDir)) {
        is HtmlTargetResolution.Ready -> res.panelRootDir to res.entryFile
        is HtmlTargetResolution.Failed -> null
    }

    /**
     * Same confinement rules as [resolveContainerHtmlTarget], returning a typed failure reason so
     * the viewer UI can distinguish missing files from sandbox rejections or permission errors.
     */
    fun resolveContainerHtmlTargetDetailed(
        rootfs: File,
        containerPath: String,
        extraWorkspaceHostDir: File? = null
    ): HtmlTargetResolution {
        val raw = containerPath.trim().removePrefix("file://").replace('\\', '/')
        if (!raw.startsWith("/") || raw.indexOf('\u0000') >= 0) {
            return HtmlTargetResolution.Failed(HtmlTargetError.INVALID_PATH, containerPath)
        }
        val lowerRaw = raw.lowercase()
        if (!lowerRaw.endsWith(".html") && !lowerRaw.endsWith(".htm")) {
            return HtmlTargetResolution.Failed(HtmlTargetError.UNSUPPORTED_EXTENSION, raw)
        }
        if (containsProtectedMarker(raw)) {
            return HtmlTargetResolution.Failed(HtmlTargetError.BLOCKED_SANDBOX, raw)
        }
        val segments = raw.split('/').filter { it.isNotEmpty() }
        if (segments.any { it == ".." }) {
            return HtmlTargetResolution.Failed(HtmlTargetError.BLOCKED_SANDBOX, raw)
        }

        val (allowedRoot, hostTarget) = when {
            raw.startsWith("/root/") -> {
                val rootHost = File(rootfs, "root")
                rootHost to File(rootfs, raw.removePrefix("/"))
            }
            raw.startsWith("/mnt/workspace/") -> {
                val ws = extraWorkspaceHostDir ?: File(rootfs, "mnt/workspace")
                val rel = raw.removePrefix("/mnt/workspace/")
                ws to File(ws, rel)
            }
            else -> return HtmlTargetResolution.Failed(HtmlTargetError.BLOCKED_SANDBOX, raw)
        }

        val canonicalAllowed = runCatching { allowedRoot.canonicalFile }.getOrNull()
            ?: return HtmlTargetResolution.Failed(HtmlTargetError.BLOCKED_SANDBOX, raw)
        val isSymlink = runCatching { java.nio.file.Files.isSymbolicLink(hostTarget.toPath()) }.getOrDefault(false)
        if (!hostTarget.exists() && !isSymlink) {
            return HtmlTargetResolution.Failed(HtmlTargetError.NOT_FOUND, raw)
        }
        val canonicalTarget = runCatching { hostTarget.canonicalFile }.getOrNull()
            ?: return HtmlTargetResolution.Failed(HtmlTargetError.NOT_FOUND, raw)
        if (!isSameOrInside(canonicalAllowed, canonicalTarget)) {
            return HtmlTargetResolution.Failed(HtmlTargetError.BLOCKED_SANDBOX, raw)
        }
        if (containsProtectedMarker(canonicalTarget.path)) {
            return HtmlTargetResolution.Failed(HtmlTargetError.BLOCKED_SANDBOX, raw)
        }
        if (!canonicalTarget.exists()) {
            return HtmlTargetResolution.Failed(HtmlTargetError.NOT_FOUND, raw)
        }
        if (!canonicalTarget.isFile) {
            return HtmlTargetResolution.Failed(HtmlTargetError.NOT_A_FILE, raw)
        }
        if (!canonicalTarget.canRead()) {
            return HtmlTargetResolution.Failed(HtmlTargetError.UNREADABLE, raw)
        }
        val panelRoot = canonicalTarget.parentFile
            ?: return HtmlTargetResolution.Failed(HtmlTargetError.INVALID_PATH, raw)
        return HtmlTargetResolution.Ready(panelRoot, canonicalTarget)
    }

    fun isSameOrInside(root: File, target: File): Boolean {
        val rootPath = root.path.trimEnd(File.separatorChar)
        val targetPath = target.path
        return targetPath == rootPath || targetPath.startsWith(rootPath + File.separatorChar)
    }

    fun mimeTypeForPath(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs", "cjs" -> "text/javascript"
        "css" -> "text/css"
        "json", "map" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        "wasm" -> "application/wasm"
        "txt", "log" -> "text/plain"
        "md" -> "text/markdown"
        else -> "application/octet-stream"
    }

    fun isTextMime(mime: String): Boolean =
        mime.startsWith("text/") || mime == "application/json" || mime == "image/svg+xml"

    fun buildCspHeader(allowNetwork: Boolean): String {
        val connectSrc = if (allowNetwork) "'self' https: http: data: blob:" else "'none'"
        return "default-src 'self' data: blob:; " +
            "img-src 'self' data: blob:" + (if (allowNetwork) " https: http:;" else ";") + " " +
            "style-src 'self' 'unsafe-inline'; " +
            "script-src 'self' 'unsafe-inline'; " +
            "font-src 'self' data:; " +
            "connect-src $connectSrc; " +
            "object-src 'none'; frame-ancestors 'none'; base-uri 'self'"
    }

    fun classifyNavigation(url: String): NavigationAction {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return NavigationAction.BLOCK
        if (trimmed.equals("about:blank", ignoreCase = true)) return NavigationAction.ALLOW_INTERNAL
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return NavigationAction.BLOCK
        val scheme = uri.scheme?.lowercase() ?: return NavigationAction.BLOCK
        return when {
            scheme == "https" && uri.host.equals(VIRTUAL_HOST, ignoreCase = true) ->
                NavigationAction.ALLOW_INTERNAL
            scheme == "https" || scheme == "http" ->
                NavigationAction.PROMPT_EXTERNAL
            else -> NavigationAction.BLOCK
        }
    }
}
