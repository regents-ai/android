package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.PreparedUsdcTransfer
import com.regentslabs.mobile.core.model.RegentCommandPaletteMatcher
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.PrivacyPolicyBlockedException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.security.LanHostValidator
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.RegentsModelPathGuard
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/**
 * Security & correctness regression suite porting every finding from iOS `ChallengerRegressionTests.swift`
 * + `RegentsKitPrimitivesTests.swift`.
 */
class ChallengerRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // 1. Cloak LAN SSRF bypass regression: public DNS names starting with IPv4/ULA prefixes MUST be rejected!
    @Test
    fun `rejects public DNS hostnames mimicking private IPv4 or IPv6 ULA prefixes`() {
        val spoofed = listOf(
            "http://192.168.1.1.evil.com:17654",
            "http://10.0.0.1.attacker.io:17654",
            "http://fc.evil.com:8080",
            "http://fd.evil.com:17654",
            "http://fc00.attacker.io:17654",
            "http://fdic.gov",
            "http://fe80.evil.com:8080",
            "http://.local:17654",
            "http://..local:17654",
            "http://user:pass@192.168.1.24:17654",
            "http://192.168.1.24:17654/evil?q=1",
            "https://.ts.net",
            "https://..ts.net",
            "https://evil.ts.net.attacker.com",
            "https://evil.com@mac.tail9a.ts.net",
        )
        for (url in spoofed) {
            assertFalse("Expected Cloak validator to reject SSRF/spoofed URL: $url", LanHostValidator.isAllowedCloakEndpoint(url))
        }

        // Build 22 parity: CGNAT 100.64.0.0/10 is blocked from cleartext HTTP (Tailscale must use HTTPS *.ts.net).
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("http://100.88.12.5:17654"))

        // Valid LAN IPv4, IPv6 ULA/link-local/loopback, .local, and Tailscale HTTPS must still pass.
        val valid = listOf(
            "http://192.168.1.24:17654",
            "http://10.0.0.42:17654",
            "http://172.16.4.9:17654",
            "http://127.0.0.1:17654",
            "http://localhost:17654",
            "http://studio-mac.local:17654",
            "http://[::1]:17654",
            "http://[fd12:3456:789a::1]:17654",
            "http://[fc00::1]:17654",
            "http://[fe80::1]:17654",
            "https://studio.tail9a.ts.net",
        )
        for (url in valid) {
            assertTrue("Expected Cloak validator to allow legitimate local/Tailscale URL: $url", LanHostValidator.isAllowedCloakEndpoint(url))
        }

        // Bonjour TXT record must reject non-Tailscale origin spoof
        val txt = CloakBonjourTxtRecord.parse(
            mapOf(
                "proto" to "cloak-handoff",
                "device" to "Studio Mac",
                "fp" to "a1b2c3d4e5f60718",
                "ts" to "https://evil.ts.net.attacker.com",
            )
        )
        assertNull(txt?.tailscaleOrigin)
    }

    // 2. Auth QR origin hardening: reject arbitrary *.ts.net, bare .ts.net, and userinfo-bearing origins
    @Test
    fun `rejects arbitrary ts_net and userinfo-bearing origins in auth QR payloads`() {
        val maliciousPayloads = listOf(
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=.ts.net",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=studio.tail9a.ts.net",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=https://evil.tail9a.ts.net",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=https://evil.com@regents.sh",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=https://regents.sh:8443",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=http://regents.sh",
            "https://evil.com@regents.sh/qr-auth?challengeId=chl_abc12345",
            "https://regents.sh:8443/qr-auth?challengeId=chl_abc12345",
            """{"type":"qr-auth","challengeId":"chl_abc12345","origin":"https://evil.com@regents.sh"}""",
            """{"type":"qr-auth","challengeId":"chl_abc12345","origin":".ts.net"}""",
            """{"type":"qr-auth","challengeId":"chl_abc12345","origin":"attacker.tail123.ts.net"}""",
        )
        for (payload in maliciousPayloads) {
            val parsed = RegentUniversalQR.parse(payload)
            assertTrue("Expected auth QR to be rejected: $payload -> $parsed", parsed is RegentUniversalQR.Payload.Unsupported)
        }

        val validRegentsAuth = RegentUniversalQR.parse(
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=app.regents.sh"
        )
        assertTrue(validRegentsAuth is RegentUniversalQR.Payload.RegentsAuth)
        assertEquals("app.regents.sh", (validRegentsAuth as RegentUniversalQR.Payload.RegentsAuth).sourceHost)
    }

    @Test
    fun `rejects zero-amount EIP-681 and base payment URIs`() {
        val recipient = "0x2222222222222222222222222222222222222222"
        val zeroPayloads = listOf(
            "ethereum:${BaseChain.USDC_CONTRACT}@8453/transfer?address=$recipient&uint256=0",
            "ethereum:pay-${BaseChain.USDC_CONTRACT}@8453/transfer?address=$recipient&uint256=0.0",
            "ethereum:$recipient@8453?amount=0",
            "ethereum:$recipient@8453?value=0",
            "base:$recipient?amount=0",
            "base:$recipient?amount=0.00",
            "base:$recipient?uint256=0",
            "regentsmobile://pay?to=$recipient&amount=0",
        )
        for (raw in zeroPayloads) {
            val parsed = RegentUniversalQR.parse(raw)
            assertTrue("Expected zero-amount payment QR to be rejected: $raw -> $parsed", parsed is RegentUniversalQR.Payload.Unsupported)
        }

        // Omitted amount remains valid (user enters amount in sheet)
        assertTrue(RegentUniversalQR.parse("base:$recipient") is RegentUniversalQR.Payload.BasePayment)
        assertTrue(RegentUniversalQR.parse("ethereum:${BaseChain.USDC_CONTRACT}@8453/transfer?address=$recipient") is RegentUniversalQR.Payload.BasePayment)
    }

    @Test
    fun `enforces AllowedConnectionsPolicy LOCAL_ONLY at OkHttp layer while permitting LAN companion`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())
            val localOnlyClient = RegentsHttpFactory.createEphemeralClient(
                allowLanCleartext = true,
                policyProvider = { AllowedConnectionsPolicy.LOCAL_ONLY },
            )

            // Remote public cloud endpoints MUST fail closed with PrivacyPolicyBlockedException
            for (remoteUrl in listOf(
                "https://api.venice.ai/api/v1/models",
                "https://api.inference.boundless.network/mpp/v1/models",
                "https://regents-mobile-server.fly.dev/mobile/account",
            )) {
                var blocked = false
                try {
                    localOnlyClient.newCall(Request.Builder().url(remoteUrl).build()).execute()
                } catch (_: PrivacyPolicyBlockedException) {
                    blocked = true
                }
                assertTrue("Expected LOCAL_ONLY to block remote URL: $remoteUrl", blocked)
            }

            // Local LAN / loopback companion MUST still succeed under LOCAL_ONLY
            localOnlyClient.newCall(Request.Builder().url(server.url("/v1/device")).build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun `validates Cloak UUID path params, stream-caps oversized bodies, and enforces 90s chat timeout`() = runTest {
        assertEquals(90_000L, CloakCompanionClient.CHAT_TURN_READ_TIMEOUT_MS)

        val client = CloakCompanionClient()
        val device = CloakPairedDevice(
            deviceName = "Mac",
            endpointUrl = "http://127.0.0.1:17654",
            pairedAtEpochMs = 1L,
        )
        val badIds = listOf("../control/apps", "abc?x=1", "not-a-uuid", "", "12345")
        for (bad in badIds) {
            var rejectedTransfer = false
            try {
                client.acknowledgeTransfer(device, "tok", bad)
            } catch (_: IllegalArgumentException) {
                rejectedTransfer = true
            }
            assertTrue("Expected invalid UUID transferId to fail: $bad", rejectedTransfer)

            var rejectedApproval = false
            try {
                client.submitApprovalDecision(
                    device,
                    "tok",
                    bad,
                    CloakRemoteApprovalDecisionRequest(
                        decision = "rejected",
                        challengeNonce = "nonce-1",
                        biometricVerified = false,
                        decidedByDevice = "Test",
                    ),
                )
            } catch (_: IllegalArgumentException) {
                rejectedApproval = true
            }
            assertTrue("Expected invalid UUID approvalId to fail: $bad", rejectedApproval)

            var rejectedScreenshot = false
            try {
                client.fetchScreenshotResultBytes(device, "tok", bad, "11111111-1111-1111-1111-111111111111")
            } catch (_: IllegalArgumentException) {
                rejectedScreenshot = true
            }
            assertTrue("Expected invalid UUID searchId to fail: $bad", rejectedScreenshot)
        }

        // Stream-capped reader rejects payloads over maxBytes
        val oversized = ByteArray(1024) { 0x41 }.toResponseBody("application/octet-stream".toMediaType())
        var threwCap = false
        try {
            CloakCompanionClient.readBoundedBytes(oversized, maxBytes = 256, label = "TestPayload")
        } catch (e: IOException) {
            threwCap = e.message?.contains("safety limit") == true
        }
        assertTrue("Expected stream-capped reader to reject oversized body", threwCap)
    }

    @Test
    fun `streaming redaction restorer restores placeholders split across SSE chunk boundaries`() {
        val map = RedactionMap()
        val res = map.redact("Email alice@regents.sh about 0x1111111111111111111111111111111111111111")
        assertEquals("Email [EMAIL_1] about [ETH_1]", res.redactedText)

        val restorer = map.createStreamingRestorer()
        val chunks = listOf("Contact ", "[EM", "AIL_", "1]", " regarding ", "[ETH", "_1", "] today.")
        for (c in chunks) {
            restorer.append(c)
        }
        assertEquals(
            "Contact alice@regents.sh regarding 0x1111111111111111111111111111111111111111 today.",
            restorer.finish(),
        )
    }

    @Test
    fun `curated on-device model descriptors match their download URLs`() {
        val onDevice = DefaultModels.curatedModels.filter { it.route == InferenceRoute.ON_DEVICE }
        assertTrue(onDevice.isNotEmpty())
        val qwen = onDevice.first { it.id.contains("qwen", ignoreCase = true) }
        assertTrue("Qwen model ID should match Qwen2.5-1.5B URL", qwen.id.contains("2.5") && qwen.downloadUrl!!.contains("Qwen2.5-1.5B"))
    }

    // 3. PreparedUsdcTransfer.validate hardening: reject non-hex calldata, zero amounts, recipient/amount mismatches
    @Test
    fun `rejects non-hex calldata, zero-amount calldata, and recipient or amount mismatches`() {
        val smartAcct = "0x1111111111111111111111111111111111111111"
        val recipient = EvmAddress.require("0x2222222222222222222222222222222222222222")
        val attacker = EvmAddress.require("0x9999999999999999999999999999999999999999")
        val amount = BaseUSDC(10_000_000L)

        // Non-hex calldata body
        val nonHex = PreparedUsdcTransfer(
            action = "pay",
            chainId = BaseChain.CHAIN_ID,
            to = BaseChain.USDC_CONTRACT,
            value = "0",
            data = "0xa9059cbb" + "z".repeat(128),
            expectedSigner = smartAcct,
        )
        assertTrue(nonHex.validate(smartAcct, recipient, amount) is PreparedUsdcTransfer.ValidationResult.Invalid)

        // Zero amount calldata
        val zeroAmount = PreparedUsdcTransfer(
            action = "pay",
            chainId = BaseChain.CHAIN_ID,
            to = BaseChain.USDC_CONTRACT,
            value = "0",
            data = BaseUSDC.ZERO.encodeErc20TransferCalldata(recipient),
            expectedSigner = smartAcct,
        )
        assertTrue(zeroAmount.validate(smartAcct, recipient, null) is PreparedUsdcTransfer.ValidationResult.Invalid)

        // Recipient mismatch
        val recipientMismatch = PreparedUsdcTransfer(
            action = "pay",
            chainId = BaseChain.CHAIN_ID,
            to = BaseChain.USDC_CONTRACT,
            value = "0",
            data = amount.encodeErc20TransferCalldata(attacker),
            expectedSigner = smartAcct,
        )
        assertTrue(recipientMismatch.validate(smartAcct, recipient, amount) is PreparedUsdcTransfer.ValidationResult.Invalid)

        // Amount mismatch
        val amountMismatch = PreparedUsdcTransfer(
            action = "pay",
            chainId = BaseChain.CHAIN_ID,
            to = BaseChain.USDC_CONTRACT,
            value = "0",
            data = BaseUSDC(99_000_000L).encodeErc20TransferCalldata(recipient),
            expectedSigner = smartAcct,
        )
        assertTrue(amountMismatch.validate(smartAcct, recipient, amount) is PreparedUsdcTransfer.ValidationResult.Invalid)

        // Valid calldata passes
        val valid = PreparedUsdcTransfer(
            action = "pay",
            chainId = BaseChain.CHAIN_ID,
            to = BaseChain.USDC_CONTRACT,
            value = "0",
            data = amount.encodeErc20TransferCalldata(recipient),
            expectedSigner = smartAcct,
        )
        val res = valid.validate(smartAcct, recipient, amount)
        assertTrue(res is PreparedUsdcTransfer.ValidationResult.Valid)
    }

    // 4. Model file path traversal guard
    @Test
    fun `blocks path traversal and unsafe characters in local model paths`() {
        val baseDir = tempFolder.newFolder("local_models")
        val unsafeNames = listOf(
            "",
            "   ",
            ".",
            "..",
            "../escape.bin",
            "a/../../escape.bin",
            "/etc/passwd",
            "foo\\bar.litertlm",
            "a/./b",
            "model\u0000.litertlm",
            "%2e%2e%2fescape.bin",
            ".hidden.litertlm",
        )
        for (bad in unsafeNames) {
            assertNull("Expected unsafe file name to be rejected: '$bad'", RegentsModelPathGuard.validateFileName(bad))
            var threw = false
            try {
                RegentsModelPathGuard.resolveInside(baseDir, bad)
            } catch (_: IOException) {
                threw = true
            }
            assertTrue("Expected IOException for unsafe path: '$bad'", threw)
        }

        // Valid HuggingFace-style model ID & filename resolve strictly inside baseDir
        val stem = RegentsModelPathGuard.validateModelIdStem("google/gemma-4-E2B-it")
        assertEquals("google_gemma-4-E2B-it", stem)
        val resolved = RegentsModelPathGuard.resolveInside(baseDir, "$stem.litertlm")
        assertTrue(resolved.canonicalPath.startsWith(baseDir.canonicalPath))

        // Unsafe model IDs rejected
        assertNull(RegentsModelPathGuard.validateModelIdStem("../escape"))
        assertNull(RegentsModelPathGuard.validateModelIdStem("a/b/c"))
        assertNull(RegentsModelPathGuard.validateModelIdStem("/etc/passwd"))
        assertNull(RegentsModelPathGuard.validateModelIdStem("google/.."))
    }

    // 5. Fuzzy Command Palette Matcher parity with iOS `RegentCommandPaletteMatcher`
    @Test
    fun `ranks command palette candidates by exact, prefix, word, substring, and subsequence`() {
        val candidates = listOf(
            RegentCommandPaletteMatcher.Candidate("settings", "Settings & Privacy", listOf("shield", "keystore")),
            RegentCommandPaletteMatcher.Candidate("send", "Send Base USDC", listOf("pay", "transfer", "wallet")),
            RegentCommandPaletteMatcher.Candidate("scan", "Scan Universal QR", listOf("camera", "pair")),
            RegentCommandPaletteMatcher.Candidate("cloak", "Cloak Control Deck", listOf("mac", "desktop", "lan")),
        )
        // Exact/prefix title matches beat substring matches with stable tie-breaking by index
        assertEquals(listOf("settings", "send", "scan", "cloak"), RegentCommandPaletteMatcher.rank(candidates, "s"))
        assertEquals("send", RegentCommandPaletteMatcher.rank(candidates, "usdc").first())
        assertEquals("cloak", RegentCommandPaletteMatcher.rank(candidates, "ccd").first()) // subsequence C-C-D!
        assertEquals(candidates.map { it.id }, RegentCommandPaletteMatcher.rank(candidates, "   "))
    }
}
