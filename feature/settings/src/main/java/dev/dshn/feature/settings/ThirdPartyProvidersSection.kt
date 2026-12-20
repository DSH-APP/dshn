package dev.dshn.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dshn.app.data.ModelCapabilityCatalog
import dev.dshn.app.data.ThirdPartyModelEntry
import dev.dshn.app.data.ThirdPartyProviderConfig
import dev.dshn.app.data.isLoopbackBaseUrl
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnSecretField
import dev.dshn.core.ui.components.DshnSwitch
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ThirdPartyPreset(val label: String, val displayName: String, val baseUrl: String)

private val THIRD_PARTY_PRESETS = listOf(
    ThirdPartyPreset("OpenAI", "OpenAI", "https://api.openai.com/v1"),
    ThirdPartyPreset("Gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai"),
    ThirdPartyPreset("OpenRouter", "OpenRouter", "https://openrouter.ai/api/v1"),
    ThirdPartyPreset("硅基流动", "SiliconFlow", "https://api.siliconflow.cn/v1"),
    ThirdPartyPreset("火山方舟", "Volcengine Ark", "https://ark.cn-beijing.volces.com/api/v3")
)

@Composable
internal fun ThirdPartyProvidersSection(
    providers: List<ThirdPartyProviderConfig>,
    keyMasks: Map<String, String>,
    fetchStates: Map<String, ThirdPartyFetchUiState>,
    onAddProvider: (displayName: String, baseUrl: String, apiKey: String) -> Unit,
    onUpdateProvider: (id: String, displayName: String, baseUrl: String, newApiKey: String?, enabled: Boolean) -> Unit,
    onSetProviderEnabled: (id: String, enabled: Boolean) -> Unit,
    onSaveApiKey: (id: String, rawKey: String) -> Unit,
    onDeleteProvider: (id: String) -> Unit,
    onFetchModelsManually: (id: String, overrideBaseUrl: String?, overrideApiKey: String?) -> Unit,
    onToggleModelEnabled: (providerId: String, modelId: String, enabled: Boolean) -> Unit,
    onSetFilteredModelsEnabled: (providerId: String, enabled: Boolean, query: String) -> Unit,
    onAddManualModel: (providerId: String, modelId: String, supportsImage: Boolean) -> Unit,
    onUpdateModel: (providerId: String, updated: ThirdPartyModelEntry) -> Unit,
    onTestModel: (providerId: String, modelId: String?) -> Unit,
    onRemoveModel: (providerId: String, modelId: String) -> Unit,
    onApplyToRuntime: () -> Unit
) {
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var editingProviderId by rememberSaveable { mutableStateOf<String?>(null) }
    var managingModelsProviderId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingProvider by remember { mutableStateOf<ThirdPartyProviderConfig?>(null) }
    var editingModelTarget by remember { mutableStateOf<Pair<String, ThirdPartyModelEntry>?>(null) }

    SettingsGroup(
        title = tr("第三方服务商（OpenAI 兼容）", "Third-party providers (OpenAI)"),
        footer = tr(
            "独立加密保存密钥；拉取或添加模型并勾选后，即可在对话顶栏切换使用。",
            "Keys are encrypted separately. Fetch or add models and enable the ones you want in chat."
        ),
        headerAction = if (providers.isNotEmpty()) {
            {
                TextButton(
                    onClick = { showAddSheet = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("settings_toggle_add_third_party_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(tr("添加", "Add"), style = MaterialTheme.typography.labelMedium)
                }
            }
        } else null
    ) {
        if (providers.isEmpty()) {
            SettingsRow(
                title = tr("添加第三方服务商", "Add third-party provider"),
                subtitle = tr("接入 OpenAI、Gemini、OpenRouter、硅基流动等接口", "Connect OpenAI, Gemini, OpenRouter, SiliconFlow, etc."),
                icon = Icons.Rounded.Hub,
                onClick = { showAddSheet = true },
                modifier = Modifier.testTag("settings_toggle_add_third_party_button")
            )
        } else {
            providers.forEachIndexed { idx, provider ->
                if (idx > 0) SettingsDivider(indent = 14.dp)
                ThirdPartyProviderItem(
                    provider = provider,
                    keyMask = keyMasks[provider.id],
                    fetchState = fetchStates[provider.id] ?: ThirdPartyFetchUiState(),
                    onSetEnabled = { onSetProviderEnabled(provider.id, it) },
                    onFetchModels = { onFetchModelsManually(provider.id, null, null) },
                    onOpenModels = { managingModelsProviderId = provider.id },
                    onTest = { onTestModel(provider.id, null) },
                    onEdit = { editingProviderId = provider.id },
                    onDelete = { deletingProvider = provider },
                    onApplyToRuntime = onApplyToRuntime
                )
            }
        }
    }

    if (showAddSheet) {
        ThirdPartyProviderFormSheet(
            existing = null,
            existingKeyMask = null,
            onSaveNew = { name, url, key ->
                onAddProvider(name, url, key)
                showAddSheet = false
            },
            onSaveExisting = { _, _, _, _ -> },
            onClearKey = {},
            onDismiss = { showAddSheet = false }
        )
    }

    val editingProvider = providers.firstOrNull { it.id == editingProviderId }
    if (editingProvider != null) {
        ThirdPartyProviderFormSheet(
            existing = editingProvider,
            existingKeyMask = keyMasks[editingProvider.id],
            onSaveNew = { _, _, _ -> },
            onSaveExisting = { name, url, newKey, enabled ->
                onUpdateProvider(editingProvider.id, name, url, newKey, enabled)
                editingProviderId = null
            },
            onClearKey = { onSaveApiKey(editingProvider.id, "") },
            onDismiss = { editingProviderId = null }
        )
    }

    val managingProvider = providers.firstOrNull { it.id == managingModelsProviderId }
    if (managingProvider != null) {
        ThirdPartyModelsSheet(
            provider = managingProvider,
            canConnect = !keyMasks[managingProvider.id].isNullOrBlank() || isLoopbackBaseUrl(managingProvider.baseUrl),
            fetchState = fetchStates[managingProvider.id] ?: ThirdPartyFetchUiState(),
            onFetchModels = { onFetchModelsManually(managingProvider.id, null, null) },
            onToggleModel = { mid, enabled -> onToggleModelEnabled(managingProvider.id, mid, enabled) },
            onSetFilteredEnabled = { enabled, q -> onSetFilteredModelsEnabled(managingProvider.id, enabled, q) },
            onAddManualModel = { mid, vision -> onAddManualModel(managingProvider.id, mid, vision) },
            onEditModel = { entry -> editingModelTarget = managingProvider.id to entry },
            onTestModel = { mid -> onTestModel(managingProvider.id, mid) },
            onRemoveModel = { mid -> onRemoveModel(managingProvider.id, mid) },
            onApplyToRuntime = onApplyToRuntime,
            onDismiss = { managingModelsProviderId = null }
        )
    }

    editingModelTarget?.let { (providerId, entry) ->
        val p = providers.firstOrNull { it.id == providerId }
        if (p != null) {
            ThirdPartyModelEditorDialog(
                providerBaseUrl = p.baseUrl,
                model = entry,
                onSave = { updated ->
                    onUpdateModel(providerId, updated)
                    editingModelTarget = null
                },
                onTestModel = { updated ->
                    editingModelTarget = null
                    onTestModel(providerId, updated.id)
                },
                onDismiss = { editingModelTarget = null }
            )
        }
    }

    deletingProvider?.let { target ->
        ConfirmDialog(
            title = tr("删除「${target.displayName}」？", "Delete \"${target.displayName}\"?"),
            text = tr(
                "将移除该服务商及其保存的第三方 API Key，不影响 DeepSeek 官方配置。",
                "Removes this provider and its stored API key. Official DeepSeek settings remain untouched."
            ),
            confirmLabel = tr("删除", "Delete"),
            destructive = true,
            onConfirm = {
                onDeleteProvider(target.id)
                deletingProvider = null
            },
            onDismiss = { deletingProvider = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThirdPartyProviderItem(
    provider: ThirdPartyProviderConfig,
    keyMask: String?,
    fetchState: ThirdPartyFetchUiState,
    onSetEnabled: (Boolean) -> Unit,
    onFetchModels: () -> Unit,
    onOpenModels: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onApplyToRuntime: () -> Unit
) {
    val semantic = LocalDshnColors.current
    val hasKey = !keyMask.isNullOrBlank()
    val canConnect = hasKey || isLoopbackBaseUrl(provider.baseUrl)
    val enabledCount = provider.enabledModels().size
    val totalCount = provider.models.size

    val statusTone = when {
        !provider.enabled -> PillTone.NEUTRAL
        !canConnect -> PillTone.WARNING
        enabledCount > 0 -> PillTone.SUCCESS
        else -> PillTone.INFO
    }
    val statusText = when {
        !provider.enabled -> tr("已停用", "Off")
        !canConnect -> tr("未设 Key", "No key")
        enabledCount > 0 -> tr("$enabledCount 个模型", "$enabledCount on")
        totalCount > 0 -> tr("未选模型", "0 selected")
        else -> tr("待拉取", "No models")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        provider.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    StatusPill(statusText, statusTone, showDot = true)
                }
                val hostShort = provider.baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
                val keyInfo = if (hasKey) keyMask else if (isLoopbackBaseUrl(provider.baseUrl)) tr("免 Key", "No key needed") else tr("无 Key", "Missing key")
                Text(
                    "$hostShort · $keyInfo",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (canConnect) MaterialTheme.colorScheme.onSurfaceVariant else semantic.warning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            DshnSwitch(checked = provider.enabled, onCheckedChange = onSetEnabled)
        }

        if (!fetchState.error.isNullOrBlank()) {
            InfoBanner(text = fetchState.error, tone = PillTone.ERROR)
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (totalCount == 0) {
                FilledTonalButton(
                    enabled = !fetchState.loading,
                    onClick = onFetchModels,
                    shape = DshnShape.S,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("third_party_fetch_models_${provider.id}")
                ) {
                    if (fetchState.loading) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(tr("拉取中…", "Fetching…"), style = MaterialTheme.typography.labelMedium)
                    } else {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr("拉取模型", "Fetch models"), style = MaterialTheme.typography.labelMedium)
                    }
                }
                OutlinedButton(
                    onClick = onOpenModels,
                    shape = DshnShape.S,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(tr("手动添加", "Manual"), style = MaterialTheme.typography.labelMedium)
                }
            } else {
                FilledTonalButton(
                    onClick = onOpenModels,
                    shape = DshnShape.S,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Checklist, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr("模型 ($enabledCount/$totalCount)", "Models ($enabledCount/$totalCount)"), style = MaterialTheme.typography.labelMedium)
                }
                IconButton(
                    enabled = !fetchState.loading,
                    onClick = onFetchModels,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("third_party_fetch_models_${provider.id}")
                ) {
                    if (fetchState.loading) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = tr("刷新模型列表", "Refresh models"), modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (canConnect) {
                TextButton(
                    onClick = onTest,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) { Text(tr("测试", "Test"), style = MaterialTheme.typography.labelMedium) }
            }
            TextButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) { Text(tr("编辑", "Edit"), style = MaterialTheme.typography.labelMedium) }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = tr("删除服务商", "Delete provider"),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (enabledCount > 0 && canConnect && provider.enabled) {
            TextButton(
                onClick = onApplyToRuntime,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(tr("同步到运行环境", "Sync to runtime"), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ThirdPartyProviderFormSheet(
    existing: ThirdPartyProviderConfig?,
    existingKeyMask: String?,
    onSaveNew: (displayName: String, baseUrl: String, apiKey: String) -> Unit,
    onSaveExisting: (displayName: String, baseUrl: String, newApiKey: String?, enabled: Boolean) -> Unit,
    onClearKey: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.displayName.orEmpty()) }
    var baseUrl by rememberSaveable(existing?.id) { mutableStateOf(existing?.baseUrl.orEmpty()) }
    var apiKey by rememberSaveable(existing?.id) { mutableStateOf("") }
    val hasExistingKey = !existingKeyMask.isNullOrBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (existing == null) tr("添加第三方服务商", "Add third-party provider")
                else tr("编辑服务商", "Edit provider"),
                style = MaterialTheme.typography.titleLarge
            )

            if (existing == null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (preset in THIRD_PARTY_PRESETS) {
                        DshnFilterChip(
                            selected = name == preset.displayName && baseUrl == preset.baseUrl,
                            onClick = {
                                name = preset.displayName
                                baseUrl = preset.baseUrl
                            },
                            label = preset.label
                        )
                    }
                }
            }

            DshnTextField(
                value = name,
                onValueChange = { name = it },
                label = tr("名称", "Provider name"),
                placeholder = "OpenAI / Gemini / SiliconFlow",
                inputTestTag = "third_party_new_name_input"
            )

            DshnTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = "Base URL",
                placeholder = "https://api.openai.com/v1",
                monospace = true,
                inputTestTag = "third_party_new_baseurl_input"
            )

            DshnSecretField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = if (existing != null && hasExistingKey) {
                    tr("API Key（当前 $existingKeyMask，留空不修改）", "API key (leave blank to keep $existingKeyMask)")
                } else {
                    tr("API Key（本机独立加密保存）", "API key (encrypted on device)")
                },
                placeholder = "sk-...",
                inputTestTag = "third_party_new_apikey_input"
            )

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (existing != null && hasExistingKey) {
                    TextButton(
                        onClick = onClearKey,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text(tr("清除 Key", "Clear key")) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) }
                Button(
                    enabled = name.isNotBlank() && baseUrl.isNotBlank(),
                    shape = DshnShape.S,
                    modifier = Modifier.testTag("third_party_add_save_button"),
                    onClick = {
                        if (existing == null) {
                            onSaveNew(name.trim(), baseUrl.trim(), apiKey.trim())
                        } else {
                            onSaveExisting(
                                name.trim(),
                                baseUrl.trim(),
                                apiKey.trim().takeIf { it.isNotEmpty() },
                                existing.enabled
                            )
                        }
                    }
                ) {
                    Text(if (existing == null) tr("添加", "Add") else tr("保存", "Save"))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThirdPartyModelsSheet(
    provider: ThirdPartyProviderConfig,
    canConnect: Boolean,
    fetchState: ThirdPartyFetchUiState,
    onFetchModels: () -> Unit,
    onToggleModel: (modelId: String, enabled: Boolean) -> Unit,
    onSetFilteredEnabled: (enabled: Boolean, query: String) -> Unit,
    onAddManualModel: (modelId: String, supportsImage: Boolean) -> Unit,
    onEditModel: (ThirdPartyModelEntry) -> Unit,
    onTestModel: (modelId: String) -> Unit,
    onRemoveModel: (modelId: String) -> Unit,
    onApplyToRuntime: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val semantic = LocalDshnColors.current
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    var query by remember(provider.id) { mutableStateOf("") }
    var manualDraft by remember(provider.id) { mutableStateOf("") }
    var manualVision by remember(provider.id) { mutableStateOf(false) }

    val enabledCount = provider.enabledModels().size
    val q = query.trim().lowercase()
    val visibleModels = remember(provider.models, q) {
        if (q.isEmpty()) provider.models
        else provider.models.filter { it.id.lowercase().contains(q) || it.name.lowercase().contains(q) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${provider.displayName} · " + tr("模型列表", "Models"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    val sub = buildString {
                        append(tr("已启用 $enabledCount / 共 ${provider.models.size}", "$enabledCount / ${provider.models.size} enabled"))
                        if (provider.lastFetchedAtMs > 0L) {
                            append(" · ")
                            append(timeFmt.format(Date(provider.lastFetchedAtMs)))
                        }
                    }
                    Text(
                        sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    enabled = !fetchState.loading,
                    onClick = onFetchModels,
                    shape = DshnShape.S,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (fetchState.loading) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(tr("拉取中", "Fetching"), style = MaterialTheme.typography.labelMedium)
                    } else {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("拉取列表", "Fetch"), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (!fetchState.error.isNullOrBlank()) {
                InfoBanner(text = fetchState.error, tone = PillTone.ERROR)
            }

            if (provider.models.size > 5) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DshnTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = tr("搜索模型 ID…", "Filter model IDs…"),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { onSetFilteredEnabled(true, query) },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) { Text(tr("全选", "All"), style = MaterialTheme.typography.labelMedium) }
                    TextButton(
                        onClick = { onSetFilteredEnabled(false, query) },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) { Text(tr("清空", "None"), style = MaterialTheme.typography.labelMedium) }
                }
            } else if (provider.models.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { onSetFilteredEnabled(true, "") }) { Text(tr("全选", "All")) }
                    TextButton(onClick = { onSetFilteredEnabled(false, "") }) { Text(tr("清空", "None")) }
                }
            }

            if (visibleModels.isEmpty()) {
                Text(
                    if (provider.models.isEmpty()) {
                        tr("暂未拉取到模型，可点右上角「拉取列表」或在下方手动输入模型 ID。", "No models yet. Tap \"Fetch\" above or add a model ID below.")
                    } else {
                        tr("没有匹配的模型", "No matching models")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(visibleModels, key = { it.id }) { model ->
                        val ctxWin = ModelCapabilityCatalog.effectiveContextWindow(model)
                        val meta = buildList {
                            add("${ctxWin / 1000}K")
                            if (model.supportsTools) add(tr("工具", "Tools"))
                            if (model.supportsImage) add(tr("识图", "Vision"))
                            if (model.supportsReasoning) add(tr("思考", "Reason"))
                        }.joinToString(" · ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DshnShape.S)
                                .clickable { onToggleModel(model.id, !model.enabled) }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = model.enabled,
                                onCheckedChange = { onToggleModel(model.id, it) }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    model.id,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onEditModel(model) },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Tune,
                                    contentDescription = tr("参数设置", "Parameters"),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (canConnect) {
                                IconButton(
                                    onClick = { onTestModel(model.id) },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.PlayArrow,
                                        contentDescription = tr("测试模型", "Test model"),
                                        modifier = Modifier.size(18.dp),
                                        tint = semantic.success
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onRemoveModel(model.id) },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = tr("移除", "Remove"),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            SettingsDivider(indent = 0.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DshnTextField(
                    value = manualDraft,
                    onValueChange = { manualDraft = it },
                    placeholder = tr("手动添加模型 ID（如 gpt-4o）", "Add model ID manually (e.g. gpt-4o)"),
                    monospace = true,
                    modifier = Modifier.weight(1f)
                )
                DshnFilterChip(
                    selected = manualVision,
                    onClick = { manualVision = !manualVision },
                    label = tr("识图", "Vision")
                )
                FilledTonalButton(
                    enabled = manualDraft.isNotBlank(),
                    shape = DshnShape.S,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    onClick = {
                        onAddManualModel(manualDraft.trim(), manualVision)
                        manualDraft = ""
                        manualVision = false
                    }
                ) { Text(tr("添加", "Add")) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (enabledCount > 0 && canConnect && provider.enabled) {
                    TextButton(onClick = {
                        onApplyToRuntime()
                        onDismiss()
                    }) { Text(tr("同步并完成", "Sync & Done")) }
                } else {
                    Button(onClick = onDismiss, shape = DshnShape.S) {
                        Text(tr("完成", "Done"))
                    }
                }
            }
        }
    }
}
