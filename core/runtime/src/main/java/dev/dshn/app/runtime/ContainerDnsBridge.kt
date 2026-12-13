package dev.dshn.app.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class DnsBridgeRecord(
    val address: String,
    val family: Int
)

data class NetworkDnsSnapshot(
    val systemServers: List<String> = emptyList(),
    val vpnActive: Boolean = false,
    val privateDnsActive: Boolean = false,
    val hasInternet: Boolean = true,
    val transportLabel: String = "unknown"
)

/**
 * Pure DNS configuration helpers for container `/etc/resolv.conf` and `/etc/hosts`.
 * Kept Android-free so every policy decision (VPN leak prevention, glibc MAXNS=3 budget,
 * dual-stack preference, backup public DNS, `/etc/hosts` repair) is covered by JVM unit tests.
 */
object ContainerDnsConfig {

    /**
     * Ordered backup public DNS servers used when Android reports no DNS or when primary DNS
     * fails/times out on non-VPN networks. Covers CN domestic + global anycast resolvers.
     */
    val BACKUP_PUBLIC_DNS: List<String> = listOf(
        "223.5.5.5",
        "119.29.29.29",
        "8.8.8.8",
        "1.1.1.1"
    )

    private const val GLIBC_MAX_NS = 3

    private val IPV4_REGEX = Regex(
        """^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$"""
    )

