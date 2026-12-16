package dev.dshn.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dshn.app.runtime.DeepSeekAccountSignInPhase
import dev.dshn.core.ui.ApiKeyField
import dev.dshn.core.ui.ConfirmDialog
import dev.dshn.core.ui.DEEPSEEK_API_KEYS_URL
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.LocalIsZh
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SettingsRow
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.components.DshnFilterChip
import dev.dshn.core.ui.components.DshnTextField
import dev.dshn.core.ui.openUrl
import dev.dshn.core.ui.tr

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelSettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val isZh = LocalIsZh.current
    val semantic = LocalDshnColors.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hasApiKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val masked by vm.apiKeyMasked.collectAsStateWithLifecycle()
    val accountState by vm.deepSeekAccountState.collectAsStateWithLifecycle()
    val thirdPartyKeyMasks by vm.thirdPartyKeyMasks.collectAsStateWithLifecycle()
    val thirdPartyFetchStates by vm.thirdPartyFetchStates.collectAsStateWithLifecycle()
    val modelTestState by vm.modelTestState.collectAsStateWithLifecycle()

    var draft by rememberSaveable { mutableStateOf("") }
    var savingKey by remember { mutableStateOf(false) }
    var editingOfficialKey by rememberSaveable { mutableStateOf(false) }
    var showAdvancedDialog by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.onModelSettingsEntered(isZh = isZh)
    }

    val showKeyEditor = editingOfficialKey || (!hasApiKey && !accountState.signedIn)

    SecondaryScaffold(
        title = tr("模型与 API Key", "Model & API key"),
        subtitle = tr("对话顶栏点击模型名称可随时切换", "Tap the model pill in chat to switch anytime"),
        onBack = onBack
    ) { inner ->
        SettingsList(inner) {
            // 1. Unified DeepSeek Official Card (Account + Official API Key + Advanced Endpoint Row)
            item {
                val accountTone = when {
                    accountState.signedIn -> PillTone.SUCCESS
                    accountState.signingIn -> PillTone.INFO
                    !accountState.error.isNullOrBlank() -> PillTone.ERROR
                    else -> PillTone.NEUTRAL
                }
                val accountPill = when {
                    accountState.signedIn -> tr("已登录", "Signed in")
                    accountState.phase == DeepSeekAccountSignInPhase.STARTING -> tr("准备中…", "Starting…")
                    accountState.phase == DeepSeekAccountSignInPhase.WAITING_BROWSER -> tr("待授权…", "Waiting…")
                    accountState.phase == DeepSeekAccountSignInPhase.EXCHANGING -> tr("登录中…", "Signing in…")
                    else -> tr("未登录", "Signed out")
                }

                SettingsGroup(
                    tr("DeepSeek 官方", "DeepSeek Official"),
                    footer = tr(
                        "支持开放平台账号免 Key 登录或填写官方 API Key，凭证仅在本机加密保存。",
                        "Sign in with your DeepSeek account or set an official API key; credentials stay encrypted on device."
                    )
                ) {
                    // Row A: Official Account
                    val profileTitle = when {
                        accountState.signedIn -> accountState.profile?.displayName
                            ?: accountState.profile?.contact
                            ?: tr("DeepSeek 开放平台账号", "DeepSeek account")
                        else -> tr("开放平台账号", "DeepSeek account")
                    }
                    val profileSub = when {
                        accountState.signedIn -> {
                            val walletsText = buildList {
                                for (w in accountState.normalWallets) {
                                    add("${tr("余额", "Bal")} ${formatWalletAmount(w.currency, w.balance)}")
                                }
                                for (w in accountState.bonusWallets) {
                                    add("${tr("赠金", "Bonus")} ${formatWalletAmount(w.currency, w.balance)}")
                                }
                            }.joinToString(" · ")
                            walletsText.ifEmpty {
                                accountState.profile?.contact ?: tr("已连接官方模型", "Official models ready")
                            }
                        }
                        accountState.signingIn -> tr("请在浏览器中确认授权", "Approve authorization in your browser")
                        else -> tr("免建 Key，浏览器一键授权", "Sign in via browser without creating a key")
                    }
                    SettingsRow(
                        title = profileTitle,
                        subtitle = profileSub,
                        icon = Icons.Rounded.AccountCircle,
                        iconTint = if (accountState.signedIn) semantic.success else MaterialTheme.colorScheme.primary,
                        showChevron = false,
                        trailing = {
                            when {
                                accountState.signingIn || accountState.loadingDetails -> {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                                accountState.signedIn -> {
                                    StatusPill(accountPill, accountTone, showDot = true)
                                }
                                else -> {
                                    FilledTonalButton(
                                        onClick = {
                                            vm.startDeepSeekAccountSignIn(isZh = isZh) { authUrl ->
                                                openUrl(ctx, authUrl)
                                            }
                                        },
                                        shape = DshnShape.S,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("settings_deepseek_signin_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(tr("登录", "Sign in"), style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    )

                    if (!accountState.error.isNullOrBlank()) {
                        InfoBanner(
                            text = accountState.error.orEmpty(),
                            tone = PillTone.ERROR,
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                        )
                    }

                    if (accountState.signedIn) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 52.dp, end = 10.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                enabled = !accountState.loadingDetails,
                                onClick = { vm.refreshDeepSeekAccountDetails(isZh = isZh) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text(tr("刷新余额", "Refresh"), style = MaterialTheme.typography.labelMedium) }
                            TextButton(
                                onClick = { openUrl(ctx, accountState.usageUrl) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text(tr("用量", "Usage"), style = MaterialTheme.typography.labelMedium) }
                            TextButton(
                                onClick = { openUrl(ctx, accountState.topUpUrl) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text(tr("充值", "Top up"), style = MaterialTheme.typography.labelMedium) }
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = { confirmSignOut = true },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("settings_deepseek_signout_button")
                            ) { Text(tr("退出", "Sign out"), style = MaterialTheme.typography.labelMedium) }
                        }
                    } else if (accountState.signingIn) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 52.dp, end = 14.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            accountState.authorizeUrl?.let { url ->
                                TextButton(onClick = { openUrl(ctx, url) }) {
                                    Text(tr("重新打开授权页", "Open auth page"))
                                }
                            }
                            TextButton(onClick = { vm.cancelDeepSeekAccountSignIn() }) {
                                Text(tr("取消", "Cancel"))
                            }
                        }
                    }

                    SettingsDivider()

                    // Row B: Official API Key (collapsed when already set or signed in; tap to edit)
                    SettingsRow(
                        title = tr("官方 API Key", "Official API key"),
                        subtitle = if (hasApiKey) {
                            masked ?: "sk-••••••••"
                        } else {
                            tr("备用或独立调用官方接口", "Optional fallback or standalone key")
                        },
                        icon = Icons.Rounded.Key,
                        iconTint = if (hasApiKey) semantic.success else MaterialTheme.colorScheme.primary,
                        showChevron = false,
                        onClick = { editingOfficialKey = !showKeyEditor },
                        trailing = {
                            if (hasApiKey && !showKeyEditor) {
                                StatusPill(tr("已设置", "Set"), PillTone.SUCCESS, showDot = true)
                            } else {
                                TextButton(
                                    onClick = { editingOfficialKey = !showKeyEditor },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        if (showKeyEditor) tr("收起", "Hide")
                                        else if (hasApiKey) tr("修改", "Edit")
                                        else tr("填写", "Set"),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    )

                    if (hasApiKey && !showKeyEditor) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 52.dp, end = 10.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { vm.openModelTesterForOfficial() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("settings_test_official_model_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(tr("测试连接", "Test"), style = MaterialTheme.typography.labelMedium)
                            }
                            TextButton(
                                onClick = { editingOfficialKey = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text(tr("更换", "Replace"), style = MaterialTheme.typography.labelMedium) }
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = { confirmClear = true },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("settings_clear_api_key_button")
                            ) { Text(tr("清除", "Clear"), style = MaterialTheme.typography.labelMedium) }
                        }
                    }

                    AnimatedVisibility(
                        visible = showKeyEditor,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ApiKeyField(
                                value = draft,
                                onValueChange = { draft = it },
                                label = null
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    enabled = draft.isNotBlank() && !savingKey,
                                    shape = DshnShape.S,
                                    modifier = Modifier.testTag("settings_save_api_key_button"),
                                    onClick = {
                                        savingKey = true
                                        vm.saveApiKey(draft) { ok ->
                                            savingKey = false
                                            if (ok) {
                                                draft = ""
                                                editingOfficialKey = false
                                            }
                                        }
                                    }
                                ) {
                                    Text(
                                        when {
                                            savingKey -> tr("保存中…", "Saving…")
                                            hasApiKey -> tr("更新 Key", "Update")
                                            else -> tr("保存", "Save")
                                        }
                                    )
                                }
                                if (hasApiKey) {
                                    OutlinedButton(
                                        onClick = { vm.openModelTesterForOfficial() },
                                        shape = DshnShape.S,
                                        modifier = Modifier.testTag("settings_test_official_model_button")
                                    ) { Text(tr("测试", "Test")) }
                                    TextButton(
                                        onClick = { confirmClear = true },
                                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier.testTag("settings_clear_api_key_button")
                                    ) { Text(tr("清除", "Clear")) }
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { openUrl(ctx, DEEPSEEK_API_KEYS_URL) }) {
                                    Text(tr("获取 Key", "Get key"), style = MaterialTheme.typography.labelMedium)
                                    Spacer(Modifier.width(3.dp))
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }

                    SettingsDivider()

                    // Row C: Advanced Endpoint & Web Search (opens clean dialog instead of sprawling inline)
                    val customEndpoint = !settings.deepseekBaseUrl.isNullOrBlank() ||
                        !settings.deepseekSearchBaseUrl.isNullOrBlank() ||
                        settings.webSearchProvider.isNotBlank()
                    SettingsRow(
                        title = tr("接口地址与联网搜索", "Endpoint & web search"),
                        icon = Icons.Rounded.Tune,
                        value = if (customEndpoint) tr("已自定义", "Custom") else tr("默认", "Default"),
                        onClick = { showAdvancedDialog = true }
                    )
                }
            }

            // 2. Third-Party OpenAI-Compatible Providers (Clean flat list + bottom sheets)
            item {
                ThirdPartyProvidersSection(
                    providers = settings.thirdPartyProviders,
                    keyMasks = thirdPartyKeyMasks,
                    fetchStates = thirdPartyFetchStates,
                    onAddProvider = { name, url, key -> vm.addThirdPartyProvider(name, url, key) },
                    onUpdateProvider = { id, name, url, key, enabled ->
                        vm.updateThirdPartyProvider(id, name, url, key, enabled)
                    },
                    onSetProviderEnabled = { id, enabled -> vm.setThirdPartyProviderEnabled(id, enabled) },
                    onSaveApiKey = { id, rawKey -> vm.saveThirdPartyApiKey(id, rawKey) },
                    onDeleteProvider = { id -> vm.deleteThirdPartyProvider(id) },
                    onFetchModelsManually = { id, overrideUrl, overrideKey ->
                        vm.fetchThirdPartyModelsManually(id, overrideUrl, overrideKey)
                    },
                    onToggleModelEnabled = { pid, mid, enabled -> vm.toggleThirdPartyModelEnabled(pid, mid, enabled) },
                    onSetFilteredModelsEnabled = { pid, enabled, query ->
                        vm.setFilteredThirdPartyModelsEnabled(pid, enabled, query)
                    },
                    onAddManualModel = { pid, mid, supportsImg -> vm.addManualThirdPartyModel(pid, mid, supportsImg) },
                    onUpdateModel = { pid, updated -> vm.updateThirdPartyModel(pid, updated) },
                    onTestModel = { pid, mid -> vm.openModelTesterForThirdParty(pid, mid) },
                    onRemoveModel = { pid, mid -> vm.removeThirdPartyModel(pid, mid) },
                    onApplyToRuntime = { vm.applyThirdPartyProvidersToRuntime() }
                )
            }
        }
    }

    if (showAdvancedDialog) {
        OfficialEndpointDialog(
            initialBaseUrl = settings.deepseekBaseUrl.orEmpty(),
            initialSearchUrl = settings.deepseekSearchBaseUrl.orEmpty(),
            initialProvider = settings.webSearchProvider,
            onSave = { base, search, searchProvider ->
                vm.saveEndpointAndSearchConfig(base, search, searchProvider)
                showAdvancedDialog = false
            },
            onDismiss = { showAdvancedDialog = false }
        )
    }

    if (modelTestState.open) {
        ModelConfigTestDialog(
            state = modelTestState,
            onUpdateOptions = { modelId, tools, vision, audio ->
                vm.updateModelTestOptions(modelId, tools, vision, audio)
            },
            onRunTest = { vm.runCurrentModelTest() },
            onApplySuggestedPatch = { vm.applyModelTestSuggestedPatch() },
            onCopyReport = { vm.copyToClipboard("model-test", it) },
            onDismiss = { vm.dismissModelTester() }
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = tr("清除官方 API Key？", "Clear official API key?"),
            text = tr(
                "仅清除 DeepSeek 官方 API Key，不影响官方账号登录或第三方服务商。",
                "Clears only the official DeepSeek API key. Your account login and third-party providers remain untouched."
            ),
            confirmLabel = tr("清除", "Clear"),
            destructive = true,
            onConfirm = { vm.saveApiKey("") },
            onDismiss = { confirmClear = false }
        )
    }

    if (confirmSignOut) {
        ConfirmDialog(
            title = tr("退出 DeepSeek 官方账号？", "Sign out of DeepSeek account?"),
            text = tr(
                "将注销本机保存的开放平台登录凭证，不影响已保存的 API Key。",
                "Signs out and removes the stored DeepSeek account token. Saved API keys are unaffected."
            ),
            confirmLabel = tr("退出登录", "Sign out"),
            destructive = true,
            onConfirm = { vm.signOutDeepSeekAccount(isZh = isZh) },
            onDismiss = { confirmSignOut = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfficialEndpointDialog(
    initialBaseUrl: String,
    initialSearchUrl: String,
    initialProvider: String,
    onSave: (baseUrl: String, searchUrl: String, provider: String) -> Unit,
    onDismiss: () -> Unit
) {
    var baseUrl by remember { mutableStateOf(initialBaseUrl) }
    var searchUrl by remember { mutableStateOf(initialSearchUrl) }
    var provider by remember { mutableStateOf(initialProvider) }

    val searchModes = listOf(
        "" to tr("自动", "Auto"),
        "deepseek-official" to tr("官方消息搜索", "Official messages"),
        "deepseek-search-api" to "Search API"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DshnShape.XL,
        title = { Text(tr("官方接口与联网搜索", "Official endpoint & search")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DshnTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = tr("官方接口地址（选填）", "Official API base URL (optional)"),
                    placeholder = "https://api.deepseek.com",
                    monospace = true
                )
                DshnTextField(
                    value = searchUrl,
                    onValueChange = { searchUrl = it },
                    label = tr("搜索网关地址（选填）", "Search gateway URL (optional)"),
                    placeholder = tr("留空使用默认网关", "Leave empty for default"),
                    monospace = true
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        tr("联网搜索方式", "Web search mode"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for ((value, label) in searchModes) {
                            DshnFilterChip(
                                selected = provider == value,
                                onClick = { provider = value },
                                label = label
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) }
        },
        confirmButton = {
            Button(
                onClick = { onSave(baseUrl, searchUrl, provider) },
                shape = DshnShape.S,
                modifier = Modifier.testTag("settings_save_endpoint_button")
            ) { Text(tr("保存", "Save")) }
        }
    )
}

private fun formatWalletAmount(currency: String, balance: String): String {
    val symbol = when (currency.uppercase()) {
        "CNY", "RMB" -> "¥"
        "USD" -> "$"
        else -> "$currency "
    }
    return "$symbol$balance"
}
