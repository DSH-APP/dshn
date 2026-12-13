package dev.dshn.core.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guard test enforcing UI standard §3 & §4 across the entire workspace:
 * - No stray `RoundedCornerShape(N.dp)` with N >= 3 outside `DshnTheme.kt` / `DshnTokens.kt`
 *   (1–2 dp bars/dividers are exempt per §4).
 * - No raw `.sp` literals outside `DshnTheme.kt` / `DshnTokens.kt`.
 */
class DesignTokenGuardTest {

    private val strayRadiusRegex = Regex("""RoundedCornerShape\((\d+)\.dp\)""")
    private val rawSpRegex = Regex("""\b\d+(?:\.\d+)?\.sp\b""")
    private val legacyControlRegex = Regex("""(?<![A-Za-z0-9_])(Switch|FilterChip|LinearProgressIndicator)\s*\(""")

    @Test
    fun noStrayCornerRadiiOrRawSpAcrossAppSources() {
        val repoRoot = findRepoRoot() ?: return
        val roots = listOf("core", "feature", "app").map { File(repoRoot, it) }.filter { it.isDirectory }
        val violations = mutableListOf<String>()

        for (base in roots) {
            base.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { !it.path.replace('\\', '/').contains("/src/test/") }
                .filter { it.name != "DshnTheme.kt" && it.name != "DshnTokens.kt" }
                .forEach { file ->
                    val rel = file.relativeTo(repoRoot).path.replace('\\', '/')
                    file.readLines().forEachIndexed { idx, line ->
                        strayRadiusRegex.findAll(line).forEach { m ->
                            val dp = m.groupValues[1].toIntOrNull() ?: 0
                            if (dp >= 3) {
                                violations += "$rel:${idx + 1}: stray corner radius ${m.value} (use DshnShape.*)"
                            }
                        }
                        rawSpRegex.findAll(line).forEach { m ->
                            violations += "$rel:${idx + 1}: raw font size ${m.value} (use MaterialTheme.typography or DshnType.*)"
                        }
                    }
                }
        }

        assertTrue(
            "UI token guard found ${violations.size} violation(s):\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun noLegacyMaterialControlsInFeatureScreens() {
        val repoRoot = findRepoRoot() ?: return
        val roots = listOf("feature", "app").map { File(repoRoot, it) }.filter { it.isDirectory }
        val violations = mutableListOf<String>()

        for (base in roots) {
            base.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter {
                    val norm = it.path.replace('\\', '/')
                    !norm.contains("/src/test/") && !norm.contains("/src/androidTest/")
                }
                .forEach { file ->
                    val rel = file.relativeTo(repoRoot).path.replace('\\', '/')
                    file.readLines().forEachIndexed { idx, line ->
                        val trimmed = line.trim()
                        if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                        legacyControlRegex.findAll(line).forEach { m ->
                            val replacement = when (m.groupValues[1]) {
                                "Switch" -> "DshnSwitch"
                                "FilterChip" -> "DshnFilterChip"
                                else -> "DshnSetupProgress"
                            }
                            violations += "$rel:${idx + 1}: legacy Material3 ${m.groupValues[1]} (use $replacement)"
                        }
                    }
                }
        }

        assertTrue(
            "Legacy Material3 control guard found ${violations.size} violation(s):\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    private fun findRepoRoot(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        repeat(6) {
            val cur = dir ?: return null
            if (File(cur, "settings.gradle.kts").isFile && File(cur, "core/ui").isDirectory) return cur
            dir = cur.parentFile
        }
        return null
    }
}
