package dev.dshn.app.runtime

import dev.dshn.app.data.formatNetworkFailureMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ContainerDnsBridgeTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun sanitizeDnsServersDropsLinkLocalLoopbackAndMalformedEntries() {
        val raw = listOf(
            "/192.168.1.1",
            "fe80::1%wlan0",
            "fe80::abcd",
            "127.0.0.53",
            "127.0.0.1",
            "::1",
            "0.0.0.0",
            "::",
            "240e:14:6000::1",
            "192.168.1.1", // duplicate
            "not-an-ip",
            "223.5.5.5"
        )
        assertEquals(
            listOf("192.168.1.1", "240e:14:6000::1", "223.5.5.5"),
            ContainerDnsConfig.sanitizeDnsServers(raw)
        )
    }

    @Test
    fun buildResolvConfPrioritizesDualStackSystemDnsPlusBackupWithinGlibcLimit() {
        val snap = NetworkDnsSnapshot(
            systemServers = listOf("218.85.152.99", "218.85.157.99", "240e:14:6000::1", "240e:14:e000::1"),
            vpnActive = false,
            privateDnsActive = false,
            transportLabel = "cellular"
        )
        val conf = ContainerDnsConfig.buildResolvConf(snap)
        val nsLines = conf.lines().filter { it.startsWith("nameserver ") }
        assertEquals(
            listOf(
                "nameserver 218.85.152.99",
                "nameserver 240e:14:6000::1",
                "nameserver 223.5.5.5"
            ),
            nsLines
        )
        assertTrue(conf.contains("options timeout:2 attempts:2"))
    }

    @Test
    fun buildResolvConfPreventsPublicDnsLeakWhenVpnActive() {
        val snap = NetworkDnsSnapshot(
            systemServers = listOf("198.18.0.2", "100.100.100.100"),
            vpnActive = true,
            privateDnsActive = false,
            transportLabel = "vpn"
        )
        val conf = ContainerDnsConfig.buildResolvConf(snap)
        val nsLines = conf.lines().filter { it.startsWith("nameserver ") }
        assertEquals(listOf("nameserver 198.18.0.2", "nameserver 100.100.100.100"), nsLines)
        assertFalse("VPN resolv.conf must not leak to 223.5.5.5", conf.contains("223.5.5.5"))
        assertTrue(conf.contains("vpn=true"))
    }

    @Test
    fun buildResolvConfUsesBackupPublicDnsWhenNoSystemServersReported() {
        val conf = ContainerDnsConfig.buildResolvConf(NetworkDnsSnapshot(systemServers = emptyList()))
        val nsLines = conf.lines().filter { it.startsWith("nameserver ") }
        assertEquals(
            listOf("nameserver 223.5.5.5", "nameserver 119.29.29.29", "nameserver 8.8.8.8"),
            nsLines
        )
        assertTrue(conf.contains("options timeout:2 attempts:2"))
    }

    @Test
    fun ensureHostsFilePopulatesEmptyFileAndPreservesCustomMappings() {
        val emptyHosts = File(tmp.newFolder("hosts1"), "hosts").apply { writeText("") }
        assertTrue(ContainerDnsConfig.ensureHostsFile(emptyHosts))
        val text = emptyHosts.readText()
        assertTrue(text.contains("127.0.0.1 localhost"))
        assertTrue(text.contains("::1 localhost"))
        // Idempotent second call
        assertFalse(ContainerDnsConfig.ensureHostsFile(emptyHosts))

        val customHosts = File(tmp.newFolder("hosts2"), "hosts").apply {
            writeText("192.168.1.88 nas.lan\n")
        }
        assertTrue(ContainerDnsConfig.ensureHostsFile(customHosts))
        val merged = customHosts.readText()
        assertTrue(merged.contains("127.0.0.1 localhost"))
        assertTrue(merged.contains("::1 localhost"))
        assertTrue(merged.contains("192.168.1.88 nas.lan"))
    }

    @Test
    fun liveLoopbackDnsBridgeResolvesAuthTokenFamilyFilterAndErrorsAccurately() {
        val bridgeDir = tmp.newFolder("bridge")
        val rootfs = tmp.newFolder("rootfs")
        File(rootfs, "etc").mkdirs()
        var currentSnap = NetworkDnsSnapshot(
            systemServers = listOf("192.168.1.1"),
            vpnActive = false,
            hasInternet = true,
            transportLabel = "wifi"
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val bridge = ContainerDnsBridge(
            role = "test",
            bridgeDir = bridgeDir,
            rootfs = rootfs,
            scope = scope,
            snapshotProvider = { currentSnap },
            hostResolver = { host ->
                when (host) {
                    "nas.lan" -> listOf(
                        DnsBridgeRecord("192.168.1.50", 4),
                        DnsBridgeRecord("fd00::50", 6)
                    )
                    "nx.invalid" -> throw UnknownHostException("Unable to resolve host \"nx.invalid\": No address associated with hostname")
                    "flaky.example" -> throw UnknownHostException("android_getaddrinfo failed: EAI_AGAIN (Try again)")
                    else -> emptyList()
                }
            }
        )
        try {
            bridge.start()
            assertTrue(bridge.boundPort > 0)
            val descFile = File(bridgeDir, "dns-bridge-test.json")
            assertTrue(descFile.isFile)
            val desc = Json.parseToJsonElement(descFile.readText()).jsonObject
            val port = desc["port"]!!.jsonPrimitive.intOrNull!!
            val token = desc["token"]!!.jsonPrimitive.contentOrNull!!
            assertEquals(true, desc["allowPublicFallback"]?.jsonPrimitive?.booleanOrNull)
            assertTrue(File(rootfs, "etc/hosts").readText().contains("127.0.0.1 localhost"))
            assertTrue(File(rootfs, "etc/resolv.conf").readText().contains("nameserver 192.168.1.1"))

            fun query(tok: String, host: String, family: Int = 0) = Socket(InetAddress.getByName("127.0.0.1"), port).use { s ->
                s.soTimeout = 3000
                s.getOutputStream().write("""{"token":"$tok","host":"$host","family":$family}""" .toByteArray() + '\n'.code.toByte())
                s.getOutputStream().flush()
                val line = BufferedReader(InputStreamReader(s.getInputStream())).readLine()
                Json.parseToJsonElement(line).jsonObject
            }

            // Reject invalid token
            val badAuth = query("wrong-token", "nas.lan")
            assertEquals(false, badAuth["ok"]?.jsonPrimitive?.booleanOrNull)
            assertEquals("EACCES", badAuth["code"]?.jsonPrimitive?.contentOrNull)

            // Resolve LAN dual-stack host
            val okAll = query(token, "nas.lan", 0)
            assertEquals(true, okAll["ok"]?.jsonPrimitive?.booleanOrNull)
            assertEquals(2, okAll["records"]?.jsonArray?.size)

            // Filter IPv4 only
            val okV4 = query(token, "nas.lan", 4)
            assertEquals(1, okV4["records"]?.jsonArray?.size)
            assertEquals("192.168.1.50", okV4["records"]!!.jsonArray[0].jsonObject["address"]?.jsonPrimitive?.contentOrNull)

            // Authoritative NXDOMAIN -> ENOTFOUND (transient=false)
            val nx = query(token, "nx.invalid")
            assertEquals(false, nx["ok"]?.jsonPrimitive?.booleanOrNull)
            assertEquals("ENOTFOUND", nx["code"]?.jsonPrimitive?.contentOrNull)
            assertEquals(false, nx["transient"]?.jsonPrimitive?.booleanOrNull)

            // EAI_AGAIN -> transient=true
            val flaky = query(token, "flaky.example")
            assertEquals(false, flaky["ok"]?.jsonPrimitive?.booleanOrNull)
            assertEquals("EAI_AGAIN", flaky["code"]?.jsonPrimitive?.contentOrNull)
            assertEquals(true, flaky["transient"]?.jsonPrimitive?.booleanOrNull)

            // Simulate VPN switch -> resolv.conf updates & allowPublicFallback flips to false
            val genBefore = desc["generation"]!!.jsonPrimitive.intOrNull!!
            currentSnap = NetworkDnsSnapshot(
                systemServers = listOf("198.18.0.2"),
                vpnActive = true,
                hasInternet = true,
                transportLabel = "vpn"
            )
            bridge.syncNetworkConfig(bumpGeneration = true)
            val descAfter = Json.parseToJsonElement(descFile.readText()).jsonObject
            assertTrue(descAfter["generation"]!!.jsonPrimitive.intOrNull!! > genBefore)
            assertEquals(false, descAfter["allowPublicFallback"]?.jsonPrimitive?.booleanOrNull)
            val updatedResolv = File(rootfs, "etc/resolv.conf").readText()
            assertTrue(updatedResolv.contains("nameserver 198.18.0.2"))
            assertFalse(updatedResolv.contains("223.5.5.5"))
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun formatNetworkFailureMessageDistinguishesDnsTimeoutRefusedCleartextAndSsl() {
        val dnsMsg = formatNetworkFailureMessage(UnknownHostException("Unable to resolve host"), "https://ollama.lan/v1")
        assertTrue(dnsMsg.contains("DNS 解析失败"))
        assertTrue(dnsMsg.contains("ollama.lan"))

        val timeoutMsg = formatNetworkFailureMessage(SocketTimeoutException("connect timed out"), "https://api.deepseek.com")
        assertTrue(timeoutMsg.contains("超时"))

        val refusedMsg = formatNetworkFailureMessage(ConnectException("Connection refused"), "http://127.0.0.1:11434")
        assertTrue(refusedMsg.contains("被拒绝"))

        val sslMsg = formatNetworkFailureMessage(SSLHandshakeException("cert mismatch"), "https://api.openai.com")
        assertTrue(sslMsg.contains("TLS/SSL"))

        val clearMsg = formatNetworkFailureMessage(
            java.io.IOException("Cleartext HTTP traffic to ollama.lan not permitted"),
            "http://ollama.lan:11434/v1"
        )
        assertTrue(clearMsg.contains("明文 HTTP"))
    }
}
