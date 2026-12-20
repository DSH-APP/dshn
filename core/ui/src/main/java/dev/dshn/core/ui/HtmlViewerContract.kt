package dev.dshn.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Contract for launching the isolated `:webview` HTML viewer from feature modules
 * without coupling `:feature:*` directly to `:app`.
 */
fun interface HtmlViewerLauncher {
    fun openLocalHtml(
        containerPath: String,
        title: String?,
        bundleName: String?,
        panelId: String?,
        allowNetwork: Boolean
    )
}

val LocalHtmlViewerLauncher = staticCompositionLocalOf<HtmlViewerLauncher?> { null }

private val HTML_INLINE_PATH_REGEX = Regex(
    """(?:file://)?(/(?:root|mnt/workspace)/[^\s`'\"<>()\[\]{}，。；：！？、“”‘’（）【】《》]+?\.html?)(?=[\s`'\"<>()\[\]{},;:，。；：！？、“”‘’（）【】《》]|$)""",
    RegexOption.IGNORE_CASE
)

private val HTML_PROTECTED_MARKERS = listOf(
    "files/security",
    "secrets.enc",
    "adb_identity.enc",
    "audit.jsonl",
    ".credentials.yaml",
    "agent_secrets.enc",
    "third_party_keys.enc",
    "deepseek_account.enc"
)

/**
 * Extracts up to [maxItems] unique container `.html`/`.htm` file paths from assistant Markdown prose
 * so DSHN can surface quick one-tap "Preview in app" pills.
 */
fun extractHtmlPreviewPaths(text: String, maxItems: Int = 3): List<String> {
    if (text.isBlank() || maxItems <= 0) return emptyList()
    val seen = LinkedHashSet<String>()
    for (match in HTML_INLINE_PATH_REGEX.findAll(text)) {
        val candidate = match.groupValues[1].trim()
        if (candidate.contains("..") || candidate.contains('\u0000')) continue
        val lower = candidate.lowercase()
        if (HTML_PROTECTED_MARKERS.any { lower.contains(it) }) continue
        seen.add(candidate)
        if (seen.size >= maxItems) break
    }
    return seen.toList()
}
