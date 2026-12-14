package dev.dshn.app.runtime

import dev.dshn.app.acp.AcpConfigChoice
import dev.dshn.app.acp.AcpConfigOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelRouteFallbackTest {

    @Test
    fun switchesExpiredAccountRouteToMatchingOfficialModel() {
        val opts = listOf(
            AcpConfigOption(
                id = "model",
                name = "Model",
                category = "model",
                currentValue = """["deepseek-account","deepseek-v4-pro"]""",
                choices = listOf(
                    AcpConfigChoice("""["deepseek-account","deepseek-flash"]""", "DeepSeek-V4.1-Flash", group = "DeepSeek Account"),
                    AcpConfigChoice("""["deepseek-account","deepseek-v4-pro"]""", "DeepSeek-V4-Pro", group = "DeepSeek Account"),
                    AcpConfigChoice("""["deepseek-official","deepseek-flash"]""", "DeepSeek-V4.1-Flash", group = "DeepSeek API"),
                    AcpConfigChoice("""["deepseek-official","deepseek-v4-pro"]""", "DeepSeek-V4-Pro", group = "DeepSeek API")
                )
            )
        )
        val picked = findOfficialApiKeyFallbackChoice(opts)
        assertEquals("model", picked?.first)
        assertEquals("""["deepseek-official","deepseek-v4-pro"]""", picked?.second?.value)
    }

    @Test
    fun fallsBackToFirstOfficialModelWhenExactModelAbsent() {
        val opts = listOf(
            AcpConfigOption(
                id = "model",
                name = "Model",
                category = "model",
                currentValue = """["deepseek-account","deepseek-v4-pro"]""",
                choices = listOf(
                    AcpConfigChoice("""["deepseek-official","deepseek-flash"]""", "DeepSeek-V4.1-Flash", group = "DeepSeek API")
                )
            )
        )
        val picked = findOfficialApiKeyFallbackChoice(opts)
        assertEquals("""["deepseek-official","deepseek-flash"]""", picked?.second?.value)
    }

    @Test
    fun doesNothingWhenAlreadyOnOfficialOrThirdPartyRoute() {
        val opts = listOf(
            AcpConfigOption(
                id = "model",
                name = "Model",
                category = "model",
                currentValue = """["deepseek-official","deepseek-flash"]""",
                choices = listOf(
                    AcpConfigChoice("""["deepseek-official","deepseek-flash"]""", "DeepSeek-V4.1-Flash", group = "DeepSeek API")
                )
            )
        )
        assertNull(findOfficialApiKeyFallbackChoice(opts))
    }
}
