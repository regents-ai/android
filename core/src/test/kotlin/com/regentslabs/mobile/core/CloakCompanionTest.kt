package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.CloakSignatureException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64

class CloakCompanionTest {

    @Test
    fun `verifies canonical cloakvault guardian bundle checksum and rejects weak parameters`() {
        val salt = Base64.getEncoder().encodeToString(ByteArray(16) { it.toByte() })
        val cipher = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val unsigned = CloakVaultGuardianBundle(
            format = CloakVaultGuardianBundle.EXPECTED_FORMAT,
            version = 1,
            kdf = "pbkdf2-sha256",
            rounds = 210_000,
            saltBase64 = salt,
            ciphertextBase64 = cipher,
            checksumSha256 = "",
            walletCount = 2,
            deviceName = "Studio Mac",
        )
        val valid = unsigned.copy(checksumSha256 = unsigned.computeCanonicalSha256())
        assertEquals(CloakVaultGuardianBundle.VerificationResult.Valid, valid.verify())

        assertTrue(valid.copy(rounds = 10_000).verify() is CloakVaultGuardianBundle.VerificationResult.Invalid)
        assertTrue(valid.copy(checksumSha256 = "0".repeat(64)).verify() is CloakVaultGuardianBundle.VerificationResult.Invalid)
        assertTrue(
            valid.copy(deviceName = "/Users/sean/Mac").verify() is CloakVaultGuardianBundle.VerificationResult.Invalid
        )
    }

    @Test
    fun `verifies X-Cloak-Signature HMAC on wallets summary and rejects tampered bodies`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val token = "cloak_bearer_secret_token_2026"
            val bodyJson = """
                {
                  "deviceName": "Sean Mac Studio",
                  "wallets": [
                    {"id": "w1", "label": "Treasury", "address": "0x1111111111111111111111111111111111111111", "usdcMicroUnits": 25000000}
                  ]
                }
            """.trimIndent()
            val sigHeader = CloakCompanionClient.computeSignatureHeader(token, bodyJson.toByteArray(Charsets.UTF_8))

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", sigHeader)
                    .body(bodyJson)
                    .build()
            )

            val client = CloakCompanionClient()
            val device = CloakPairedDevice(
                deviceId = "dev_1",
                deviceName = "Sean Mac Studio",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                pairedAtEpochMs = 1_700_000_000_000L,
            )
            val summary = client.getWalletsSummary(device, token)
            assertTrue(summary.signatureVerified)
            assertEquals(1, summary.wallets.size)
            assertEquals(25_000_000L, summary.wallets.first().usdcMicroUnits)

            // Now tamper signature -> must throw CloakSignatureException
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", "hmac-sha256=${"0".repeat(64)}")
                    .body(bodyJson)
                    .build()
            )
            var threwSignatureError = false
            try {
                client.getWalletsSummary(device, token)
            } catch (_: CloakSignatureException) {
                threwSignatureError = true
            }
            assertTrue("Expected CloakSignatureException on invalid HMAC", threwSignatureError)
        } finally {
            server.close()
        }
    }

    @Test
    fun `strict transport interceptor blocks cleartext HTTP to public hosts`() {
        val client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true)
        var blocked = false
        try {
            client.newCall(Request.Builder().url("http://example.com/v1/test").build()).execute()
        } catch (e: IOException) {
            blocked = e.message?.contains("Blocked non-HTTPS") == true
        }
        assertTrue(blocked)
        assertFalse(CloakCompanionClient.verifyHmacSignature("tok", "abc".toByteArray(), "bad-prefix"))
    }
}
