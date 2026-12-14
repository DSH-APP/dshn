package dev.dshn.app.acp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PipedInputStream
import java.io.PipedOutputStream

class AcpPromptIdleTimeoutTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun activeStreamingPromptExceedingIdleWindowCompletesWithoutTimingOut() = runBlocking {
        val serverToClientOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverToClientOut, 64 * 1024)
        val clientToServerOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientToServerOut, 64 * 1024)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = AcpClient(
            input = clientIn,
            output = clientToServerOut,
            scope = scope,
            onPermissionRequest = { PermissionOutcome(optionId = "allow", cancelled = false) }
        )

        val serverJob = launch(Dispatchers.IO) {
            val reader = BufferedReader(InputStreamReader(serverIn))
            val reqLine = reader.readLine()
            val req = json.parseToJsonElement(reqLine).jsonObject
            val id = req["id"]!!.jsonPrimitive.content.toLong()
            // Total duration ~360ms (> 180ms idleTimeoutMs), but chunks arrive every 60ms.
            repeat(6) { idx ->
                delay(60)
                val update = """{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"s1","update":{"sessionUpdate":"agent_thought_chunk","content":{"type":"text","text":"step $idx "}}}}"""
                serverToClientOut.write("$update\n".toByteArray())
                serverToClientOut.flush()
            }
            val resp = """{"jsonrpc":"2.0","id":$id,"result":{"stopReason":"end_turn"}}"""
            serverToClientOut.write("$resp\n".toByteArray())
            serverToClientOut.flush()
        }

        try {
            val result = client.prompt(
                sessionId = "s1",
                text = "long task",
                idleTimeoutMs = 180L,
                pollIntervalMs = 30L
            )
            assertEquals("end_turn", result.stopReason)
        } finally {
            serverJob.cancel()
            client.close()
            scope.cancel()
        }
    }

    @Test
    fun silentHungPromptThrowsIdleTimeoutException() = runBlocking {
        val serverToClientOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverToClientOut, 64 * 1024)
        val clientToServerOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientToServerOut, 64 * 1024)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = AcpClient(
            input = clientIn,
            output = clientToServerOut,
            scope = scope,
            onPermissionRequest = { PermissionOutcome(optionId = "allow", cancelled = false) }
        )

        val serverJob = launch(Dispatchers.IO) {
            val reader = BufferedReader(InputStreamReader(serverIn))
            reader.readLine() // consume request, never reply or emit updates
            delay(5_000)
        }

        try {
            client.prompt(
                sessionId = "s-hung",
                text = "hang forever",
                idleTimeoutMs = 140L,
                pollIntervalMs = 25L
            )
            fail("Expected AcpPromptTimeoutException")
        } catch (ex: AcpPromptTimeoutException) {
            assertEquals("s-hung", ex.sessionId)
            assertEquals(140L, ex.idleTimeoutMs)
            assertTrue(ex.message.orEmpty().contains("timeout", ignoreCase = true))
        } finally {
            serverJob.cancel()
            client.close()
            scope.cancel()
        }
    }

    @Test
    fun permissionWaitPausesIdleTimeoutUntilUserResponds() = runBlocking {
        val serverToClientOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverToClientOut, 64 * 1024)
        val clientToServerOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientToServerOut, 64 * 1024)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = AcpClient(
            input = clientIn,
            output = clientToServerOut,
            scope = scope,
            onPermissionRequest = {
                // Simulate user taking 320ms (> 150ms idleTimeoutMs) to tap Allow.
                delay(320)
                PermissionOutcome(optionId = "allow_once", cancelled = false)
            }
        )

        val serverJob = launch(Dispatchers.IO) {
            val reader = BufferedReader(InputStreamReader(serverIn))
            val req = json.parseToJsonElement(reader.readLine()).jsonObject
            val id = req["id"]!!.jsonPrimitive.content.toLong()
            delay(30)
            val perm = """{"jsonrpc":"2.0","id":99,"method":"session/request_permission","params":{"sessionId":"s-perm","toolCall":{"toolCallId":"t1","title":"bash"},"options":[{"optionId":"allow_once","name":"Allow","kind":"allow_once"}]}}"""
            serverToClientOut.write("$perm\n".toByteArray())
            serverToClientOut.flush()
            // Wait for permission reply from client
            val permReply = reader.readLine()
            assertTrue(permReply.contains("allow_once"))
            val resp = """{"jsonrpc":"2.0","id":$id,"result":{"stopReason":"end_turn"}}"""
            serverToClientOut.write("$resp\n".toByteArray())
            serverToClientOut.flush()
        }

        try {
            val result = client.prompt(
                sessionId = "s-perm",
                text = "need permission",
                idleTimeoutMs = 150L,
                pollIntervalMs = 25L
            )
            assertEquals("end_turn", result.stopReason)
        } finally {
            serverJob.cancel()
            client.close()
            scope.cancel()
        }
    }
}
