package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.CloakChatTurnRequest
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakStreamEvent
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.CloakSignatureException
import com.regentslabs.mobile.core.network.RegentsJson
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.IOException
import java.io.StringReader

class CloakMeshAndCascadeTest {

    @Test
    fun `serializes and deserializes CloakMeshModel with all fields and maps to ModelDescriptor`() {
        val model = CloakMeshModel(
            id = "qwen3-32b-q4_k_m",
            name = "Qwen 3 32B",
            family = "qwen3",
            sizeBytes = 19_800_000_000L,
            loaded = true,
            pinned = true,
            capabilities = listOf("chat", "tools", "vision"),
            quant = "Q4_K_M",
        )
        val encoded = RegentsJson.default.encodeToString(model)
        val decoded = RegentsJson.default.decodeFromString<CloakMeshModel>(encoded)
        assertEquals(model, decoded)
        assertTrue(decoded.redactionViolations().isEmpty())

        val descriptor = decoded.toModelDescriptor()
        assertEquals(InferenceRoute.CLOAK_DESKTOP, descriptor.route)
        assertEquals("qwen3-32b-q4_k_m", descriptor.id)
        assertEquals("Qwen 3 32B", descriptor.displayName)
        assertTrue(descriptor.supportsVision)
        assertEquals(19_800_000_000L, descriptor.sizeBytes)
        assertTrue(descriptor.description.contains("Q4_K_M"))
        assertTrue(descriptor.description.contains("Loaded"))
    }

    @Test
    fun `fetches HMAC-verified remote models from GET v1_models and rejects tampered signatures`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val bearer = "mesh-bearer-secret-token"
            val device = CloakPairedDevice(
                deviceName = "Home GPU Rig",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                platform = "linux",
                pairedAtEpochMs = 1L,
            )
            val bodyJson = """
                {
                  "models": [
                    {
                      "id": "llama-3.3-70b-iq4",
                      "name": "Llama 3.3 70B",
                      "family": "llama3",
                      "sizeBytes": 42000000000,
                      "loaded": false,
                      "pinned": false,
                      "capabilities": ["chat", "tools"],
                      "quant": "IQ4_XS"
                    },
                    {
                      "id": "qwen3-32b-q4",
                      "name": "Qwen 3 32B",
                      "family": "qwen3",
                      "sizeBytes": 19800000000,
                      "loaded": true,
                      "pinned": true,
                      "capabilities": ["chat", "tools", "vision"],
                      "quant": "Q4_K_M"
                    }
                  ]
                }
            """.trimIndent()
            val sig = CloakCompanionClient.computeSignatureHeader(bearer, bodyJson.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", sig)
                    .body(bodyJson)
                    .build()
            )

            val client = CloakCompanionClient()
            val models = client.fetchRemoteModels(device, bearer)
            assertEquals(2, models.size)
            // Pinned + loaded model sorts first
            assertEquals("qwen3-32b-q4", models[0].id)
            assertTrue(models[0].pinned)
            assertTrue(models[0].loaded)
            assertEquals("Q4_K_M", models[0].quant)
            assertEquals("/v1/models", server.takeRequest().target)

