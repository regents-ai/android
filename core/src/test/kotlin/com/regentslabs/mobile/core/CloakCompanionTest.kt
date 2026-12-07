package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloakVaultGuardianEnvelope
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.CloakSignatureException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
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
}