    /**
     * Normalizes raw DNS IP strings from Android `LinkProperties` or `/etc/resolv.conf`:
     * - Strips leading `/` and whitespace.
     * - Drops link-local IPv6 (`fe80::/10`), zone-scoped addresses (`%...`), unspecified
     *   (`0.0.0.0`, `::`), and loopback stubs (`127.0.0.1`, `127.0.0.53`, `::1`) that cannot be
     *   reached from inside the container.
     * - Deduplicates while preserving order.
     */
    fun sanitizeDnsServers(rawServers: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in rawServers) {
            val cleaned = raw.trim().removePrefix("/")
            if (cleaned.isEmpty()) continue
            if (cleaned.contains('%')) continue // Zone-scoped link-local cannot be dialed directly inside container
            val lower = cleaned.lowercase()
            if (lower == "0.0.0.0" || lower == "::" || lower == "::1" || lower == "127.0.0.1" || lower == "127.0.0.53") {
                continue
            }
            if (lower.startsWith("fe8") || lower.startsWith("fe9") || lower.startsWith("fea") || lower.startsWith("feb")) {
                continue // Link-local IPv6 fe80::/10
            }
            if (isValidIpLiteral(cleaned)) {
                out.add(cleaned)
            }
        }
        return out.toList()
    }

    internal fun isValidIpLiteral(text: String): Boolean {
        if (IPV4_REGEX.matches(text)) return true
        // Basic IPv6 literal validation (must contain ':', hex digits / colons / optional IPv4 tail)
        if (!text.contains(':') || text.length > 45) return false
        if (!text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) return false
        val doubleColonCount = text.split("::").size - 1
        if (doubleColonCount > 1) return false
        return runCatching {
            val parsed = InetAddress.getByName(text)
            parsed is Inet6Address
        }.getOrDefault(false)
    }

    internal fun isIpv4Literal(text: String): Boolean = IPV4_REGEX.matches(text)

    /**
     * Synthesizes container `/etc/resolv.conf` within glibc's `MAXNS = 3` limit:
     * - Always includes `options timeout:2 attempts:2` so unreachable servers never hang 10-27s.
     * - When VPN is active and provides DNS servers, writes ONLY the VPN DNS servers (up to 3)
     *   to prevent DNS leaks or GFW poisoning via public resolvers.
     * - On normal Wi-Fi / Cellular networks, prioritizes up to 2 Android active network DNS
     *   servers (preferring dual-stack 1 IPv4 + 1 IPv6 when available for LAN/ISP speed & NAT64)
     *   and appends 1 backup public DNS as the 3rd slot.
     * - When no active Android DNS is reported, falls back to the first 3 backup public DNS servers.
     */
    fun buildResolvConf(snapshot: NetworkDnsSnapshot): String {
        val system = sanitizeDnsServers(snapshot.systemServers)
        val selected = LinkedHashSet<String>()

        if (snapshot.vpnActive && system.isNotEmpty()) {
            for (s in system) {
                if (selected.size >= GLIBC_MAX_NS) break
                selected.add(s)
            }
        } else if (system.isNotEmpty()) {
            val firstV4 = system.firstOrNull { isIpv4Literal(it) }
            val firstV6 = system.firstOrNull { !isIpv4Literal(it) }
            if (firstV4 != null && firstV6 != null) {
                selected.add(firstV4)
                selected.add(firstV6)
            } else {
                for (s in system) {
                    if (selected.size >= 2) break
                    selected.add(s)
                }
            }
            for (backup in BACKUP_PUBLIC_DNS) {
                if (selected.size >= GLIBC_MAX_NS) break
                selected.add(backup)
            }
        } else {
            for (backup in BACKUP_PUBLIC_DNS) {
                if (selected.size >= GLIBC_MAX_NS) break
                selected.add(backup)
            }
        }

        return buildString {
            append("# Managed by DSHN (transport=").append(snapshot.transportLabel)
            if (snapshot.vpnActive) append(", vpn=true")
            if (snapshot.privateDnsActive) append(", dot=true")
            append(")\n")
            for (ns in selected) {
                append("nameserver ").append(ns).append('\n')
            }
            append("options timeout:2 attempts:2\n")
        }
    }

    /** Standard dual-stack `/etc/hosts` so `localhost` always resolves locally in <1ms even offline. */
    fun buildDefaultHosts(): String = buildString {
        append("127.0.0.1 localhost\n")
        append("::1 localhost ip6-localhost ip6-loopback\n")
        append("ff02::1 ip6-allnodes\n")
        append("ff02::2 ip6-allrouters\n")
    }

    /**
     * Ensures `/etc/hosts` contains both IPv4 (`127.0.0.1`) and IPv6 (`::1`) mappings for `localhost`,
     * preserving any user-defined host entries already present in the file.
     * Returns `true` if the file was created or modified.
     */
    fun ensureHostsFile(hostsFile: File): Boolean {
        val existing = if (hostsFile.isFile) runCatching { hostsFile.readText(Charsets.UTF_8) }.getOrDefault("") else ""
        if (existing.isBlank()) {
            writeAtomic(hostsFile, buildDefaultHosts().toByteArray(Charsets.UTF_8), worldReadable = true)
            return true
        }
        val lines = existing.lines()
        val hasV4Localhost = lines.any { line ->
            val clean = line.substringBefore('#').trim()
            val parts = clean.split(Regex("\\s+"))
            parts.size >= 2 && parts[0] == "127.0.0.1" && parts.drop(1).any { it.equals("localhost", ignoreCase = true) }
        }
        val hasV6Localhost = lines.any { line ->
            val clean = line.substringBefore('#').trim()
            val parts = clean.split(Regex("\\s+"))
            parts.size >= 2 && parts[0] == "::1" && parts.drop(1).any { it.equals("localhost", ignoreCase = true) }
        }
        if (hasV4Localhost && hasV6Localhost) return false

        val merged = buildString {
            if (!hasV4Localhost) append("127.0.0.1 localhost\n")
            if (!hasV6Localhost) append("::1 localhost ip6-localhost ip6-loopback\n")
            append(existing)
            if (!existing.endsWith('\n')) append('\n')
        }
        writeAtomic(hostsFile, merged.toByteArray(Charsets.UTF_8), worldReadable = true)
        return true
    }

    /**
     * Atomically writes `/etc/resolv.conf` only when its content actually differs, avoiding
     * unnecessary mtime churn while ensuring glibc 2.39 and Node preload detect real changes.
     */
    fun writeResolvConfIfChanged(resolvFile: File, content: String): Boolean {
        val current = if (resolvFile.isFile) runCatching { resolvFile.readText(Charsets.UTF_8) }.getOrNull() else null
        if (current == content) return false
        writeAtomic(resolvFile, content.toByteArray(Charsets.UTF_8), worldReadable = true)
        return true
    }

    internal fun writeAtomic(target: File, data: ByteArray, worldReadable: Boolean) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(data)
            out.fd.sync()
        }
        if (worldReadable) {
            tmp.setReadable(true, false)
            tmp.setWritable(true, true)
        } else {
            tmp.setReadable(false, false); tmp.setReadable(true, true)
            tmp.setWritable(false, false); tmp.setWritable(true, true)
        }
        if (!tmp.renameTo(target)) {
            FileOutputStream(target).use { out ->
                out.write(data)
                out.fd.sync()
            }
            runCatching { tmp.delete() }
        }
        if (worldReadable) {
            target.setReadable(true, false)
            target.setWritable(true, true)
        } else {
            target.setReadable(false, false); target.setReadable(true, true)
            target.setWritable(false, false); target.setWritable(true, true)
        }
    }
}