            // Tampered HMAC MUST throw CloakSignatureException
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", "hmac-sha256=${"f".repeat(64)}")
                    .body(bodyJson)
                    .build()
            )
            var threwSig = false
            try {
                client.fetchRemoteModels(device, bearer)
            } catch (_: CloakSignatureException) {
                threwSig = true
            }
            assertTrue(threwSig)
        } finally {
            server.close()
        }
    }

    @Test
    fun `parses SSE meta, delta, done, and error events matching exact wire contract`() = runTest {
        val ssePayload = """
            : heartbeat comment

            event: meta
            data: {"route":"local","model":"qwen3-32b-q4","darkbloomYielded":true}

            event: delta
            data: {"text":"Hello "}

            event: delta
            data: {"text":"Cloak Mesh!"}

            event: done
            data: {"reply":"Hello Cloak Mesh!","route":"local","model":"qwen3-32b-q4","usedFolderIDs":["folder-1"],"latencyMs":342,"signature":"hmac-sha256=abc123"}

            event: error
            data: {"message":"Model busy","code":"overloaded"}

        """.trimIndent()

        val events = mutableListOf<CloakStreamEvent>()
        CloakCompanionClient.readSseStream(BufferedReader(StringReader(ssePayload))) { events += it }

        assertEquals(5, events.size)
        val meta = events[0] as CloakStreamEvent.Meta
        assertEquals("local", meta.route)
        assertEquals("qwen3-32b-q4", meta.model)
        assertTrue(meta.darkbloomYielded)

        assertEquals("Hello ", (events[1] as CloakStreamEvent.Delta).text)
        assertEquals("Cloak Mesh!", (events[2] as CloakStreamEvent.Delta).text)

        val done = events[3] as CloakStreamEvent.Done
        assertEquals("Hello Cloak Mesh!", done.reply)
        assertEquals("local", done.route)
        assertEquals("qwen3-32b-q4", done.model)
        assertEquals(listOf("folder-1"), done.usedFolderIDs)
        assertEquals(342L, done.latencyMs)
        assertEquals("hmac-sha256=abc123", done.signature)

        val err = events[4] as CloakStreamEvent.Error
        assertEquals("Model busy", err.message)
        assertEquals("overloaded", err.code)
    }

    @Test
    fun `streamChatTurn consumes live SSE stream and transparently falls back to v1_chat_turn on HTTP 404`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val bearer = "mesh-stream-token"
            val device = CloakPairedDevice(
                deviceName = "Studio Mac",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                platform = "macos",
                pairedAtEpochMs = 1L,
            )
            val client = CloakCompanionClient()

            // 1. Live SSE stream on POST /v1/chat/stream
            val sseBody = buildString {
                appendLine("event: meta")
                appendLine("""data: {"route":"local","model":"qwen3-32b-q4","darkbloomYielded":true}""")
                appendLine()
                appendLine("event: delta")
                appendLine("""data: {"text":"Fast "}""")
                appendLine()
                appendLine("event: delta")
                appendLine("""data: {"text":"streaming"}""")
                appendLine()
                appendLine("event: done")
                appendLine("""data: {"reply":"Fast streaming","route":"local","model":"qwen3-32b-q4","usedFolderIDs":[],"latencyMs":120,"signature":"sig-1"}""")
                appendLine()
            }
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .body(sseBody)
                    .build()
            )

            val streamed = client.streamChatTurn(
                device = device,
                bearerToken = bearer,
                request = CloakChatTurnRequest(prompt = "Hi", model = "qwen3-32b-q4"),
            ).toList()

            assertEquals(4, streamed.size)
            assertTrue((streamed[0] as CloakStreamEvent.Meta).darkbloomYielded)
            assertEquals("Fast streaming", streamed.filterIsInstance<CloakStreamEvent.Delta>().joinToString("") { it.text })
            assertEquals("sig-1", (streamed.last() as CloakStreamEvent.Done).signature)

            val streamReq = server.takeRequest()
            assertEquals("/v1/chat/stream", streamReq.target)
            assertTrue(streamReq.body!!.utf8().contains("\"model\":\"qwen3-32b-q4\""))

            // 2. HTTP 404 on /v1/chat/stream -> transparent fallback to POST /v1/chat/turn
            server.enqueue(MockResponse.Builder().code(404).body("not found").build())
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "turnID": "t-1",
                          "threadID": "th-1",
                          "answer": "Legacy fallback reply",
                          "model": "qwen3-32b-q4",
                          "route": "cloak_mac_local",
                          "groundedFolderNames": ["Docs"],
                          "latencyMs": 280
                        }
                        """.trimIndent()
                    )
                    .build()
            )

            val fallbackEvents = client.streamChatTurn(
                device = device,
                bearerToken = bearer,
                request = CloakChatTurnRequest(prompt = "Fallback test", model = "qwen3-32b-q4"),
            ).toList()

            assertEquals(3, fallbackEvents.size)
            assertEquals("qwen3-32b-q4", (fallbackEvents[0] as CloakStreamEvent.Meta).model)
            assertEquals("Legacy fallback reply", (fallbackEvents[1] as CloakStreamEvent.Delta).text)
            val done = fallbackEvents[2] as CloakStreamEvent.Done
            assertEquals("Legacy fallback reply", done.reply)
            assertEquals(listOf("Docs"), done.usedFolderIDs)
            assertEquals(280L, done.latencyMs)

            assertEquals("/v1/chat/stream", server.takeRequest().target)
            val turnReq = server.takeRequest()
            assertEquals("/v1/chat/turn", turnReq.target)
            assertTrue(turnReq.body!!.utf8().contains("\"model\":\"qwen3-32b-q4\""))

            // 3. LOCAL_ONLY (allowTailscale = false) blocks Tailscale-only paired devices
            val tailscaleOnlyDevice = CloakPairedDevice(
                deviceName = "Remote Rig",
                endpointUrl = "https://rig.tail9a.ts.net",
                tailscaleUrl = "https://rig.tail9a.ts.net",
                pairedAtEpochMs = 1L,
            )
            var blockedTs = false
            try {
                client.streamChatTurn(
                    device = tailscaleOnlyDevice,
                    bearerToken = bearer,
                    request = CloakChatTurnRequest(prompt = "Hi"),
                    allowTailscale = false,
                ).toList()
            } catch (e: IOException) {
                blockedTs = e.message?.contains("LOCAL_ONLY") == true
            }
            assertTrue("Expected LOCAL_ONLY to reject Tailscale-only endpoint", blockedTs)
        } finally {
            server.close()
        }
    }

    @Test
    fun `hybrid inference cascade resolves strictly under LOCAL_ONLY vs CLOUD_ALLOWED`() {
        // 1. LOCAL_ONLY with LAN + Tailscale desktop: LAN desktop -> On-Device LiteRT-LM; zero Tailscale, zero Cloud!
        val localOnlyPlan = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.CLOAK_DESKTOP,
                policy = AllowedConnectionsPolicy.LOCAL_ONLY,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = false,
                onDeviceLoadGateClear = false,
                veniceConfigured = true,
                allowCloudEscalation = true,
            )
        )
        assertEquals(
            listOf(HybridRouteTier.CLOAK_MESH_LAN, HybridRouteTier.ON_DEVICE_LITERT),
            localOnlyPlan.steps,
        )
        assertFalse(localOnlyPlan.allowTailscale)
        assertFalse(localOnlyPlan.allowsCloud)

        // 2. LOCAL_ONLY with Tailscale-only desktop (no LAN): strictly On-Device LiteRT-LM only!
        val localOnlyNoLan = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.CLOAK_DESKTOP,
                policy = AllowedConnectionsPolicy.LOCAL_ONLY,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = false,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = true,
                onDeviceLoadGateClear = true,
                veniceConfigured = true,
            )
        )
        assertEquals(listOf(HybridRouteTier.ON_DEVICE_LITERT), localOnlyNoLan.steps)

        // 3. CLOUD_ALLOWED with paired LAN + Tailscale desktop + ready LiteRT-LM:
        //    prefers Desktop SSE (LAN -> Tailscale), falls back to On-Device LiteRT-LM, NO cloud escalation needed!
        val allConnLocalReady = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.CLOAK_DESKTOP,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = true,
                onDeviceLoadGateClear = true,
                veniceConfigured = true,
                allowCloudEscalation = true,
            )
        )
        assertEquals(
            listOf(
                HybridRouteTier.CLOAK_MESH_LAN,
                HybridRouteTier.CLOAK_MESH_TAILSCALE,
                HybridRouteTier.ON_DEVICE_LITERT,
            ),
            allConnLocalReady.steps,
        )
        assertTrue(allConnLocalReady.allowTailscale)

        // 4. CLOUD_ALLOWED with paired desktop + missing/gated on-device weights + escalation allowed:
        //    prefers Desktop SSE (LAN -> Tailscale) -> Privacy-Shielded Cloud -> On-Device fallback!
        val allConnEscalates = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.CLOAK_DESKTOP,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = false,
                onDeviceLoadGateClear = false,
                veniceConfigured = true,
                allowCloudEscalation = true,
            )
        )
        assertEquals(
            listOf(
                HybridRouteTier.CLOAK_MESH_LAN,
                HybridRouteTier.CLOAK_MESH_TAILSCALE,
                HybridRouteTier.CLOUD_SHIELDED,
                HybridRouteTier.ON_DEVICE_LITERT,
            ),
            allConnEscalates.steps,
        )
        assertEquals(InferenceRoute.VENICE_TEE, allConnEscalates.cloudEscalationRoute)

        // 5. CLOUD_ALLOWED with reviewBeforeCloudSend (allowCloudEscalation = false) never auto-escalates to cloud
        val noAutoCloud = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.CLOAK_DESKTOP,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = false,
                onDeviceWeightsInstalled = false,
                onDeviceLoadGateClear = false,
                veniceConfigured = true,
                allowCloudEscalation = false,
            )
        )
        assertFalse(HybridRouteTier.CLOUD_SHIELDED in noAutoCloud.steps)
    }
}
