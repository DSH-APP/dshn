package dev.dshn.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ArgvLineParserTest {
    @Test
    fun parsesQuotedAndEscapedArgs() {
        assertEquals(
            listOf("sh", "-c", "dumpsys activity | grep Resumed"),
            parseArgvLine("""sh -c "dumpsys activity | grep Resumed"""")
        )
        assertEquals(
            listOf("-y", "@zed-industries/codex-acp", "--flag", "a b"),
            parseArgvLine("-y @zed-industries/codex-acp --flag 'a b'")
        )
        assertEquals(
            listOf("echo", "hello world"),
            parseArgvLine("""echo hello\ world""")
        )
        assertEquals(emptyList<String>(), parseArgvLine("   "))
    }

    @Test
    fun formatArgvLineRoundTripsQuotedArgs() {
        val cases = listOf(
            emptyList(),
            listOf("-y", "@zed-industries/codex-acp"),
            listOf("sh", "-c", "dumpsys activity | grep Resumed"),
            listOf("--msg", """say "hi" \ bye""", ""),
            listOf("--flag", "a'b c")
        )
        for (args in cases) {
            assertEquals(args, parseArgvLine(formatArgvLine(args)))
        }
        assertEquals(
            """sh -c "dumpsys activity | grep Resumed"""",
            formatArgvLine(listOf("sh", "-c", "dumpsys activity | grep Resumed"))
        )
    }
}
