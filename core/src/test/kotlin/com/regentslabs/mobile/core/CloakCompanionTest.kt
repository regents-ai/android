package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.model.CloakDesktopPlatform
import com.regentslabs.mobile.core.model.CloakEarnProviderStatus
import com.regentslabs.mobile.core.model.CloakEarnStatus
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloakVaultGuardianEnvelope
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.CloakSignatureException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64

class CloakCompanionTest {

    @Test
    fun `verifies nested cloakvault guardian envelope checksum, rejects weak params, and exports QR restore`() {
        val salt = Base64.getEncoder().encodeToString(ByteArray(16) { it.toByte() })
        val cipher = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val env = CloakVaultGuardianEnvelope(
            format = CloakVaultGuardianBundle.EXPECTED_FORMAT,
            version = 1,
            kdf = "pbkdf2-hmac-sha512",
            rounds = 600_000,
            saltBase64 = salt,
            ciphertextBase64 = cipher,
        )
        val valid = CloakVaultGuardianBundle(
            schemaVersion = 1,
            bundleID = "11111111-1111-1111-1111-111111111111",
            deviceName = "Studio Mac",
            createdAt = "2026-12-07T00:00:00Z",
            walletKinds = listOf("surplus", "venice"),
            walletAddresses = mapOf("surplus" to "0x1111111111111111111111111111111111111111"),
            envelopeSHA256 = env.computeCanonicalSha256(),
            envelope = env,
        )
        assertEquals(CloakVaultGuardianBundle.VerificationResult.Valid, valid.verify())
        assertTrue(valid.qrRestorePayloadString().contains("regents-cloak-wallet-vault"))

        assertTrue(valid.copy(envelope = env.copy(rounds = 10_000)).verify() is CloakVaultGuardianBundle.VerificationResult.Invalid)
        assertTrue(valid.copy(envelopeSHA256 = "0".repeat(64)).verify() is CloakVaultGuardianBundle.VerificationResult.Invalid)
        assertTrue(valid.copy(deviceName = "/Users/sean/Mac").verify() is CloakVaultGuardianBundle.VerificationResult.Invalid)
    }

    @Test
    fun `executes Cloak v2 pairing handshake and verifies 5-rail wallets summary HMAC`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            // 1. POST /v1/pair (200) -> 2. GET /v1/device (200)
            server.enqueue(MockResponse.Builder().code(200).body("""{"status":"paired"}""").build())
            server.enqueue(MockResponse.Builder().code(200).body("""{"name":"Sean Mac Studio"}""").build())

            val client = CloakCompanionClient()
            val endpoint = server.url("/").toString().trimEnd('/')
            val pairResult = client.pairDevice(
                endpointUrl = endpoint,
                tailscaleUrl = null,
                inviteToken = "invite_token_abc",
            )
            assertTrue(pairResult.device.confirmed)
            assertEquals("Sean Mac Studio", pairResult.device.deviceName)
            assertTrue(pairResult.bearerToken.length >= 40)

            val pairReq = server.takeRequest()
            assertEquals("Bearer invite_token_abc", pairReq.headers["Authorization"])
            assertTrue(pairReq.body!!.utf8().contains(pairResult.bearerToken))
            val devReq = server.takeRequest()
            assertEquals("Bearer ${pairResult.bearerToken}", devReq.headers["Authorization"])

            // 3. GET /v1/wallets/summary with all 5 Cloak rails & HMAC-SHA256
            val summaryJson = """
                {
                  "version": 1,
                  "generatedAt": "2026-12-07T01:00:00Z",
                  "deviceName": "Sean Mac Studio",
                  "securityProfile": "privateCloud",
                  "totalSpendableMicroUSD": 42000000,
                  "formattedTotalUSD": "$42.00",
                  "isLowBalance": false,
                  "surplus": {
                    "status": "ready",
                    "chainID": 8453,
                    "network": "Base",
                    "asset": "USDC",
                    "depositAddress": "0x1111111111111111111111111111111111111111",
                    "walletBalanceMicroUSD": 30000000,
                    "apiCreditMicroUSD": 0,
                    "totalMicroUSD": 30000000,
                    "canRefill": true
                  },
                  "venice": {
                    "status": "ready",
                    "chainID": 8453,
                    "network": "Base",
                    "asset": "USDC",
                    "depositAddress": "0x2222222222222222222222222222222222222222",
                    "walletBalanceMicroUSD": 12000000,
                    "usdCreditMicroUSD": 0,
                    "diemCreditMicroUSD": 0,
                    "totalMicroUSD": 12000000,
                    "canRefill": true
                  }
                }
            """.trimIndent()
            val sigHeader = CloakCompanionClient.computeSignatureHeader(pairResult.bearerToken, summaryJson.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", sigHeader)
                    .body(summaryJson)
                    .build()
            )
            val summary = client.getWalletsSummary(pairResult.device, pairResult.bearerToken)
            assertTrue(summary.signatureVerified)
            assertEquals(42_000_000L, summary.totalSpendableUsdc.microUnits)
            assertEquals(2, summary.refillTargets.size)
            assertTrue(summary.primaryBaseRefillTarget!!.supportsDirectBaseUsdcRefill)

