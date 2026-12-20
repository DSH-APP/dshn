package dev.dshn.app.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class AgentRuntimeKind {
    /** Built-in DSH runtime launched with `--profile acp --patch dshn-bridge.patch.yml`. */
    BUILTIN_DSH,

    /** User-configured external ACP-compatible stdio agent (e.g. Codex, Claude Code, Gemini CLI, custom). */
    CUSTOM_ACP_STDIO
}

@Serializable
data class AgentProfile(
    val id: String,
    val name: String,
    val kind: AgentRuntimeKind = AgentRuntimeKind.CUSTOM_ACP_STDIO,
    val command: String = "",
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    /** Optional environment variable name populated from encrypted Keystore storage (never saved in settings.json). */
    val secretEnvName: String = "",
    val defaultCwd: String? = null,
    val description: String = ""
) {
    /** Only the built-in DSH agent injects `dshn-session-bridge.mjs` over `/run/dshn-bridge/session-bridge.sock`. */
    val hasSessionBridge: Boolean
        get() = kind == AgentRuntimeKind.BUILTIN_DSH

    val isBuiltIn: Boolean
        get() = id == BUILTIN_DSH_ID || kind == AgentRuntimeKind.BUILTIN_DSH

    companion object {
        const val BUILTIN_DSH_ID = "builtin-dsh"

        val BUILTIN_DSH = AgentProfile(
            id = BUILTIN_DSH_ID,
            name = "DSH",
            kind = AgentRuntimeKind.BUILTIN_DSH,
            command = "/opt/node24/bin/dsh",
            args = listOf("--profile", "acp", "--patch", "/opt/dshn/dshn-bridge.patch.yml"),
            description = "内置 DeepSeek Harness（支持历史桥接、插件管理、语音与上下文透视）"
        )
    }
}

data class AgentProfileTemplate(
    val id: String,
    val chipLabel: String,
    val name: String,
    val command: String,
    val argsText: String,
    val secretEnvName: String,
    val descriptionZh: String,
    val descriptionEn: String
)

object AgentProfileTemplates {
    val ALL: List<AgentProfileTemplate> = listOf(
        AgentProfileTemplate(
            id = "codex-acp",
            chipLabel = "Codex (ACP)",
            name = "Codex (ACP)",
            command = "/opt/node24/bin/npx",
            argsText = "-y @zed-industries/codex-acp",
            secretEnvName = "OPENAI_API_KEY",
            descriptionZh = "通过标准 ACP stdio 运行 Codex 适配器（需容器联网或预装）",
            descriptionEn = "Runs Codex ACP adapter over stdio (requires network or preinstall in container)"
        ),
        AgentProfileTemplate(
            id = "claude-code-acp",
            chipLabel = "Claude Code",
            name = "Claude Code (ACP)",
            command = "/opt/node24/bin/npx",
            argsText = "-y @zed-industries/claude-code-acp",
            secretEnvName = "ANTHROPIC_API_KEY",
            descriptionZh = "通过标准 ACP stdio 运行 Claude Code 适配器",
            descriptionEn = "Runs Claude Code ACP adapter over stdio"
        ),
        AgentProfileTemplate(
            id = "gemini-cli-acp",
            chipLabel = "Gemini CLI",
            name = "Gemini CLI (ACP)",
            command = "/opt/node24/bin/npx",
            argsText = "-y @google/gemini-cli --experimental-acp",
            secretEnvName = "GEMINI_API_KEY",
            descriptionZh = "通过标准 ACP stdio 运行 Gemini CLI",
            descriptionEn = "Runs Gemini CLI in ACP stdio mode"
        ),
        AgentProfileTemplate(
            id = "custom",
            chipLabel = "Custom",
            name = "",
            command = "",
            argsText = "",
            secretEnvName = "",
            descriptionZh = "任意支持 ACP JSON-RPC stdio 协议的容器内可执行程序",
            descriptionEn = "Any container executable speaking ACP JSON-RPC over stdio"
        )
    )
}

private val ENV_KEY_REGEX = Regex("""^[A-Za-z_][A-Za-z0-9_]*$""")

fun newCustomAgentProfileId(): String = "agent-${UUID.randomUUID().toString().take(8)}"

fun parseEnvLines(raw: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for (line in raw.lineSequence()) {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
        val eq = trimmed.indexOf('=')
        if (eq <= 0) continue
        val key = trimmed.substring(0, eq).trim()
        val value = trimmed.substring(eq + 1)
        if (ENV_KEY_REGEX.matches(key)) {
            out[key] = value
        }
    }
    return out
}

fun formatEnvLines(env: Map<String, String>): String =
    env.entries.joinToString("\n") { (k, v) -> "$k=$v" }

fun validateAgentProfile(profile: AgentProfile): String? {
    if (profile.kind == AgentRuntimeKind.BUILTIN_DSH) return null
    if (profile.name.isBlank()) return "Agent name is required"
    val cmd = profile.command.trim()
    if (cmd.isEmpty()) return "Container executable command is required"
    if (cmd.any { it == '\n' || it == '\r' || it == '\u0000' }) return "Command contains invalid control characters"
    if (profile.args.any { it.contains('\u0000') }) return "Arguments contain NUL characters"
    val secretKey = profile.secretEnvName.trim()
    if (secretKey.isNotEmpty() && !ENV_KEY_REGEX.matches(secretKey)) {
        return "Invalid secret environment variable name: $secretKey"
    }
    if (profile.env.keys.any { !ENV_KEY_REGEX.matches(it) }) {
        return "Environment variable names must match [A-Za-z_][A-Za-z0-9_]*"
    }
    return null
}

fun resolveAllAgentProfiles(customProfiles: List<AgentProfile>): List<AgentProfile> =
    listOf(AgentProfile.BUILTIN_DSH) + customProfiles.filter {
        it.id.isNotBlank() && it.id != AgentProfile.BUILTIN_DSH_ID && it.kind == AgentRuntimeKind.CUSTOM_ACP_STDIO
    }

fun resolveActiveAgentProfile(activeId: String, customProfiles: List<AgentProfile>): AgentProfile =
    resolveAllAgentProfiles(customProfiles).firstOrNull { it.id == activeId } ?: AgentProfile.BUILTIN_DSH
