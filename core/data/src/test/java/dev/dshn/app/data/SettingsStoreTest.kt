package dev.dshn.app.data

import dev.dshn.app.security.RootPolicyMode
import dev.dshn.app.security.SecretCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsStoreTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    private val xorCipher = object : SecretCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    @Test
    fun deviceBridgeDefaultsAreAllOff_andApiKeyEncrypts() {
        val filesDir = tmp.newFolder("files")
        val store = SettingsStore(filesDir, xorCipher)
        val defaults = store.current()

        assertFalse(defaults.bridgeEnabled)
        assertFalse(defaults.allowAccessibilityRead)
        assertFalse(defaults.allowAccessibilityControl)
        assertFalse(defaults.allowAdbBridge)
        assertFalse(defaults.allowRootBridge)
        assertEquals(RootPolicyMode.ALLOWLIST_ONLY, defaults.rootPolicyMode)
        assertEquals(30, defaults.rootSessionTtlMinutes)
        assertEquals("deepseek-flash", defaults.selectedModel)
        assertTrue(defaults.requirePerCallConfirmation)
        assertEquals(AppThemeMode.LIGHT, defaults.themeMode)
        assertFalse(store.hasApiKey.value)

        store.setApiKey("sk-test-12345")
        assertTrue(store.hasApiKey.value)
        assertEquals("sk-test-12345", store.getApiKey())
        val encBytes = File(filesDir, "security/secrets.enc").readBytes()
        assertFalse(String(encBytes, Charsets.UTF_8).contains("sk-test-12345"))
        assertEquals("sk-test-12345", File(filesDir, "linux/ubuntu/root/.dsh/api_key").readText())
    }

    @Test
    fun themeModePersistsAcrossStoreReloads() {
        val filesDir = tmp.newFolder("files-theme")
        val store = SettingsStore(filesDir, xorCipher)
        assertEquals(AppThemeMode.LIGHT, store.current().themeMode)

        store.update { it.copy(themeMode = AppThemeMode.DARK) }
        val reloadedDark = SettingsStore(filesDir, xorCipher)
        assertEquals(AppThemeMode.DARK, reloadedDark.current().themeMode)

        reloadedDark.update { it.copy(themeMode = AppThemeMode.SYSTEM) }
        val reloadedSystem = SettingsStore(filesDir, xorCipher)
        assertEquals(AppThemeMode.SYSTEM, reloadedSystem.current().themeMode)
    }

    @Test
    fun setupWizardProgressPersistsAcrossReloads() {
        val filesDir = tmp.newFolder("files-wizard")
        val store = SettingsStore(filesDir, xorCipher)
        assertFalse(store.current().setupWizardStarted)
        assertEquals(0, store.current().setupWizardStep)

        store.update { it.copy(setupWizardStarted = true, setupWizardStep = 3) }
        val reloaded = SettingsStore(filesDir, xorCipher)
        assertTrue(reloaded.current().setupWizardStarted)
        assertEquals(3, reloaded.current().setupWizardStep)
        assertFalse(reloaded.current().onboardingCompleted)
    }

    @Test
    fun setApiKeyFailureDoesNotWritePlaintextContainerCopy() {
        val filesDir = tmp.newFolder("files-fail-cipher")
        val failingCipher = object : SecretCipher {
            override fun encrypt(plaintext: ByteArray): ByteArray = throw IllegalStateException("Keystore invalidated")
            override fun decrypt(ciphertext: ByteArray): ByteArray = throw IllegalStateException("Keystore invalidated")
        }
        val store = SettingsStore(filesDir, failingCipher)
        val res = runCatching { store.setApiKey("sk-secret-value") }
        assertTrue(res.isFailure)
        assertFalse(store.hasApiKey.value)
        assertFalse(File(filesDir, "linux/ubuntu/root/.dsh/api_key").exists())
    }

    @Test
    fun archivedSessionIdsPersistAcrossReloads() {
        val filesDir = tmp.newFolder("files-archive")
        val store = SettingsStore(filesDir, xorCipher)
        assertTrue(store.current().archivedSessionIds.isEmpty())

        store.update { it.copy(archivedSessionIds = setOf("sess-a", "sess-b")) }
        val reloaded = SettingsStore(filesDir, xorCipher)
        assertEquals(setOf("sess-a", "sess-b"), reloaded.current().archivedSessionIds)

        reloaded.update { it.copy(archivedSessionIds = it.archivedSessionIds - "sess-a") }
        val reloaded2 = SettingsStore(filesDir, xorCipher)
        assertEquals(setOf("sess-b"), reloaded2.current().archivedSessionIds)
    }

    @Test
    fun acpApprovalPolicyDefaultsToRememberAndPersists() {
        val filesDir = tmp.newFolder("files-approval")
        val store = SettingsStore(filesDir, xorCipher)
        assertEquals(AcpApprovalPolicy.REMEMBER_IN_SESSION, store.current().acpApprovalPolicy)

        store.update { it.copy(acpApprovalPolicy = AcpApprovalPolicy.AUTO_APPROVE_ALL) }
        val reloadedAuto = SettingsStore(filesDir, xorCipher)
        assertEquals(AcpApprovalPolicy.AUTO_APPROVE_ALL, reloadedAuto.current().acpApprovalPolicy)

        reloadedAuto.update { it.copy(acpApprovalPolicy = AcpApprovalPolicy.ASK_EVERY_TIME) }
        val reloadedAsk = SettingsStore(filesDir, xorCipher)
        assertEquals(AcpApprovalPolicy.ASK_EVERY_TIME, reloadedAsk.current().acpApprovalPolicy)
    }

    @Test
    fun voicePreferencesPersistAcrossReloads() {
        val filesDir = tmp.newFolder("files-voice")
        val store = SettingsStore(filesDir, xorCipher)
        assertEquals("stella", store.current().ttsVoice)
        assertFalse(store.current().autoReadAloud)
        assertEquals(AsrMode.AUTO, store.current().asrMode)

        store.update { it.copy(ttsVoice = "tide", autoReadAloud = true, asrMode = AsrMode.SYSTEM) }
        val reloaded = SettingsStore(filesDir, xorCipher)
        assertEquals("tide", reloaded.current().ttsVoice)
        assertTrue(reloaded.current().autoReadAloud)
        assertEquals(AsrMode.SYSTEM, reloaded.current().asrMode)
    }

    @Test
    fun legacySettingsJsonWithoutVoiceKeysLoadsWithDefaults() {
        val filesDir = tmp.newFolder("files-legacy-voice")
        val securityDir = File(filesDir, "security")
        securityDir.mkdirs()
        // Hand-crafted settings.json from before ttsVoice/autoReadAloud/asrMode existed.
        File(securityDir, "settings.json").writeText(
            """{"permissionMode":"WORKSPACE_WRITE","selectedModel":"deepseek-flash"}"""
        )
        val store = SettingsStore(filesDir, xorCipher)
        assertEquals("stella", store.current().ttsVoice)
        assertFalse(store.current().autoReadAloud)
        assertEquals(AsrMode.AUTO, store.current().asrMode)
    }

    @Test
    fun credentialRevisionIncrementsWhenApiKeyChanges() {
        val filesDir = tmp.newFolder("files-cred-rev")
        val store = SettingsStore(filesDir, xorCipher)
        val r0 = store.credentialRevision.value
        store.setApiKey("sk-first-key")
        val r1 = store.credentialRevision.value
        store.setApiKey("sk-second-key")
        val r2 = store.credentialRevision.value
        assertEquals(true, r1 > r0)
        assertEquals(true, r2 > r1)
    }

    @Test
    fun reduceMotionDefaultsOffPersistsAndLoadsLegacySettingsCleanly() {
        val filesDir = tmp.newFolder("files-reduce-motion")
        val securityDir = File(filesDir, "security").apply { mkdirs() }
        File(securityDir, "settings.json").writeText(
            """{"permissionMode":"WORKSPACE_WRITE","selectedModel":"deepseek-flash"}"""
        )
        val store = SettingsStore(filesDir, xorCipher)
        assertFalse(store.current().reduceMotion)

        store.update { it.copy(reduceMotion = true) }
        val reloaded = SettingsStore(filesDir, xorCipher)
        assertTrue(reloaded.current().reduceMotion)
    }

    @Test
    fun agentProfilesPersistAndSecretsStayEncrypted() {
        val filesDir = tmp.newFolder("files-agents")
        val store = SettingsStore(filesDir, xorCipher)
        assertEquals(AgentProfile.BUILTIN_DSH_ID, store.activeAgentProfile().id)
        assertEquals(listOf(AgentProfile.BUILTIN_DSH), store.allAgentProfiles())

        val codex = AgentProfile(
            id = "agent-codex",
            name = "Codex (ACP)",
            kind = AgentRuntimeKind.CUSTOM_ACP_STDIO,
            command = "/opt/node24/bin/npx",
            args = listOf("-y", "@zed-industries/codex-acp"),
            env = mapOf("LOG_LEVEL" to "info"),
            secretEnvName = "OPENAI_API_KEY"
        )
        store.update {
            it.copy(
                activeAgentProfileId = codex.id,
                customAgentProfiles = listOf(codex)
            )
        }
        store.setAgentSecret(codex.id, "sk-codex-secret-987654")

        val settingsJson = File(filesDir, "security/settings.json").readText(Charsets.UTF_8)
        assertFalse(settingsJson.contains("sk-codex-secret-987654"))
        val encBytes = File(filesDir, "security/agent_secrets.enc").readBytes()
        assertFalse(String(encBytes, Charsets.UTF_8).contains("sk-codex-secret-987654"))

        val reloaded = SettingsStore(filesDir, xorCipher)
        assertEquals(codex, reloaded.activeAgentProfile())
        assertEquals("sk-codex-secret-987654", reloaded.getAgentSecret(codex.id))
        assertTrue(reloaded.agentSecretMasks.value.containsKey(codex.id))

        reloaded.removeAgentSecret(codex.id)
        assertEquals(null, reloaded.getAgentSecret(codex.id))
        assertFalse(reloaded.agentSecretMasks.value.containsKey(codex.id))
    }
}