            // 4. Tampered HMAC must throw CloakSignatureException
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", "hmac-sha256=${"0".repeat(64)}")
                    .body(summaryJson)
                    .build()
            )
            var threwSig = false
            try {
                client.getWalletsSummary(pairResult.device, pairResult.bearerToken)
            } catch (_: CloakSignatureException) {
                threwSig = true
            }
            assertTrue(threwSig)
        } finally {
            server.close()
        }
    }

    @Test
    fun `validates Bonjour TXT records, CloakTranscript parent chains, and strict transport`() {
        val txt = CloakBonjourTxtRecord.parse(
            mapOf(
                "v" to "2",
                "proto" to "cloak-handoff",
                "device" to "Sean Mac Studio",
                "fp" to "a1b2c3d4e5f60718",
                "ts" to "https://mac.tail9a.ts.net",
                "caps" to "chat,wallets,guardian",
            )
        )
        assertNotNull(txt)
        assertEquals("a1b2c3d4e5f60718", txt!!.fingerprint)
        assertTrue("guardian" in txt.capabilities)

        val validTranscript = CloakTranscript(
            id = "t1",
            threadID = "th1",
            title = "Private memo",
            messages = listOf(
                CloakTranscript.Message(id = "m1", parentID = null, role = "user", text = "Hello"),
                CloakTranscript.Message(id = "m2", parentID = "m1", role = "assistant", text = "Hi there"),
            ),
        )
        assertTrue(validTranscript.validate())
        val brokenChain = validTranscript.copy(
            messages = listOf(
                CloakTranscript.Message(id = "m1", parentID = null, role = "user", text = "Hello"),
                CloakTranscript.Message(id = "m2", parentID = "wrong", role = "assistant", text = "Hi"),
            )
        )
        assertFalse(brokenChain.validate())

        val httpClient = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true)
        var blocked = false
        try {
            httpClient.newCall(Request.Builder().url("http://example.com/v1/test").build()).execute()
        } catch (e: IOException) {
            blocked = e.message?.contains("Blocked non-HTTPS") == true
        }
        assertTrue(blocked)
    }

    @Test
    fun `parses cross-platform CloakDesktopPlatform across TXT, URL, and JSON and executes v3 control endpoints with HMAC and redaction`() = runTest {
        assertEquals(CloakDesktopPlatform.MACOS, CloakDesktopPlatform.parse("darwin"))
        assertEquals(CloakDesktopPlatform.WINDOWS, CloakDesktopPlatform.parse("win32"))
        assertEquals(CloakDesktopPlatform.LINUX, CloakDesktopPlatform.parse("linux"))
        assertEquals(null, CloakDesktopPlatform.parse("solaris"))

        val txt = CloakBonjourTxtRecord.parse(
            mapOf(
                "v" to "2",
                "proto" to "cloak-handoff",
                "device" to "Linux GPU Rig",
                "fp" to "0123456789abcdef",
                "os" to "linux",
                "caps" to "control,earn",
            )
        )
        assertEquals(CloakDesktopPlatform.LINUX, txt?.platform)
        assertTrue(txt?.capabilities?.contains("earn") == true)

        val winQr = RegentUniversalQR.parse(
            "regentsmobile://cloak-pair?v=2&invite=token_win_123&lan=http%3A%2F%2F192.168.1.42%3A17654&name=Workstation&fp=0123456789abcdef&platform=windows"
        ) as RegentUniversalQR.Payload.CloakPairing
        assertEquals("windows", winQr.platform)

        val linuxJsonQr = RegentUniversalQR.parse(
            """{"v":2,"type":"cloak-pair","invite":"token_linux_456","lan":"http://10.0.0.18:17654","name":"Ubuntu Box","fp":"abcdef0123456789","os":"linux"}"""
        ) as RegentUniversalQR.Payload.CloakPairing
        assertEquals("linux", linuxJsonQr.platform)

        // Cross-platform redaction guard blocks macOS, Linux, Windows host paths & API keys
        for (badDetail in listOf(
            "Serving from /Users/sean/models/qwen.gguf",
            "Cache at /home/ubuntu/.cloak/models",
            "Model in C:\\Users\\sean\\AppData\\cloak",
            "Key " + listOf("sk-", "1234567890abcdef", "1234567890abcdef").joinToString(""),
        )) {
            val leaked = CloakRemoteControlStatus(
                platform = "windows",
                deviceName = "Desktop",
                securityProfile = "privateCloud",
                appsPaused = false,
                connectedAppCount = 1,
                earn = CloakEarnStatus(
                    providers = listOf(
                        CloakEarnProviderStatus(
                            id = "darkbloom",
                            name = "Darkbloom",
                            status = "error",
                            canControl = true,
                            settlement = "0% Regents fee",
                            detail = badDetail,
                        )
                    )
                ),
                updatedAt = "2026-12-07T18:30:00Z",
            )
            assertTrue("Expected redaction violation for: $badDetail", leaked.redactionViolations().isNotEmpty())
        }

        // MockWebServer test of GET /v1/control/status, POST /v1/control/apps, POST /v1/control/earn, POST /v1/control/security-profile
        val server = MockWebServer()
        server.start()
        try {
            val bearer = "companion-bearer-v3-secret"
            val device = CloakPairedDevice(
                deviceName = "Ubuntu GPU Rig",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                platform = "linux",
                pairedAtEpochMs = 1L,
            )
            val statusBody = """
                {
                  "version": 1,
                  "platform": "linux",
                  "deviceName": "Ubuntu GPU Rig",
                  "securityProfile": "localOnly",
                  "appsPaused": true,
                  "connectedAppCount": 3,
                  "earn": {
                    "providers": [
                      {
                        "id": "darkbloom",
                        "name": "Darkbloom",
                        "status": "serving",
                        "canControl": true,
                        "activeModel": "Qwen 3.5 27B",
                        "pausedByQoS": false,
                        "requestsServed": 42,
                        "formattedEarnedUSD": "$3.85",
                        "settlement": "0% Regents fee",
                        "detail": "Serving idle compute"
                      },
                      {
                        "id": "antseed",
                        "name": "Antseed",
                        "status": "coming_soon",
                        "canControl": false,
                        "settlement": "USDC P2P",
                        "detail": "Peer-to-peer inference"
                      }
                    ]
                  },
                  "updatedAt": "2026-12-07T18:30:00Z"
                }
            """.trimIndent()
            val sig = CloakCompanionClient.computeSignatureHeader(bearer, statusBody.toByteArray(Charsets.UTF_8))
            repeat(4) {
                server.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .addHeader("X-Cloak-Signature", sig)
                        .body(statusBody)
                        .build()
                )
            }

            val client = CloakCompanionClient()
            val st = client.getControlStatus(device, bearer)
            assertEquals(CloakDesktopPlatform.LINUX, st.resolvedPlatform)
            assertTrue(st.appsPaused)
            assertTrue(st.isLocalOnly)
            assertEquals("Serving", st.earn.providers[0].statusLabel)
            assertEquals("Coming Soon", st.earn.providers[1].statusLabel)

            client.setAppsPaused(device, bearer, paused = true)
            client.setEarnServing(device, bearer, provider = "darkbloom", start = false)
            client.lockDesktopToLocalOnly(device, bearer)

            assertEquals("/v1/control/status", server.takeRequest().target)
            val appsReq = server.takeRequest()
            assertEquals("/v1/control/apps", appsReq.target)
            assertTrue(appsReq.body!!.utf8().contains("\"paused\":true"))
            val earnReq = server.takeRequest()
            assertEquals("/v1/control/earn", earnReq.target)
            assertTrue(earnReq.body!!.utf8().contains("\"provider\":\"darkbloom\""))
            assertTrue(earnReq.body!!.utf8().contains("\"action\":\"stop\""))
            val lockReq = server.takeRequest()
            assertEquals("/v1/control/security-profile", lockReq.target)
            assertTrue(lockReq.body!!.utf8().contains("\"securityProfile\":\"localOnly\""))
        } finally {
            server.close()
        }
    }
}
