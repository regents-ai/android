package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.PreparedUsdcTransfer
import com.regentslabs.mobile.core.model.RegentCommandPaletteMatcher
import com.regentslabs.mobile.core.qr.LanHostValidator
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.security.RegentsModelPathGuard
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

        // Valid LAN IPv4, IPv6 ULA/link-local/loopback, .local, and Tailscale HTTPS must still pass.
        val valid = listOf(
            "http://192.168.1.24:17654",
            "http://10.0.0.42:17654",
            "http://172.16.4.9:17654",
            "http://100.88.12.5:17654",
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

    // 2. Auth QR origin hardening: reject bare `.ts.net` and userinfo-bearing origins
    @Test
    fun `rejects bare ts_net and userinfo-bearing origins in auth QR payloads`() {
        val maliciousPayloads = listOf(
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=.ts.net",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=https://evil.com@regents.sh",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=https://regents.sh:8443",
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=http://regents.sh",
            "https://evil.com@regents.sh/qr-auth?challengeId=chl_abc12345",
            "https://regents.sh:8443/qr-auth?challengeId=chl_abc12345",
            """{"type":"qr-auth","challengeId":"chl_abc12345","origin":"https://evil.com@regents.sh"}""",
            """{"type":"qr-auth","challengeId":"chl_abc12345","origin":".ts.net"}""",
        )
        for (payload in maliciousPayloads) {
            val parsed = RegentUniversalQR.parse(payload)
            assertTrue("Expected auth QR to be rejected: $payload -> $parsed", parsed is RegentUniversalQR.Payload.Unsupported)
        }

        val validTailscaleAuth = RegentUniversalQR.parse(
            "regentsmobile://qr-auth?challengeId=chl_abc12345&origin=studio.tail9a.ts.net"
        )
        assertTrue(validTailscaleAuth is RegentUniversalQR.Payload.RegentsAuth)
        assertEquals("studio.tail9a.ts.net", (validTailscaleAuth as RegentUniversalQR.Payload.RegentsAuth).sourceHost)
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
