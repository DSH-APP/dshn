package dev.dshn.app.bridge

import dev.dshn.app.security.SecretCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

class WirelessAdbClientTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private val passthroughCipher = object : SecretCipher {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(blob: ByteArray): ByteArray = blob
    }

    @Test
    fun selfSignedAdbX509CertificateIsValid() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val pair = kpg.generateKeyPair()
        val cert = WirelessAdbClient.buildSelfSignedX509(pair, "CN=dshn-device-bridge")
        cert.verify(pair.public)
        assertTrue(cert.subjectX500Principal.name.contains("dshn-device-bridge"))
    }

    @Test
    fun adbKeyManagerSuppliesAliasForBothSocketAndSslEngineAndMutualTls13Handshake() {
        val client = WirelessAdbClient(tmpDir.newFolder("sec"), cipher = passthroughCipher)
        val (clientPriv, clientCert) = client.loadOrCreateIdentity()
        val km = client.createAdbKeyManager(clientPriv, clientCert)

        // Regression test for Android ConscryptEngineSocket: Conscrypt calls chooseEngineClientAlias(),
        // NOT chooseClientAlias(), whenever KeyManager extends X509ExtendedKeyManager.
        assertEquals("adb", km.chooseClientAlias(arrayOf("RSA"), null, null))
        assertEquals("adb", km.chooseEngineClientAlias(arrayOf("RSA"), null, null))
        assertNotNull(km.getPrivateKey("adb"))
        assertEquals(1, km.getCertificateChain("adb")?.size)

        // End-to-end mutual TLS 1.3 test against a server requiring a client certificate (like adbd)
        val serverKpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val serverPair = serverKpg.generateKeyPair()
        val serverCert = WirelessAdbClient.buildSelfSignedX509(serverPair, "CN=fake-adbd")
        val serverKm = object : X509ExtendedKeyManager() {
            override fun getClientAliases(k: String?, i: Array<out Principal>?): Array<String>? = null
            override fun chooseClientAlias(k: Array<out String>?, i: Array<out Principal>?, s: Socket?): String? = null
            override fun getServerAliases(k: String?, i: Array<out Principal>?): Array<String> = arrayOf("srv")
            override fun chooseServerAlias(k: String?, i: Array<out Principal>?, s: Socket?): String = "srv"
            override fun chooseEngineServerAlias(k: String?, i: Array<out Principal>?, e: SSLEngine?): String = "srv"
            override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
                if (alias == "srv") arrayOf(serverCert) else null
            override fun getPrivateKey(alias: String?): PrivateKey? =
                if (alias == "srv") serverPair.private else null
        }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val serverCtx = SSLContext.getInstance("TLSv1.3").apply {
            init(arrayOf<KeyManager>(serverKm), arrayOf<TrustManager>(trustAll), null)
        }
        val serverSock = (serverCtx.serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply {
            enabledProtocols = arrayOf("TLSv1.3")
            needClientAuth = true
            soTimeout = 5_000
        }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val serverFuture = pool.submit<X509Certificate> {
                (serverSock.accept() as SSLSocket).use { accepted ->
                    accepted.soTimeout = 5_000
                    accepted.startHandshake()
                    // Exchange 1 byte so TLS 1.3 post-handshake client cert flight is fully processed
                    val b = accepted.inputStream.read()
                    assertEquals(0x42, b)
                    accepted.outputStream.write(0x24)
                    accepted.outputStream.flush()
                    accepted.session.peerCertificates.first() as X509Certificate
                }
            }

            client.openTlsSocket("127.0.0.1", serverSock.localPort, clientPriv, clientCert, 5_000).use { ssl ->
                ssl.outputStream.write(0x42)
                ssl.outputStream.flush()
                assertEquals(0x24, ssl.inputStream.read())
            }

            val receivedCert = serverFuture.get(5, TimeUnit.SECONDS)
            assertArrayEquals(clientCert.encoded, receivedCert.encoded)
        } finally {
            runCatching { serverSock.close() }
            pool.shutdownNow()
        }
    }

    @Test
    fun probeConnectNegotiatesStlsUpgradeAndExecutesShellV2() = runBlocking {
        val client = WirelessAdbClient(tmpDir.newFolder("sec-stls"), cipher = passthroughCipher)
        val (_, expectedClientCert) = client.loadOrCreateIdentity()

        val serverKpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val serverPair = serverKpg.generateKeyPair()
        val serverCert = WirelessAdbClient.buildSelfSignedX509(serverPair, "CN=fake-adbd-stls")
        val serverKm = object : X509ExtendedKeyManager() {
            override fun getClientAliases(k: String?, i: Array<out Principal>?): Array<String>? = null
            override fun chooseClientAlias(k: Array<out String>?, i: Array<out Principal>?, s: Socket?): String? = null
            override fun getServerAliases(k: String?, i: Array<out Principal>?): Array<String> = arrayOf("srv")
            override fun chooseServerAlias(k: String?, i: Array<out Principal>?, s: Socket?): String = "srv"
            override fun chooseEngineServerAlias(k: String?, i: Array<out Principal>?, e: SSLEngine?): String = "srv"
            override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
                if (alias == "srv") arrayOf(serverCert) else null
            override fun getPrivateKey(alias: String?): PrivateKey? =
                if (alias == "srv") serverPair.private else null
        }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val serverCtx = SSLContext.getInstance("TLSv1.3").apply {
            init(arrayOf<KeyManager>(serverKm), arrayOf<TrustManager>(trustAll), null)
        }

        val tcpServer = ServerSocket(0).apply { soTimeout = 5_000 }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val serverFuture = pool.submit<X509Certificate> {
                tcpServer.accept().use { rawSock ->
                    rawSock.soTimeout = 5_000
                    val plainIn = rawSock.inputStream
                    val plainOut = rawSock.outputStream

                    // 1. Client sends plaintext CNXN
                    val cnxn = WirelessAdbClient.readAdbPacket(plainIn)
                    assertEquals(WirelessAdbClient.CMD_CNXN, cnxn.command)

                    // 2. Mock adbd replies STLS (exact Android 11-17 _adb-tls-connect._tcp. behavior)
                    WirelessAdbClient.writeAdbPacket(
                        plainOut,
                        WirelessAdbClient.CMD_STLS,
                        WirelessAdbClient.STLS_VERSION,
                        0,
                        ByteArray(0)
                    )

                    // 3. Client echoes STLS before upgrading the socket in-place to TLS 1.3
                    val clientStls = WirelessAdbClient.readAdbPacket(plainIn)
                    assertEquals(WirelessAdbClient.CMD_STLS, clientStls.command)
                    assertEquals(WirelessAdbClient.STLS_VERSION, clientStls.arg0)

                    // 4. Upgrade accepted TCP socket to mutual TLS 1.3 server
                    val ssl = (serverCtx.socketFactory.createSocket(
                        rawSock,
                        rawSock.inetAddress.hostAddress,
                        rawSock.port,
                        true
                    ) as SSLSocket).apply {
                        useClientMode = false
                        needClientAuth = true
                        enabledProtocols = arrayOf("TLSv1.3")
                        soTimeout = 5_000
                    }
                    ssl.use { tls ->
                        tls.startHandshake()
                        val peerCert = tls.session.peerCertificates.first() as X509Certificate
                        val tlsIn = tls.inputStream
                        val tlsOut = tls.outputStream

                        // 5. After mTLS verifies paired cert, adbd immediately sends encrypted CNXN
                        WirelessAdbClient.writeAdbPacket(
                            tlsOut,
                            WirelessAdbClient.CMD_CNXN,
                            WirelessAdbClient.VERSION,
                            WirelessAdbClient.MAX_PAYLOAD,
                            "device::ro.product.model=V2618A\u0000".toByteArray(Charsets.UTF_8)
                        )

                        // 6. Serve shell,v2 request for `getprop ro.product.model`
                        val openPkt = WirelessAdbClient.readAdbPacket(tlsIn)
                        assertEquals(WirelessAdbClient.CMD_OPEN, openPkt.command)
                        val remoteId = 42
                        val localId = openPkt.arg0
                        WirelessAdbClient.writeAdbPacket(tlsOut, WirelessAdbClient.CMD_OKAY, remoteId, localId, ByteArray(0))

                        val v2Payload = ByteArrayOutputStream().apply {
                            val outBytes = "V2618A\n".toByteArray(Charsets.UTF_8)
                            write(1) // stdout
                            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(outBytes.size).array())
                            write(outBytes)
                            write(3) // exit code
                            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array())
                            write(0)
                        }.toByteArray()
                        WirelessAdbClient.writeAdbPacket(tlsOut, WirelessAdbClient.CMD_WRTE, remoteId, localId, v2Payload)
                        val okay = WirelessAdbClient.readAdbPacket(tlsIn)
                        assertEquals(WirelessAdbClient.CMD_OKAY, okay.command)
                        WirelessAdbClient.writeAdbPacket(tlsOut, WirelessAdbClient.CMD_CLSE, remoteId, localId, ByteArray(0))
                        peerCert
                    }
                }
            }

            val probeResult = client.probeConnect("127.0.0.1", tcpServer.localPort)
            assertTrue("Expected probeConnect success, got $probeResult", probeResult.isSuccess)
            assertEquals("transport=TLS, exit=0, model=V2618A", probeResult.getOrThrow())

            val receivedCert = serverFuture.get(5, TimeUnit.SECONDS)
            assertArrayEquals(expectedClientCert.encoded, receivedCert.encoded)
        } finally {
            runCatching { tcpServer.close() }
            pool.shutdownNow()
        }
    }

    @Test
    fun parseEndpointStringSupportsIpv4AndBracketedIpv6() {
        assertEquals("10.2.17.226" to 45629, WirelessAdbClient.parseEndpointString("10.2.17.226:45629"))
        assertEquals("::1" to 5555, WirelessAdbClient.parseEndpointString("[::1]:5555"))
        assertNull(WirelessAdbClient.parseEndpointString("fe80::1:45629"))
        assertNull(WirelessAdbClient.parseEndpointString("127.0.0.1:0"))
        assertNull(WirelessAdbClient.parseEndpointString("bad"))
    }

    @Test
    fun adbRsaPublicKeyEncodingAndTokenSignatureMatchAospSpec() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val pair = kpg.generateKeyPair()
        val pub = pair.public as RSAPublicKey

        val encoded = WirelessAdbClient.encodeAdbRsaPublicKey(pub)
        assertEquals(524, encoded.size)

        val bb = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, bb.int)
        val n0invUnsigned = bb.int.toLong() and 0xFFFFFFFFL
        val modBytesLe = ByteArray(256).also { bb.get(it) }
        val rrBytesLe = ByteArray(256).also { bb.get(it) }
        assertEquals(pub.publicExponent.toInt(), bb.int)

        val decodedN = BigInteger(1, modBytesLe.reversedArray())
        assertEquals(pub.modulus, decodedN)

        val twoPow32 = BigInteger.ONE.shiftLeft(32)
        val check = BigInteger.valueOf(n0invUnsigned).multiply(pub.modulus).add(BigInteger.ONE).mod(twoPow32)
        assertEquals(BigInteger.ZERO, check)

        val expectedRr = BigInteger.ONE.shiftLeft(2048).pow(2).mod(pub.modulus)
        val decodedRr = BigInteger(1, rrBytesLe.reversedArray())
        assertEquals(expectedRr, decodedRr)

        val msg = "adb-handshake-nonce-check".toByteArray(Charsets.UTF_8)
        val token = MessageDigest.getInstance("SHA-1").digest(msg)
        val sig = WirelessAdbClient.signAdbToken(pair.private, token)
        assertEquals(256, sig.size)

        val verifier = Signature.getInstance("SHA1withRSA").apply {
            initVerify(pub)
            update(msg)
        }
        assertTrue(verifier.verify(sig))
    }

    @Test
    fun hostRootLfNormalizationPreventsStaircaseDrift() {
        val (part1, endedCr1) = HostRootShellSession.normalizeLfToCrLf("line1\nline2\r", prevEndedWithCr = false)
        assertEquals("line1\r\nline2\r", part1)
        assertTrue(endedCr1)

        val (part2, endedCr2) = HostRootShellSession.normalizeLfToCrLf("\nline3\n", prevEndedWithCr = endedCr1)
        assertEquals("\nline3\r\n", part2)
        assertEquals(false, endedCr2)
    }
}
