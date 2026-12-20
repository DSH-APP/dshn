package dev.dshn.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.runtime.ErrorLocalizer
import dev.dshn.app.runtime.GitPluginImporter
import dev.dshn.app.runtime.LocalPluginImporter
import dev.dshn.app.runtime.PluginBundleInfo
import dev.dshn.app.runtime.RuntimeLifecycleState
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnRadius
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.LocalHtmlViewerLauncher
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.components.DshnSecretField
import dev.dshn.core.ui.components.DshnSessionSkeletonList
import dev.dshn.core.ui.components.DshnSwitch
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr
import java.util.Locale

internal data class ParsedPluginSpecPreview(
    val packageName: String,
    val sourceZh: String,
    val sourceEn: String
)

internal object PluginInstallPreview {
    fun parseSpec(rawSpec: String): ParsedPluginSpecPreview {
        val spec = rawSpec.trim()
        return when {
            spec.startsWith("/") || spec.startsWith("./") || spec.startsWith("../") || spec.startsWith("file:") -> {
                val clean = spec.removePrefix("file:")
                val base = clean.trimEnd('/').substringAfterLast('/').ifBlank { clean }
                ParsedPluginSpecPreview(
                    packageName = base,
                    sourceZh = "容器本地路径：$clean",
                    sourceEn = "Container local path: $clean"
                )
            }
            spec.startsWith("github:") || spec.startsWith("git+") || spec.startsWith("https://") || spec.startsWith("http://") -> {
                val short = spec.removePrefix("github:").removePrefix("git+")
                    .substringAfter("://").trimEnd('/').removeSuffix(".git")
                val pkg = short.substringAfterLast('/').ifBlank { short }
                ParsedPluginSpecPreview(
                    packageName = pkg,
                    sourceZh = "Git / 远程源：$spec",
                    sourceEn = "Git / remote source: $spec"
                )
            }
            !spec.startsWith("@") && spec.contains("/") -> {
                val repo = spec.substringBefore('#')
                ParsedPluginSpecPreview(
                    packageName = repo.substringAfterLast('/').ifBlank { repo },
                    sourceZh = "GitHub 仓库：$spec",
                    sourceEn = "GitHub repository: $spec"
                )
            }
            else -> {
                val pkgName = if (spec.startsWith("@")) {
                    val secondAt = spec.indexOf('@', startIndex = 1)
                    if (secondAt > 1) spec.substring(0, secondAt) else spec
                } else {
                    spec.substringBefore('@')
                }.ifBlank { spec }
                ParsedPluginSpecPreview(
                    packageName = pkgName,
                    sourceZh = "npm 仓库：$spec",
                    sourceEn = "npm registry: $spec"
                )
            }
        }
    }
}

private sealed interface PendingPluginInstall {
    data class Spec(val rawSpec: String, val preview: ParsedPluginSpecPreview) : PendingPluginInstall
    data class OnDemandBundle(val bundle: PluginBundleInfo) : PendingPluginInstall
    data class LocalArchive(val uri: Uri, val displayName: String, val sizeBytes: Long?) : PendingPluginInstall
    data class GitRepo(val url: String, val ref: String, val subdir: String, val token: String, val displayLabel: String) : PendingPluginInstall
}

