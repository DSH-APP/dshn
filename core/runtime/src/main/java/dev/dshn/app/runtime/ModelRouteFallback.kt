package dev.dshn.app.runtime

import dev.dshn.app.acp.AcpConfigChoice
import dev.dshn.app.acp.AcpConfigOption
import dev.dshn.app.data.DEEPSEEK_ACCOUNT_PROVIDER_ID
import dev.dshn.app.data.DEEPSEEK_OFFICIAL_API_PROVIDER_ID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

private val routeJson = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun parseAcpModelRoute(value: String): Pair<String, String>? {
    val trimmed = value.trim()
    if (trimmed.startsWith("[")) {
        val arr = runCatching { routeJson.parseToJsonElement(trimmed).jsonArray }.getOrNull()
        if (arr != null && arr.size >= 2) {
            val p = arr[0].jsonPrimitive.contentOrNull.orEmpty()
            val m = arr[1].jsonPrimitive.contentOrNull.orEmpty()
            if (p.isNotEmpty() && m.isNotEmpty()) return p to m
        }
    }
    val slash = trimmed.indexOf('/')
    if (slash > 0 && slash < trimmed.lastIndex) {
        return trimmed.substring(0, slash) to trimmed.substring(slash + 1)
    }
    return null
}

/**
 * When a session is still pointing at `deepseek-account` (e.g., resumed after DeepSeek Account
 * sign-out/expiry) and `deepseek-official` (Official API Key) is available in [configOptions],
 * picks the matching official model choice (same model id first, else first official choice).
 */
internal fun findOfficialApiKeyFallbackChoice(
    configOptions: List<AcpConfigOption>
): Pair<String, AcpConfigChoice>? {
    val modelOpt = configOptions.firstOrNull {
        it.category.equals("model", ignoreCase = true) || it.id.equals("model", ignoreCase = true)
    } ?: return null
    val (curProvider, curModel) = parseAcpModelRoute(modelOpt.currentValue) ?: return null
    if (!curProvider.equals(DEEPSEEK_ACCOUNT_PROVIDER_ID, ignoreCase = true)) {
        return null
    }
    val officialChoices = modelOpt.choices.mapNotNull { choice ->
        val route = parseAcpModelRoute(choice.value) ?: return@mapNotNull null
        if (route.first.equals(DEEPSEEK_OFFICIAL_API_PROVIDER_ID, ignoreCase = true)) {
            choice to route.second
        } else {
            null
        }
    }
    if (officialChoices.isEmpty()) return null
    val exact = officialChoices.firstOrNull { (_, m) -> m.equals(curModel, ignoreCase = true) }?.first
    return modelOpt.id to (exact ?: officialChoices.first().first)
}
