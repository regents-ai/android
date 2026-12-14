package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.CloakChatTurnRequest
import com.regentslabs.mobile.core.model.CloakDesktopHardwareFit
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakOpenFaceProvenance
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakStreamEvent
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.OpenFaceDiscoverModel
import com.regentslabs.mobile.core.model.OpenFaceDiscoverQuantOption
import com.regentslabs.mobile.core.model.OpenFaceDiscoverResponse
import com.regentslabs.mobile.core.model.OpenFaceStageRequest
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.CloakSignatureException
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.network.RegentsJson
import org.junit.Assert.assertNull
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

    @Test
    fun `decodes additive OpenFace v0_3_7 provenance and hardwareFit while preserving legacy 8-field compat`() {
        val validRevision = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2"
        val validInfohash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val validArtifactId = "sha256:$validInfohash"
        val goldenJson = """
            {
              "id": "openface:Cactus-Compute/mirage@$validRevision",
              "name": "Mirage 8B",
              "family": "llama3",
              "sizeBytes": 4920000000,
              "loaded": false,
              "pinned": true,
              "capabilities": ["chat", "tools", "thinking"],
              "quant": "Q4_K_M",
              "contextWindow": 32768,
              "commitSha": "$validRevision",
              "verifiedChecks": ["sha256", "ed25519_v2"],
              "measuredTokPerSec": 75.8,
              "sourceKind": "openface",
              "openface": {
                "mirrorHost": "openface.co",
                "repoId": "Cactus-Compute/mirage",
                "revision": "$validRevision",
                "trustState": "verified_witness",
                "verifiedWitnessCount": 2,
                "validSignatureCount": 2,
                "signatureVersion": "v2",
                "transport": "p2p_hybrid",
                "swarmHealth": "endangered",
                "seedCount": null,
                "securityAuditStatus": "caution_pickle",
                "licenseSpdx": "Apache-2.0",
                "sharingState": "active",
                "artifactId": "$validArtifactId",
                "infohashV2": "$validInfohash"
              },
              "hardwareFit": {
                "status": "optimal",
                "recommendedQuant": "Q4_K_M",
                "estimatedMemoryBytes": 6100000000,
                "desktopHardwareLabel": "Apple Silicon · 48 GB",
                "selectiveQuantInclude": "*Q4_K_M*.gguf"
              }
            }
        """.trimIndent()

        val decoded = RegentsJson.default.decodeFromString<CloakMeshModel>(goldenJson)
        assertTrue("Expected valid OpenFace digests to pass redaction guard: ${decoded.redactionViolations()}", decoded.redactionViolations().isEmpty())
        assertEquals(32768, decoded.sanitizedContextWindow)
        assertEquals(75.8, decoded.sanitizedTokPerSec!!, 0.001)
        assertEquals("openface", decoded.sourceKind)
        val prov = decoded.openface!!
        assertEquals("verified_witness", prov.normalizedTrustState)
        assertEquals(2, prov.sanitizedVerifiedWitnessCount)
        assertTrue(prov.isEndangeredSwarm)
        assertNull(prov.sanitizedSeedCount)
        assertTrue(prov.hasSecurityCaution)
        assertEquals("Caution: Pickle", prov.securityCautionLabel)
        assertTrue(prov.isActivelySeeding)
        assertEquals("Optimal on Apple Silicon · 48 GB", decoded.hardwareFit!!.compactFitLabel())
        val desc = decoded.toModelDescriptor()
        assertEquals(32768, desc.contextWindow)
        assertTrue(desc.supportsThinking)

        // Legacy 8-field payload (Cloak 0.10.x / 0.11.0) still decodes with safe null defaults
        val legacyJson = """{"id":"legacy-1","name":"Legacy 7B","quant":"Q4_K_M"}"""
        val legacy = RegentsJson.default.decodeFromString<CloakMeshModel>(legacyJson)
        assertNull(legacy.openface)
        assertNull(legacy.hardwareFit)
        assertNull(legacy.sourceKind)
        assertEquals(65_536, legacy.toModelDescriptor().contextWindow)
        assertTrue(legacy.redactionViolations().isEmpty())

        // Unknown enums & invalid numeric values degrade safely without crashing
        val malformedNums = CloakMeshModel(
            id = "m-weird",
            name = "Weird",
            contextWindow = -10,
            measuredTokPerSec = Double.NaN,
            openface = CloakOpenFaceProvenance(
                trustState = "future_trust_v9",
                verifiedWitnessCount = -3,
                seedCount = -1,
            ),
            hardwareFit = CloakDesktopHardwareFit(
                status = "future_fit",
                estimatedMemoryBytes = -50L,
            ),
        )
        assertNull(malformedNums.sanitizedContextWindow)
        assertNull(malformedNums.sanitizedTokPerSec)
        val malformedOpenFace = malformedNums.openface!!
        val malformedFit = malformedNums.hardwareFit!!
        assertEquals("unknown", malformedOpenFace.normalizedTrustState)
        assertEquals(0, malformedOpenFace.sanitizedVerifiedWitnessCount)
        assertNull(malformedOpenFace.sanitizedSeedCount)
        assertEquals("unknown", malformedFit.normalizedStatus)
        assertNull(malformedFit.sanitizedEstimatedMemoryBytes)
    }

    @Test
    fun `OpenFace redaction guard fails closed on host paths, private keys, bad mirrorHost, and traversal globs`() {
        val leakedPath = CloakMeshModel(
            id = "m1",
            name = "Model",
            hardwareFit = CloakDesktopHardwareFit(desktopHardwareLabel = "/Users/alice/models"),
        )
        assertTrue(leakedPath.redactionViolations().isNotEmpty())

        val leakedKeyInInfohash = CloakMeshModel(
            id = "m2",
            name = "Model",
            openface = CloakOpenFaceProvenance(
                infohashV2 = "0x0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            ),
        )
        assertTrue(leakedKeyInInfohash.redactionViolations().isNotEmpty())

        val badMirrorHost = CloakMeshModel(
            id = "m3",
            name = "Model",
            openface = CloakOpenFaceProvenance(mirrorHost = "https://user:pass@openface.co/path"),
        )
        assertTrue(badMirrorHost.redactionViolations().isNotEmpty())

        val badGlob = CloakMeshModel(
            id = "m4",
            name = "Model",
            hardwareFit = CloakDesktopHardwareFit(selectiveQuantInclude = "../secret/*.gguf"),
        )
        assertTrue(badGlob.redactionViolations().isNotEmpty())

        val apiKeyInChecks = CloakMeshModel(
            id = "m5",
            name = "Model",
            verifiedChecks = listOf("sk-ant-1234567890abcdef1234567890"),
        )
        assertTrue(apiKeyInChecks.redactionViolations().isNotEmpty())

        val windowsDriveGlob = CloakMeshModel(
            id = "m6",
            name = "Model",
            hardwareFit = CloakDesktopHardwareFit(selectiveQuantInclude = "D:\\secret\\*.gguf"),
        )
        assertTrue(windowsDriveGlob.redactionViolations().isNotEmpty())

        val backslashHost = CloakMeshModel(
            id = "m7",
            name = "Model",
            openface = CloakOpenFaceProvenance(mirrorHost = "openface.co\\evil"),
        )
        assertTrue(backslashHost.redactionViolations().isNotEmpty())
    }

    @Test
    fun `fetchRemoteModels preserves deterministic 403_404_409 over unreachable Tailscale and enforces fingerprint pin`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val bearer = "mesh-bearer-secret"
            val device = CloakPairedDevice(
                deviceName = "Studio Mac",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                tailscaleUrl = "https://unreachable-host-for-unit-test.tail9a.ts.net",
                fingerprint = "0123456789abcdef",
                platform = "macos",
                pairedAtEpochMs = 1L,
            )
            val client = CloakCompanionClient()

            for (code in listOf(403, 404, 409)) {
                server.enqueue(
                    MockResponse.Builder()
                        .code(code)
                        .body("""{"error":"status_$code"}""")
                        .build()
                )
                var caught: RegentsApiException? = null
                try {
                    client.fetchRemoteModels(device, bearer, allowTailscale = true)
                } catch (api: RegentsApiException) {
                    caught = api
                }
                assertEquals("Expected deterministic HTTP $code not overwritten by Tailscale IOException", code, caught?.statusCode)
            }

            // Fingerprint mismatch on /v1/models must fail closed with CloakSignatureException
            val bodyJson = """{"models":[]}"""
            val sig = CloakCompanionClient.computeSignatureHeader(bearer, bodyJson.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", sig)
                    .addHeader("X-Cloak-Device-Fingerprint", "fedcba9876543210")
                    .body(bodyJson)
                    .build()
            )
            var threwMismatch = false
            try {
                client.fetchRemoteModels(device, bearer, allowTailscale = false)
            } catch (_: CloakSignatureException) {
                threwMismatch = true
            }
            assertTrue("Expected X-Cloak-Device-Fingerprint mismatch to throw CloakSignatureException", threwMismatch)
        } finally {
            server.close()
        }
    }

    @Test
    fun `streamChatTurn preserves deterministic 403_409 over unreachable Tailscale and enforces fingerprint pin`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val bearer = "mesh-stream-secret"
            val device = CloakPairedDevice(
                deviceName = "Studio Mac",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                tailscaleUrl = "https://unreachable-host-for-unit-test.tail9a.ts.net",
                fingerprint = "0123456789abcdef",
                platform = "macos",
                pairedAtEpochMs = 1L,
            )
            val req = CloakChatTurnRequest(prompt = "Hello", model = "openface:test")
            val client = CloakCompanionClient()

            for (code in listOf(403, 409)) {
                server.enqueue(
                    MockResponse.Builder()
                        .code(code)
                        .body("""{"error":"status_$code"}""")
                        .build()
                )
                var caught: RegentsApiException? = null
                try {
                    client.streamChatTurn(device, bearer, req, allowTailscale = true).toList()
                } catch (api: RegentsApiException) {
                    caught = api
                }
                assertEquals("Expected deterministic HTTP $code on /v1/chat/stream", code, caught?.statusCode)
            }

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .addHeader("X-Cloak-Device-Fingerprint", "fedcba9876543210")
                    .body("event: done\ndata: {\"reply\":\"hi\"}\n\n")
                    .build()
            )
            var threwMismatch = false
            try {
                client.streamChatTurn(device, bearer, req, allowTailscale = false).toList()
            } catch (_: CloakSignatureException) {
                threwMismatch = true
            }
            assertTrue("Expected /v1/chat/stream fingerprint mismatch to throw CloakSignatureException", threwMismatch)
        } finally {
            server.close()
        }
    }

    @Test
    fun `OpenFaceDiscoverResponse validates provenance, manifestDigest, and rejects traversal or invalid hosts`() {
        val validDigest = "0123456789abcdef".repeat(4)
        val validRev = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
        val valid = OpenFaceDiscoverResponse(
            mirrorHost = "openface.co",
            verifiedOnly = true,
            desktopHardwareLabel = "Mac Studio · 64 GB",
            desktopTorActive = true,
            models = listOf(
                OpenFaceDiscoverModel(
                    id = "openface:qwen/qwen3-32b",
                    name = "Qwen 3 32B",
                    repoId = "qwen/qwen3-32b-gguf",
                    revision = validRev,
                    manifestDigest = validDigest,
                    installedOnDesktop = false,
                    recommendedQuant = "Q4_K_M",
                    availableQuants = listOf(
                        OpenFaceDiscoverQuantOption(
                            quant = "Q4_K_M",
                            includePattern = "*Q4_K_M*.gguf",
                            sizeBytes = 19_800_000_000L,
                            hardwareFit = CloakDesktopHardwareFit(
                                status = "optimal",
                                recommendedQuant = "Q4_K_M",
                                estimatedMemoryBytes = 22_000_000_000L,
                                desktopHardwareLabel = "64 GB Mac",
                            ),
                        )
                    ),
                    openface = CloakOpenFaceProvenance(
                        mirrorHost = "openface.co",
                        revision = validRev,
                        trustState = "verified_witness",
                        verifiedWitnessCount = 3,
                    ),
                )
            ),
        )
        assertTrue("Expected valid OpenFace response to pass redaction: ${valid.redactionViolations()}", valid.redactionViolations().isEmpty())

        val badMirror = valid.copy(mirrorHost = "https://openface.co/evil")
        assertTrue(badMirror.redactionViolations().isNotEmpty())

        val badRepo = valid.copy(models = listOf(valid.models[0].copy(repoId = "../../etc/passwd")))
        assertTrue(badRepo.redactionViolations().isNotEmpty())

        val badRev = valid.copy(models = listOf(valid.models[0].copy(revision = "not-a-sha")))
        assertTrue(badRev.redactionViolations().isNotEmpty())

        val badDigest = valid.copy(models = listOf(valid.models[0].copy(manifestDigest = "0x$validDigest")))
        assertTrue(badDigest.redactionViolations().isNotEmpty())

        val badInclude = valid.copy(
            models = listOf(
                valid.models[0].copy(
                    availableQuants = listOf(
                        OpenFaceDiscoverQuantOption(quant = "Q4", includePattern = "/etc/passwd")
                    )
                )
            )
        )
        assertTrue(badInclude.redactionViolations().isNotEmpty())
    }

    @Test
    fun `discoverOpenFaceModels and stageOpenFaceModel enforce LOCAL_ONLY, HMAC, and deterministic 403_404_409`() = runTest {
        val server = MockWebServer()
        server.start()
        val previousPolicy = RegentsHttpFactory.getGlobalConnectionsPolicy()
        try {
            val bearer = "openface-bearer-secret"
            val device = CloakPairedDevice(
                deviceName = "Mac Studio",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                fingerprint = "0123456789abcdef",
                platform = "macos",
                pairedAtEpochMs = 1L,
            )
            val client = CloakCompanionClient()
            val validRev = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
            val validDigest = "0123456789abcdef".repeat(4)
            val stageReq = OpenFaceStageRequest(
                sourceHost = "openface.co",
                repoId = "qwen/qwen3-32b-gguf",
                revision = validRev,
                manifestDigest = validDigest,
                quant = "Q4_K_M",
                includePattern = "*Q4_K_M*.gguf",
            )

            // 1. LOCAL_ONLY must fail closed WITHOUT sending any request to server
            RegentsHttpFactory.setGlobalConnectionsPolicy(AllowedConnectionsPolicy.LOCAL_ONLY)
            var discoverBlocked = false
            try {
                client.discoverOpenFaceModels(device, bearer, query = "qwen")
            } catch (api: RegentsApiException) {
                discoverBlocked = api.statusCode == 403 && api.errorCode == "local_only_blocked"
            }
            assertTrue("Expected discoverOpenFaceModels to block in LOCAL_ONLY mode", discoverBlocked)

            var stageBlocked = false
            try {
                client.stageOpenFaceModel(device, bearer, stageReq)
            } catch (api: RegentsApiException) {
                stageBlocked = api.statusCode == 403 && api.errorCode == "local_only_blocked"
            }
            assertTrue("Expected stageOpenFaceModel to block in LOCAL_ONLY mode", stageBlocked)
            assertEquals("No HTTP request may leave in LOCAL_ONLY mode", 0, server.requestCount)

            // 2. CLOUD_ALLOWED: HMAC-verified discover 200 OK
            RegentsHttpFactory.setGlobalConnectionsPolicy(AllowedConnectionsPolicy.CLOUD_ALLOWED)
            val discoverBody = """
                {
                  "mirrorHost": "openface.co",
                  "verifiedOnly": true,
                  "desktopHardwareLabel": "Mac Studio · 64 GB",
                  "desktopTorActive": true,
                  "models": [
                    {
                      "id": "openface:qwen/qwen3-32b",
                      "name": "Qwen 3 32B",
                      "repoId": "qwen/qwen3-32b-gguf",
                      "revision": "$validRev",
                      "manifestDigest": "$validDigest",
                      "installedOnDesktop": false,
                      "recommendedQuant": "Q4_K_M",
                      "availableQuants": [
                        {"quant": "Q4_K_M", "includePattern": "*Q4_K_M*.gguf", "sizeBytes": 19800000000}
                      ],
                      "openface": {
                        "mirrorHost": "openface.co",
                        "revision": "$validRev",
                        "trustState": "verified_witness",
                        "verifiedWitnessCount": 3
                      }
                    }
                  ]
                }
            """.trimIndent()
            val discoverSig = CloakCompanionClient.computeSignatureHeader(bearer, discoverBody.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", discoverSig)
                    .addHeader("X-Cloak-Device-Fingerprint", "0123456789abcdef")
                    .body(discoverBody)
                    .build()
            )
            val discovered = client.discoverOpenFaceModels(device, bearer, query = "qwen 3", verifiedOnly = true, limit = 20)
            assertEquals("openface.co", discovered.mirrorHost)
            assertTrue(discovered.desktopTorActive)
            assertEquals(1, discovered.models.size)
            val discoverHttpReq = server.takeRequest()
            assertEquals("/v1/models/discover?source=openface&verified_only=true&limit=20&q=qwen+3", discoverHttpReq.target)

            // 3. HMAC-verified stage 200 OK
            val stageBody = """{"status":"staged_for_review","handoffId":"hf-123","message":"Staged for review on Mac Studio"}"""
            val stageSig = CloakCompanionClient.computeSignatureHeader(bearer, stageBody.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", stageSig)
                    .body(stageBody)
                    .build()
            )
            val staged = client.stageOpenFaceModel(device, bearer, stageReq)
            assertEquals("staged_for_review", staged.normalizedStatus)
            assertEquals("hf-123", staged.handoffId)
            val stageHttpReq = server.takeRequest()
            assertEquals("/v1/models/openface/stage", stageHttpReq.target)

            // 4. Deterministic 409 listing_changed_rebrowse & 403 emergency_local_lock_active
            server.enqueue(MockResponse.Builder().code(409).body("""{"error":"listing_changed_rebrowse"}""").build())
            var err409: Throwable? = null
            try {
                client.stageOpenFaceModel(device, bearer, stageReq)
            } catch (e: Throwable) {
                err409 = e
            }
            assertTrue(err409 != null && CloakCompanionClient.isListingChangedRebrowse(err409))

            server.enqueue(MockResponse.Builder().code(403).body("""{"error":"emergency_local_lock_active"}""").build())
            var err403: Throwable? = null
            try {
                client.discoverOpenFaceModels(device, bearer)
            } catch (e: Throwable) {
                err403 = e
            }
            assertTrue(err403 != null && CloakCompanionClient.isEmergencyLocalLockActive(err403))

            // 5. DevicePayload decodes capabilities array AND CSV string on confirmDeviceStatus
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body("""{"name":"Mac Studio","platform":"macos","capabilities":["openface-browse","approvals-v3"]}""")
                    .build()
            )
            val updatedArray = client.confirmDeviceStatus(device, bearer)
            assertEquals(listOf("openface-browse", "approvals-v3"), updatedArray.capabilities)

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body("""{"name":"Mac Studio","platform":"macos","capabilities":"openface-browse, darkbloom"}""")
                    .build()
            )
            val updatedCsv = client.confirmDeviceStatus(device, bearer)
            assertEquals(listOf("openface-browse", "darkbloom"), updatedCsv.capabilities)
        } finally {
            RegentsHttpFactory.setGlobalConnectionsPolicy(previousPolicy)
            server.close()
        }
    }
}