/**
 * Android host-side DNS resolver bridge + live `ConnectivityManager.NetworkCallback` synchronizer.
 *
 * Bridges Android's native `netd` DNS resolution (`InetAddress.getAllByName`) into the bxroot
 * container over a loopback-only authenticated TCP socket (`127.0.0.1:0`), while continuously
 * keeping `/etc/resolv.conf` and `/etc/hosts` synchronized across Wi-Fi/5G/VPN/Private-DNS switches.
 *
 * Benefits:
 * - Node.js inside the container (`dshn-dns-preload.cjs`) queries this bridge first -> inherits
 *   Android VPN Fake-IP (Clash/Mihomo/V2Ray), Private DNS (DoT), Tailscale MagicDNS, LAN router
 *   DNS, mDNS `.local`, and instant OS network switches with ~1ms IPC overhead.
 * - Non-Node tools (`curl`, `git`, `python3`, `apt`, `ssh`, `getent`) get live `/etc/resolv.conf`
 *   updates and dual-stack `/etc/hosts` automatically without restarting long-lived processes.
 */
class ContainerDnsBridge(
    private val role: String,
    private val bridgeDir: File,
    private val rootfs: File,
    private val scope: CoroutineScope,
    private val androidContext: Context? = null,
    private val snapshotProvider: () -> NetworkDnsSnapshot = {
        androidContext?.let { readAndroidNetworkDnsSnapshot(it) } ?: NetworkDnsSnapshot()
    },
    private val hostResolver: suspend (host: String) -> List<DnsBridgeRecord> = { host ->
        resolveViaAndroidNetd(host)
    }
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val secureRandom = SecureRandom()
    private val generation = AtomicLong(1L)
    private val descriptorFile = File(bridgeDir, "dns-bridge-$role.json")

    @Volatile
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    var boundPort: Int = 0
        private set

    @Volatile
    var bearerToken: String = ""
        private set

    @Volatile
    var latestSnapshot: NetworkDnsSnapshot = NetworkDnsSnapshot()
        private set

    fun start() {
        if (acceptJob?.isActive == true && serverSocket?.isClosed == false) {
            syncNetworkConfig(bumpGeneration = false)
            return
        }
        runCatching {
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            val server = ServerSocket(0, 32, loopback)
            val token = generateTokenHex()
            serverSocket = server
            boundPort = server.localPort
            bearerToken = token

            syncNetworkConfig(bumpGeneration = true)
            registerNetworkCallback()

            acceptJob = scope.launch(Dispatchers.IO) {
                try {
                    while (isActive && !server.isClosed) {
                        val client = server.accept()
                        launch(Dispatchers.IO) { handleClient(client, token) }
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { server.close() }
                    if (serverSocket === server) {
                        serverSocket = null
                        boundPort = 0
                    }
                }
            }
            logInfo("DNS bridge[$role] started on 127.0.0.1:${server.localPort}")
        }.onFailure { err ->
            logWarn("DNS bridge[$role] failed to start: ${err.message}")
            syncNetworkConfig(bumpGeneration = false)
        }
    }

    fun stop() {
        unregisterNetworkCallback()
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
        bearerToken = ""
        runCatching { if (descriptorFile.exists()) descriptorFile.delete() }
    }

    /**
     * Re-reads Android's current network DNS state, updates `/etc/resolv.conf` & `/etc/hosts`
     * when rootfs exists, and refreshes the owner-only `dns-bridge-<role>.json` descriptor.
     */
    fun syncNetworkConfig(bumpGeneration: Boolean = true): NetworkDnsSnapshot {
        val snap = runCatching { snapshotProvider() }.getOrElse { NetworkDnsSnapshot() }
        val changed = snap != latestSnapshot
        latestSnapshot = snap
        if (bumpGeneration || changed) {
            generation.incrementAndGet()
        }

        val etcDir = File(rootfs, "etc")
        if (etcDir.isDirectory) {
            runCatching {
                ContainerDnsConfig.ensureHostsFile(File(etcDir, "hosts"))
                ContainerDnsConfig.writeResolvConfIfChanged(
                    File(etcDir, "resolv.conf"),
                    ContainerDnsConfig.buildResolvConf(snap)
                )
            }.onFailure { err ->
                logWarn("Failed syncing container etc/resolv.conf or etc/hosts: ${err.message}")
            }
        }

        if (boundPort > 0 && bearerToken.isNotEmpty()) {
            writeDescriptor(boundPort, bearerToken, snap, generation.get())
        }
        return snap
    }

    private fun registerNetworkCallback() {
        val ctx = androidContext ?: return
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        if (networkCallback != null) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch(Dispatchers.IO) { syncNetworkConfig(bumpGeneration = true) }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                scope.launch(Dispatchers.IO) { syncNetworkConfig(bumpGeneration = true) }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                scope.launch(Dispatchers.IO) { syncNetworkConfig(bumpGeneration = true) }
            }

            override fun onLost(network: Network) {
                scope.launch(Dispatchers.IO) { syncNetworkConfig(bumpGeneration = true) }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }.onFailure { err ->
            logWarn("Failed registering ConnectivityManager callback: ${err.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = androidContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun writeDescriptor(port: Int, token: String, snap: NetworkDnsSnapshot, gen: Long) {
        runCatching {
            if (!bridgeDir.exists()) bridgeDir.mkdirs()
            bridgeDir.setReadable(false, false); bridgeDir.setReadable(true, true)
            bridgeDir.setWritable(false, false); bridgeDir.setWritable(true, true)
            bridgeDir.setExecutable(false, false); bridgeDir.setExecutable(true, true)

            val payload = buildJsonObject {
                put("port", port)
                put("token", token)
                put("generation", gen)
                put("vpnActive", snap.vpnActive)
                put("privateDnsActive", snap.privateDnsActive)
                put("hasInternet", snap.hasInternet)
                put("allowPublicFallback", !snap.vpnActive)
                put("transport", snap.transportLabel)
                put("systemServers", buildJsonArray {
                    ContainerDnsConfig.sanitizeDnsServers(snap.systemServers).forEach {
                        add(kotlinx.serialization.json.JsonPrimitive(it))
                    }
                })
                put("backupServers", buildJsonArray {
                    ContainerDnsConfig.BACKUP_PUBLIC_DNS.forEach {
                        add(kotlinx.serialization.json.JsonPrimitive(it))
                    }
                })
                put("updatedAtMs", System.currentTimeMillis())
            }.toString()

            ContainerDnsConfig.writeAtomic(descriptorFile, payload.toByteArray(Charsets.UTF_8), worldReadable = false)
        }.onFailure { err ->
            logWarn("Failed writing DNS bridge descriptor: ${err.message}")
        }
    }

    private suspend fun handleClient(socket: Socket, expectedToken: String) {
        socket.use { sock ->
            runCatching {
                sock.soTimeout = CLIENT_TIMEOUT_MS
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                val line = reader.readLine() ?: return
                if (line.length > MAX_REQUEST_BYTES) {
                    writeResponse(sock, errorJson("EINVAL", false, "Request too large"))
                    return
                }
                val req = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
                if (req == null) {
                    writeResponse(sock, errorJson("EINVAL", false, "Malformed JSON request"))
                    return
                }
                val token = req["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!constantTimeEquals(token, expectedToken)) {
                    writeResponse(sock, errorJson("EACCES", false, "Invalid bridge token"))
                    return
                }
                val host = req["host"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val family = req["family"]?.jsonPrimitive?.intOrNull ?: 0
                if (host.isEmpty() || host.length > 255 || host.any { it.isWhitespace() || it.code < 0x20 }) {
                    writeResponse(sock, errorJson("EINVAL", false, "Invalid hostname"))
                    return
                }

                val snap = latestSnapshot
                val resolved = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                    runCatching { hostResolver(host) }
                }
                if (resolved == null) {
                    writeResponse(sock, errorJson("ETIMEOUT", true, "Android host DNS resolution timed out"))
                    return
                }
                resolved.fold(
                    onSuccess = { allRecords ->
                        val filtered = when (family) {
                            4 -> allRecords.filter { it.family == 4 }
                            6 -> allRecords.filter { it.family == 6 }
                            else -> allRecords
                        }
                        if (filtered.isEmpty()) {
                            val code = if (allRecords.isEmpty()) "ENOTFOUND" else "ENODATA"
                            writeResponse(sock, errorJson(code, !snap.hasInternet, "No matching DNS records for $host"))
                        } else {
                            val resp = buildJsonObject {
                                put("ok", true)
                                put("generation", generation.get())
                                put("vpnActive", snap.vpnActive)
                                put("records", buildJsonArray {
                                    for (rec in filtered) {
                                        add(buildJsonObject {
                                            put("address", rec.address)
                                            put("family", rec.family)
                                        })
                                    }
                                })
                            }.toString()
                            writeResponse(sock, resp)
                        }
                    },
                    onFailure = { err ->
                        val causeChain = generateSequence(err) { it.cause }.take(8).toList()
                        val combinedMsg = causeChain.mapNotNull { it.message }.joinToString(" | ")
                        val msg = err.message ?: err::class.java.simpleName
                        val isOffline = !snap.hasInternet
                        val isTransient = isOffline ||
                            causeChain.none { it is UnknownHostException } ||
                            combinedMsg.contains("EAI_AGAIN", ignoreCase = true) ||
                            combinedMsg.contains("TRY_AGAIN", ignoreCase = true) ||
                            combinedMsg.contains("EAI_FAIL", ignoreCase = true) ||
                            combinedMsg.contains("try again", ignoreCase = true) ||
                            combinedMsg.contains("timed out", ignoreCase = true)
                        val code = if (isTransient) "EAI_AGAIN" else "ENOTFOUND"
                        writeResponse(sock, errorJson(code, isTransient, msg))
                    }
                )
            }
        }
    }

    private fun errorJson(code: String, transient: Boolean, message: String): String =
        buildJsonObject {
            put("ok", false)
            put("code", code)
            put("transient", transient)
            put("generation", generation.get())
            put("vpnActive", latestSnapshot.vpnActive)
            put("message", message.take(240))
        }.toString()

    private fun writeResponse(sock: Socket, jsonLine: String) {
        val bytes = (jsonLine + "\n").toByteArray(Charsets.UTF_8)
        sock.getOutputStream().apply {
            write(bytes)
            flush()
        }
    }

    private fun generateTokenHex(): String {
        val raw = ByteArray(32)
        secureRandom.nextBytes(raw)
        return raw.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    private fun logInfo(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    private fun logWarn(msg: String) {
        runCatching { Log.w(TAG, msg) }
    }

    companion object {
        private const val TAG = "ContainerDnsBridge"
        private const val CLIENT_TIMEOUT_MS = 4_000
        private const val RESOLVE_TIMEOUT_MS = 3_500L
        private const val MAX_REQUEST_BYTES = 2_048

        fun readAndroidNetworkDnsSnapshot(context: Context): NetworkDnsSnapshot {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return NetworkDnsSnapshot()
            val active = cm.activeNetwork
                ?: return NetworkDnsSnapshot(hasInternet = false, transportLabel = "offline")
            val caps = cm.getNetworkCapabilities(active)
            val lp = cm.getLinkProperties(active)

            val vpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val transport = when {
                vpnActive -> "vpn"
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "cellular"
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "ethernet"
                else -> "other"
            }

            val rawServers = lp?.dnsServers?.mapNotNull { addr ->
                addr.hostAddress?.takeIf { it.isNotBlank() }
            }.orEmpty()
            val privateDns = runCatching { lp?.isPrivateDnsActive == true }.getOrDefault(false)

            return NetworkDnsSnapshot(
                systemServers = ContainerDnsConfig.sanitizeDnsServers(rawServers),
                vpnActive = vpnActive,
                privateDnsActive = privateDns,
                hasInternet = hasInternet,
                transportLabel = transport
            )
        }

        private fun resolveViaAndroidNetd(host: String): List<DnsBridgeRecord> {
            val addrs = InetAddress.getAllByName(host)
            val seen = LinkedHashSet<String>()
            val out = ArrayList<DnsBridgeRecord>(addrs.size)
            for (addr in addrs) {
                val ip = addr.hostAddress?.substringBefore('%')?.trim().orEmpty()
                if (ip.isEmpty() || !seen.add(ip)) continue
                val family = when (addr) {
                    is Inet4Address -> 4
                    is Inet6Address -> 6
                    else -> if (ip.contains(':')) 6 else 4
                }
                out.add(DnsBridgeRecord(address = ip, family = family))
            }
            return out
        }
    }
}
