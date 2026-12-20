package dev.dshn.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentProfileTest {
    @Test
    fun resolvesDefaultBuiltinAndFallsBackWhenMissing() {
        val codex = AgentProfile(
            id = "codex-1",
            name = "Codex",
            kind = AgentRuntimeKind.CUSTOM_ACP_STDIO,
            command = "/opt/node24/bin/npx",
            args = listOf("-y", "@zed-industries/codex-acp"),
            secretEnvName = "OPENAI_API_KEY"
        )
        val all = resolveAllAgentProfiles(listOf(codex))
        assertEquals(2, all.size)
        assertEquals(AgentProfile.BUILTIN_DSH_ID, all.first().id)
        assertTrue(all.first().hasSessionBridge)
        assertFalse(codex.hasSessionBridge)

        assertEquals(codex, resolveActiveAgentProfile("codex-1", listOf(codex)))
        assertEquals(AgentProfile.BUILTIN_DSH, resolveActiveAgentProfile("deleted-id", listOf(codex)))
    }

    @Test
    fun parsesEnvLinesAndValidatesProfiles() {
        val env = parseEnvLines(
            """
            # comment
            LOG_LEVEL=info
            FOO = bar=baz
            1INVALID=bad
            """.trimIndent()
        )
        assertEquals(mapOf("LOG_LEVEL" to "info", "FOO" to " bar=baz"), env)
        assertEquals("LOG_LEVEL=info\nFOO= bar=baz", formatEnvLines(env))

        val valid = AgentProfile(
            id = "custom-1",
            name = "Codex",
            command = "/usr/local/bin/codex-acp",
            secretEnvName = "OPENAI_API_KEY"
        )
        assertNull(validateAgentProfile(valid))
        assertNotNull(validateAgentProfile(valid.copy(command = "")))
        assertNotNull(validateAgentProfile(valid.copy(secretEnvName = "BAD-KEY")))
    }
}