@Composable
fun PluginsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val runtime by vm.runtimeStatus.collectAsStateWithLifecycle()
    val snapshot by vm.pluginsSnapshot.collectAsStateWithLifecycle()
    val loading by vm.pluginsLoading.collectAsStateWithLifecycle()
    val busyName by vm.pluginsBusyName.collectAsStateWithLifecycle()
    val error by vm.pluginsError.collectAsStateWithLifecycle()
    val restartRequired by vm.pluginsRestartRequired.collectAsStateWithLifecycle()
    val localStagingBytes by vm.localPluginStagingBytes.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var installSpec by rememberSaveable { mutableStateOf("") }
    var showGitImportDialog by rememberSaveable { mutableStateOf(false) }
    var showOnDemandBundles by rememberSaveable { mutableStateOf(false) }
    var showCoreBundles by rememberSaveable { mutableStateOf(false) }
    var pendingInstall by remember { mutableStateOf<PendingPluginInstall?>(null) }
    var pendingRemove by remember { mutableStateOf<PluginBundleInfo?>(null) }
    var confirmClearStaging by remember { mutableStateOf(false) }

    val localPluginPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val displayName = LocalPluginImporter.resolveDisplayName(context, uri)
                ?: uri.lastPathSegment
                ?: "local-plugin"
            val sizeBytes = LocalPluginImporter.resolveFileSize(context, uri)
            pendingInstall = PendingPluginInstall.LocalArchive(uri, displayName, sizeBytes)
        }
    }

    val runtimeUsable = runtime.state == RuntimeLifecycleState.HEALTHY || runtime.state == RuntimeLifecycleState.DEGRADED

    LaunchedEffect(Unit) {
        vm.refreshLocalPluginStagingBytes()
    }

    LaunchedEffect(runtimeUsable) {
        if (runtimeUsable) {
            vm.refreshPlugins()
        }
    }

    val bundles = snapshot?.bundles.orEmpty()
    val installedExternal = remember(bundles) {
        bundles.filter { it.isProfileInstalled }.sortedBy { it.displayName.lowercase() }
    }
    val shippedOptional = remember(bundles) {
        bundles.filter { it.isShippedBuiltIn && !it.isProtected && it.optional && it.listedByDefault }
            .sortedWith(compareByDescending<PluginBundleInfo> { it.enabled }.thenBy { it.displayName.lowercase() })
    }
    val officialOnDemand = remember(bundles) {
        bundles.filter { it.isOnDemandMissing && it.official && it.listedByDefault }
            .sortedBy { it.displayName.lowercase() }
    }
    val coreBuiltIn = remember(bundles) {
        bundles.filter { it.isProtected || (it.isShippedBuiltIn && !it.optional) }
            .sortedBy { it.name.lowercase() }
    }

    SecondaryScaffold(
        title = tr("插件管理", "Plugins"),
        subtitle = snapshot?.let { "${bundles.count { b -> b.enabled }} " + tr("项已启用 · profile: ${it.profile}", "enabled · profile: ${it.profile}") },
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { vm.refreshPlugins() },
                enabled = runtimeUsable && !loading && busyName == null,
                modifier = Modifier.testTag("plugins_refresh_button")
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = tr("刷新", "Refresh"))
                }
            }
        }
    ) { inner ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.Top
        ) {
            if (!runtimeUsable) {
                item(key = "banner_runtime") {
                    InfoBanner(
                        title = tr("运行环境尚未启动", "Runtime is not running"),
                        text = tr("启动本地运行环境后即可浏览、开关或导入 DSH 插件。", "Start the runtime to browse, toggle, or import DSH plugins."),
                        tone = PillTone.WARNING,
                        actionLabel = if (runtime.state == RuntimeLifecycleState.STARTING) null else tr("启动", "Start"),
                        progress = runtime.state == RuntimeLifecycleState.STARTING,
                        onAction = { vm.startRuntimeAndAttach() }
                    )
                    Spacer(Modifier.height(18.dp))
                }
            }

            if (restartRequired) {
                item(key = "banner_restart") {
                    InfoBanner(
                        title = tr("需要重启运行环境", "Restart required"),
                        text = tr("插件变更将在重启运行环境后生效。", "Restart the runtime for plugin changes to take effect."),
                        tone = PillTone.WARNING,
                        actionLabel = tr("立即重启", "Restart"),
                        onAction = { vm.restartRuntime() }
                    )
                    Spacer(Modifier.height(18.dp))
                }
            }

            if (runtimeUsable && snapshot?.available == true && snapshot?.pnpmAvailable == false) {
                item(key = "banner_pnpm") {
                    val installingPnpm = busyName == "__pnpm__" || busyName == "__install__"
                    InfoBanner(
                        text = tr(
                            "首次安装外部插件会自动准备 pnpm；也可点右侧提前预装。",
                            "pnpm is prepared automatically on first external install, or pre-install now."
                        ),
                        tone = PillTone.INFO,
                        progress = installingPnpm,
                        actionLabel = if (installingPnpm) null else tr("预装 pnpm", "Install pnpm"),
                        onAction = { vm.installPnpm() }
                    )
                    Spacer(Modifier.height(18.dp))
                }
            }

            if (!error.isNullOrBlank()) {
                item(key = "banner_error") {
                    InfoBanner(
                        text = error.orEmpty(),
                        tone = PillTone.ERROR,
                        actionLabel = if (runtimeUsable) tr("重试", "Retry") else null,
                        onAction = { vm.refreshPlugins() }
                    )
                    Spacer(Modifier.height(18.dp))
                }
            }

            // Compact Install / Import Card
            if (runtimeUsable) {
                item(key = "card_install") {
                    val installing = busyName == "__install__"
                    SettingsGroup(tr("安装与导入", "Install & import")) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DshnTextField(
                                    value = installSpec,
                                    onValueChange = { installSpec = it },
                                    enabled = !installing && busyName == null,
                                    placeholder = tr("npm 包名 / owner/repo / 容器路径", "npm pkg / owner/repo / path"),
                                    monospace = true,
                                    inputTestTag = "plugins_install_input",
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val trimmed = installSpec.trim()
                                        if (trimmed.isNotEmpty()) {
                                            pendingInstall = PendingPluginInstall.Spec(
                                                rawSpec = trimmed,
                                                preview = PluginInstallPreview.parseSpec(trimmed)
                                            )
                                        }
                                    },
                                    enabled = installSpec.isNotBlank() && busyName == null,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                                    shape = DshnShape.S,
                                    modifier = Modifier.testTag("plugins_install_button")
                                ) {
                                    if (installing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(tr("安装", "Install"))
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { showGitImportDialog = true },
                                    enabled = busyName == null,
                                    shape = DshnShape.S,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("plugins_import_git_button")
                                ) {
                                    Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("Git 仓库", "Git repo"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FilledTonalButton(
                                    onClick = { localPluginPicker.launch(arrayOf("*/*")) },
                                    enabled = busyName == null,
                                    shape = DshnShape.S,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("plugins_import_local_button")
                                ) {
                                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("本地压缩包", "Local archive"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            if (localStagingBytes > 0L) {
                                val mb = String.format(Locale.US, "%.1f", localStagingBytes / (1024.0 * 1024.0))
                                TextButton(
                                    onClick = { confirmClearStaging = true },
                                    enabled = busyName == null,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .testTag("plugins_clear_staging_button")
                                ) {
                                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr("清理暂存 ($mb MB)", "Clear staging ($mb MB)"), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }
            }

            if (runtimeUsable && loading && snapshot == null) {
                item(key = "loading_plugins") {
                    DshnSessionSkeletonList(count = 4, modifier = Modifier.padding(vertical = 4.dp))
                    Spacer(Modifier.height(18.dp))
                }
            }

            // 1. User-installed external bundles
            if (installedExternal.isNotEmpty()) {
                pluginBundleLazySection(
                    sectionKey = "external",
                    titleZh = "已安装插件 (${installedExternal.size})",
                    titleEn = "Installed (${installedExternal.size})",
                    bundles = installedExternal,
                    busyPredicate = { busyName == it.name },
                    anyBusy = busyName != null,
                    onToggle = { bundle, enabled -> vm.setPluginEnabled(bundle.name, enabled) },
                    onInstall = { bundle -> pendingInstall = PendingPluginInstall.OnDemandBundle(bundle) },
                    onRequestRemove = { bundle -> pendingRemove = bundle }
                )
            }

            // 2. Shipped official optional bundles
            if (shippedOptional.isNotEmpty()) {
                pluginBundleLazySection(
                    sectionKey = "shipped_optional",
                    titleZh = "内置可选插件 (${shippedOptional.size})",
                    titleEn = "Built-in optional (${shippedOptional.size})",
                    footerZh = "已随安装包内置，免下载，开关后重启生效。",
                    footerEn = "Bundled offline; toggle and restart runtime to apply.",
                    bundles = shippedOptional,
                    busyPredicate = { busyName == it.name },
                    anyBusy = busyName != null,
                    onToggle = { bundle, enabled -> vm.setPluginEnabled(bundle.name, enabled) },
                    onInstall = { bundle -> vm.installPlugin(bundle.name) },
                    onRequestRemove = null
                )
            }

            // 3. Official on-demand bundles — collapsed by default so 20+ uninstalled catalog packages don't drown active plugins
            if (officialOnDemand.isNotEmpty()) {
                collapsiblePluginBundleLazySection(
                    sectionKey = "on_demand",
                    groupTitleZh = "官方扩展目录",
                    groupTitleEn = "Official catalog",
                    rowTitleZh = "官方按需插件",
                    rowTitleEn = "Official on-demand plugins",
                    rowIcon = Icons.Rounded.Download,
                    rowValueZh = "${officialOnDemand.size} 项可安装",
                    rowValueEn = "${officialOnDemand.size} available",
                    expanded = showOnDemandBundles,
                    onToggleExpanded = { showOnDemandBundles = !showOnDemandBundles },
                    footerZh = if (showOnDemandBundles) "点击「安装」将在容器内通过 pnpm 按需下载并接入当前 profile。" else null,
                    footerEn = if (showOnDemandBundles) "Tap Install to download on demand via pnpm inside the container." else null,
                    bundles = officialOnDemand,
                    busyPredicate = { busyName == it.name || busyName == "__install__" },
                    anyBusy = busyName != null,
                    onToggle = { bundle, enabled -> vm.setPluginEnabled(bundle.name, enabled) },
                    onInstall = { bundle -> pendingInstall = PendingPluginInstall.OnDemandBundle(bundle) },
                    onRequestRemove = null
                )
            }

            // 4. Core protected bundles — collapsed into a single calm disclosure row by default!
            if (coreBuiltIn.isNotEmpty()) {
                collapsiblePluginBundleLazySection(
                    sectionKey = "core",
                    groupTitleZh = "底层组件",
                    groupTitleEn = "System bundles",
                    rowTitleZh = "核心内置组件",
                    rowTitleEn = "Core built-in bundles",
                    rowIcon = Icons.Rounded.Shield,
                    rowValueZh = "${coreBuiltIn.size} 项运行中",
                    rowValueEn = "${coreBuiltIn.size} active",
                    expanded = showCoreBundles,
                    onToggleExpanded = { showCoreBundles = !showCoreBundles },
                    footerZh = if (showCoreBundles) "核心组件维持 ACP 与基础工具运行，受保护不可停用。" else null,
                    footerEn = if (showCoreBundles) "Core bundles power ACP and base tools and cannot be disabled." else null,
                    bundles = coreBuiltIn,
                    busyPredicate = { false },
                    anyBusy = busyName != null,
                    onToggle = { _, _ -> },
                    onInstall = { _ -> },
                    onRequestRemove = null,
                    compact = true
                )
            }
        }
    }

    pendingInstall?.let { req ->
        val (pkgLabel, sourceZh, sourceEn) = when (req) {
            is PendingPluginInstall.Spec -> Triple(req.preview.packageName, req.preview.sourceZh, req.preview.sourceEn)
            is PendingPluginInstall.OnDemandBundle -> Triple(
                if (req.bundle.displayName != req.bundle.name) "${req.bundle.displayName} (${req.bundle.name})" else req.bundle.name,
                "DSH 官方按需包（经 pnpm 下载）",
                "Official DSH on-demand bundle (via pnpm)"
            )
            is PendingPluginInstall.LocalArchive -> {
                val sizeSuffix = req.sizeBytes?.let { bytes ->
                    val kb = bytes / 1024.0
                    if (kb >= 1024.0) String.format(Locale.US, " (%.1f MB)", kb / 1024.0)
                    else String.format(Locale.US, " (%.0f KB)", kb.coerceAtLeast(1.0))
                }.orEmpty()
                Triple(req.displayName, "手机本地文件$sizeSuffix", "Local device archive$sizeSuffix")
            }
            is PendingPluginInstall.GitRepo -> Triple(
                req.displayLabel,
                "Git 仓库：${req.url}${if (req.ref.isNotBlank()) " #${req.ref}" else ""}${if (req.subdir.isNotBlank()) " (${req.subdir})" else ""}",
                "Git repo: ${req.url}${if (req.ref.isNotBlank()) " #${req.ref}" else ""}${if (req.subdir.isNotBlank()) " (${req.subdir})" else ""}"
            )
        }
        ConfirmDialog(
            title = tr("确认安装插件？", "Confirm plugin install?"),
            text = tr(
                "包名：$pkgLabel\n来源：$sourceZh\n\n安全提示：插件安装脚本将在容器内执行并可访问工作区与环境变量，请仅安装信任来源。",
                "Package: $pkgLabel\nSource: $sourceEn\n\nSecurity warning: install scripts run inside the container with workspace access. Install only from trusted sources."
            ),
            confirmLabel = tr("确认安装", "Install"),
            onConfirm = {
                when (req) {
                    is PendingPluginInstall.Spec -> vm.installPlugin(req.rawSpec) { ok ->
                        if (ok) installSpec = ""
                    }
                    is PendingPluginInstall.OnDemandBundle -> vm.installPlugin(req.bundle.name)
                    is PendingPluginInstall.LocalArchive -> vm.importLocalPlugin(context, req.uri)
                    is PendingPluginInstall.GitRepo -> vm.importGitPlugin(
                        url = req.url,
                        ref = req.ref,
                        subdir = req.subdir,
                        accessToken = req.token
                    )
                }
                pendingInstall = null
            },
            onDismiss = { pendingInstall = null }
        )
    }

    if (showGitImportDialog) {
        GitPluginImportDialog(
            onSubmit = { url, ref, subdir, token ->
                val parsed = GitPluginImporter.parseGitSpec(url, explicitRef = ref, explicitSubdir = subdir)
                val label = parsed.getOrNull()?.displayLabel ?: url.trim()
                showGitImportDialog = false
                pendingInstall = PendingPluginInstall.GitRepo(
                    url = url.trim(),
                    ref = ref.trim(),
                    subdir = subdir.trim(),
                    token = token.trim(),
                    displayLabel = label
                )
            },
            onDismiss = { showGitImportDialog = false }
        )
    }

    if (confirmClearStaging) {
        ConfirmDialog(
            title = tr("清理本地插件暂存？", "Clear local plugin staging?"),
            text = tr(
                "将删除 /root/.dsh/local-plugins/ 下的暂存归档以释放空间。",
                "Deletes staged archives under /root/.dsh/local-plugins/ to free disk space."
            ),
            confirmLabel = tr("清理", "Clear"),
            destructive = true,
            onConfirm = {
                vm.clearLocalPluginStaging()
                confirmClearStaging = false
            },
            onDismiss = { confirmClearStaging = false }
        )
    }

    pendingRemove?.let { target ->
        ConfirmDialog(
            title = tr("卸载插件？", "Remove plugin?"),
            text = tr(
                "确定卸载「${target.displayName}」（${target.name}）吗？重启运行环境后生效。",
                "Remove \"${target.displayName}\" (${target.name})? Restart runtime to apply."
            ),
            confirmLabel = tr("卸载", "Remove"),
            destructive = true,
            onConfirm = {
                vm.removePlugin(target.name)
                pendingRemove = null
            },
            onDismiss = { pendingRemove = null }
        )
    }
}

private fun LazyListScope.pluginBundleLazySection(
    sectionKey: String,
    titleZh: String,
    titleEn: String,
    bundles: List<PluginBundleInfo>,
    busyPredicate: (PluginBundleInfo) -> Boolean,
    anyBusy: Boolean,
    onToggle: (PluginBundleInfo, Boolean) -> Unit,
    onInstall: (PluginBundleInfo) -> Unit,
    onRequestRemove: ((PluginBundleInfo) -> Unit)?,
    footerZh: String? = null,
    footerEn: String? = null,
    compact: Boolean = false
) {
    item(key = "${sectionKey}_header") {
        Text(
            text = tr(titleZh, titleEn),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
        )
    }
    itemsIndexed(
        items = bundles,
        key = { _, bundle -> "${sectionKey}_${bundle.name}" }
    ) { idx, bundle ->
        val semantic = LocalDshnColors.current
        val isFirst = idx == 0
        val isLast = idx == bundles.lastIndex
        Surface(
            shape = RoundedCornerShape(
                topStart = if (isFirst) 20.dp else 0.dp,
                topEnd = if (isFirst) 20.dp else 0.dp,
                bottomStart = if (isLast) 20.dp else 0.dp,
                bottomEnd = if (isLast) 20.dp else 0.dp
            ),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, semantic.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                if (idx > 0) SettingsDivider(indent = 14.dp)
                PluginBundleRow(
                    bundle = bundle,
                    busy = busyPredicate(bundle),
                    anyBusy = anyBusy,
                    onToggle = { onToggle(bundle, it) },
                    onInstall = { onInstall(bundle) },
                    onRequestRemove = onRequestRemove?.let { cb -> { cb(bundle) } },
                    compact = compact
                )
            }
        }
    }
    item(key = "${sectionKey}_footer") {
        if (!footerZh.isNullOrBlank() && !footerEn.isNullOrBlank()) {
            Text(
                text = tr(footerZh, footerEn),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
    }
}

private fun LazyListScope.collapsiblePluginBundleLazySection(
    sectionKey: String,
    groupTitleZh: String,
    groupTitleEn: String,
    rowTitleZh: String,
    rowTitleEn: String,
    rowIcon: androidx.compose.ui.graphics.vector.ImageVector,
    rowValueZh: String,
    rowValueEn: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    footerZh: String?,
    footerEn: String?,
    bundles: List<PluginBundleInfo>,
    busyPredicate: (PluginBundleInfo) -> Boolean,
    anyBusy: Boolean,
    onToggle: (PluginBundleInfo, Boolean) -> Unit,
    onInstall: (PluginBundleInfo) -> Unit,
    onRequestRemove: ((PluginBundleInfo) -> Unit)?,
    compact: Boolean = false
) {
    item(key = "${sectionKey}_header") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = tr(groupTitleZh, groupTitleEn),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp)
            )
            val semantic = LocalDshnColors.current
            Surface(
                shape = RoundedCornerShape(
                    topStart = DshnRadius.L,
                    topEnd = DshnRadius.L,
                    bottomStart = if (expanded) 0.dp else DshnRadius.L,
                    bottomEnd = if (expanded) 0.dp else DshnRadius.L
                ),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, semantic.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                SettingsRow(
                    title = tr(rowTitleZh, rowTitleEn),
                    icon = rowIcon,
                    value = tr(rowValueZh, rowValueEn),
                    showChevron = false,
                    trailing = {
                        Icon(
                            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline
                        )
                    },
                    onClick = onToggleExpanded
                )
            }
        }
    }
    if (expanded) {
        itemsIndexed(
            items = bundles,
            key = { _, bundle -> "${sectionKey}_${bundle.name}" }
        ) { idx, bundle ->
            val semantic = LocalDshnColors.current
            val isLast = idx == bundles.lastIndex
            Surface(
                shape = RoundedCornerShape(
                    topStart = 0.dp,
                    topEnd = 0.dp,
                    bottomStart = if (isLast) DshnRadius.L else 0.dp,
                    bottomEnd = if (isLast) DshnRadius.L else 0.dp
                ),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, semantic.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsDivider(indent = 14.dp)
                    PluginBundleRow(
                        bundle = bundle,
                        busy = busyPredicate(bundle),
                        anyBusy = anyBusy,
                        onToggle = { onToggle(bundle, it) },
                        onInstall = { onInstall(bundle) },
                        onRequestRemove = onRequestRemove?.let { cb -> { cb(bundle) } },
                        compact = compact
                    )
                }
            }
        }
    }
    item(key = "${sectionKey}_footer") {
        if (!footerZh.isNullOrBlank() && !footerEn.isNullOrBlank()) {
            Text(
                text = tr(footerZh, footerEn),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun GitPluginImportDialog(
    onSubmit: (url: String, ref: String, subdir: String, token: String) -> Unit,
    onDismiss: () -> Unit
) {
    var url by rememberSaveable { mutableStateOf("") }
    var ref by rememberSaveable { mutableStateOf("") }
    var subdir by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf("") }
    val validation = remember(url, ref, subdir) {
        if (url.isBlank()) null
        else GitPluginImporter.parseGitSpec(url, explicitRef = ref, explicitSubdir = subdir).exceptionOrNull()?.message
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DshnShape.XL,
        title = { Text(tr("从 Git 仓库导入插件", "Import plugin from Git")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DshnTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = tr("仓库地址（支持 GitHub / GitLab / Gitee）", "Repository URL"),
                    placeholder = "https://github.com/owner/dsh-plugin",
                    monospace = true,
                    isError = !validation.isNullOrBlank(),
                    supportingText = validation,
                    inputTestTag = "plugins_git_url_input"
                )
                DshnTextField(
                    value = ref,
                    onValueChange = { ref = it },
                    label = tr("分支 / Tag（选填）", "Branch / Tag (optional)"),
                    placeholder = "main",
                    monospace = true
                )
                DshnTextField(
                    value = subdir,
                    onValueChange = { subdir = it },
                    label = tr("子目录（Monorepo 选填）", "Subdirectory (optional)"),
                    placeholder = "packages/my-plugin",
                    monospace = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false)
                )
                DshnSecretField(
                    value = token,
                    onValueChange = { token = it },
                    label = tr("Access Token（私有库选填，不落盘）", "Access Token (optional, not saved)"),
                    placeholder = "ghp_..."
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) }
        },
        confirmButton = {
            Button(
                enabled = url.isNotBlank() && validation == null,
                shape = DshnShape.S,
                onClick = { onSubmit(url, ref, subdir, token) },
                modifier = Modifier.testTag("plugins_git_confirm_button")
            ) {
                Text(tr("下一步", "Next"))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginBundleRow(
    bundle: PluginBundleInfo,
    busy: Boolean,
    anyBusy: Boolean,
    onToggle: (Boolean) -> Unit,
    onInstall: () -> Unit,
    onRequestRemove: (() -> Unit)?,
    compact: Boolean = false
) {
    val htmlViewer = LocalHtmlViewerLauncher.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = if (compact) 9.dp else 11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = bundle.displayName,
                        style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!bundle.version.isNullOrBlank()) {
                        Text(
                            text = "v${bundle.version}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    when {
                        bundle.isProtected -> if (!compact) StatusPill(tr("核心", "Core"), PillTone.NEUTRAL)
                        bundle.enabled -> StatusPill(tr("已启用", "On"), PillTone.SUCCESS)
                        bundle.isOnDemandMissing -> StatusPill(tr("按需", "On-demand"), PillTone.INFO)
                    }
                }
                if (bundle.name != bundle.displayName) {
                    Text(
                        text = bundle.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when {
                busy -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                bundle.isProtected -> Spacer(Modifier.width(2.dp))
                bundle.isOnDemandMissing -> {
                    FilledTonalButton(
                        onClick = onInstall,
                        enabled = !anyBusy,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                        shape = DshnShape.S
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("安装", "Install"), style = MaterialTheme.typography.labelMedium)
                    }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (bundle.removable && onRequestRemove != null) {
                            val delInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = onRequestRemove,
                                enabled = !anyBusy,
                                interactionSource = delInteraction,
                                modifier = Modifier
                                    .size(DshnSpace.TouchTarget)
                                    .pressFeedback(delInteraction, DshnMotion.PressScale)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = tr("卸载", "Remove"),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DshnSwitch(
                            checked = bundle.enabled,
                            onCheckedChange = onToggle,
                            enabled = !anyBusy
                        )
                    }
                }
            }
        }

        if (!compact && bundle.description.isNotBlank()) {
            Text(
                text = bundle.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        val launchablePanels = bundle.uiPanels.filter { !it.entryPath.isNullOrBlank() }
        if (!compact && bundle.enabled && launchablePanels.isNotEmpty() && htmlViewer != null) {
            FlowRow(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (panel in launchablePanels) {
                    val entryPath = panel.entryPath ?: continue
                    Surface(
                        onClick = {
                            htmlViewer.openLocalHtml(
                                containerPath = entryPath,
                                title = panel.title,
                                bundleName = bundle.name,
                                panelId = panel.id,
                                allowNetwork = panel.allowNetwork
                            )
                        },
                        shape = DshnShape.S,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Code,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = tr("打开面板 · ${panel.title}", "Open panel · ${panel.title}"),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        val actionableError = bundle.errorMessage?.takeIf { msg ->
            msg.isNotBlank() && !bundle.isOnDemandMissing
        }
        if (actionableError != null) {
            Text(
                text = tr(
                    "提示：${ErrorLocalizer.localize(actionableError, isZh = true)}",
                    "Note: ${ErrorLocalizer.localize(actionableError, isZh = false)}"
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
