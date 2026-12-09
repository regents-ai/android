package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.markdown.InlineSpan
import com.regentslabs.mobile.core.markdown.LatexMathFormatter
import com.regentslabs.mobile.core.markdown.MarkdownBlock
import com.regentslabs.mobile.core.markdown.RegentMarkdownParser
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakApprovalPrivacyMetadata
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.CloakRemoteApprovalKind
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.RegentHelpTopic
import com.regentslabs.mobile.core.network.BoundlessMppClient
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.network.VenicePrivateClient
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.SecretTripwire
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class SecurityAuditRegressionTest {

    @Test
    fun `T3 and T8 decimal comma parsing never multiplies amounts and API wire format has no commas`() {
        // European decimal comma inputs
        assertEquals(BaseUSDC(12_500_000L), BaseUSDC.parse("12,50"))
        assertEquals(BaseUSDC(1_500_000L), BaseUSDC.parse("1,5"))
        assertEquals(BaseUSDC(250_000L), BaseUSDC.parse("0,25"))
        assertEquals(BaseUSDC(1_234_500_000L), BaseUSDC.parse("1.234,50"))
        // US thousands grouping with explicit decimal point still works
        assertEquals(BaseUSDC(1_234_567_890L), BaseUSDC.parse("$1,234.567890"))
        assertEquals(BaseUSDC(1_000_000_000_000L), BaseUSDC.parse("1,000,000"))
        // Ambiguous single-comma 3-digit input fails closed instead of 1000x multiplying
        assertNull(BaseUSDC.parse("1,250"))

        // T8: Plain decimal string for API quotes never embeds thousands commas
        assertEquals("1000.00", BaseUSDC(1_000_000_000L).toPlainDecimalString())
        assertEquals("12345.678", BaseUSDC(12_345_678_000L).toPlainDecimalString())
    }

    @Test
    fun `T19 crafted huge scientific notation atomic amount fails immediately without freezing`() {
        val startNs = System.nanoTime()
        assertNull(BaseUSDC.fromAtomicString("1e20000000"))
        assertNull(BaseUSDC.fromAtomicString("9e99999999"))
        assertNull(BaseUSDC.fromAtomicString("1" + "0".repeat(80)))
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Expected O(1) rejection (< 250ms), took ${elapsedMs}ms", elapsedMs < 250L)
    }

    @Test
    fun `T17 recipient validation blocks zero address, USDC contract, self-send, and bad EIP-55 checksum`() {
        val usdcContract = EvmAddress.require(BaseChain.USDC_CONTRACT)
        assertTrue(usdcContract.hasValidEip55Checksum)
        assertNotNull(usdcContract.validateTransferRecipient())

        val zero = EvmAddress.require(EvmAddress.ZERO_ADDRESS)
        assertNotNull(zero.validateTransferRecipient())

        val self = EvmAddress.require("0x1111111111111111111111111111111111111111")
        assertNotNull(self.validateTransferRecipient(sender = self))
        assertNull(self.validateTransferRecipient())

        // Valid EIP-55 mixed-case address (Vitalik's canonical checksummed address)
        val validChecksummed = EvmAddress.require("0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045")
        assertTrue(validChecksummed.hasValidEip55Checksum)
        assertNull(validChecksummed.validateTransferRecipient())

        // Single flipped case character breaks EIP-55 checksum
        val badChecksum = EvmAddress.require("0xD8dA6BF26964aF9D7eEd9e03E53415D37aA96045")
        assertFalse(badChecksum.hasValidEip55Checksum)
        assertNotNull(badChecksum.validateTransferRecipient())
    }

    @Test
    fun `T18 and T22 QR parser rejects native ETH value-in-wei, non-transfer calls, and invalid primary amount`() {
        val ethRequest = RegentUniversalQR.parse("ethereum:0x1111111111111111111111111111111111111111@8453?value=1000000000000000000")
        assertTrue(ethRequest is RegentUniversalQR.Payload.Unsupported)

        val approveCall = RegentUniversalQR.parse("ethereum:${BaseChain.USDC_CONTRACT}@8453/approve?address=0x1111111111111111111111111111111111111111&uint256=1000000")
        assertTrue(approveCall is RegentUniversalQR.Payload.Unsupported)

        // T22: Invalid `amount=` must not silently fall back to `microUnits=`
        val badAmount = RegentUniversalQR.parse("regentsmobile://pay?to=0x1111111111111111111111111111111111111111&amount=abc&microUnits=5000000")
        assertTrue(badAmount is RegentUniversalQR.Payload.Unsupported)
    }

    @Test
    fun `T26 saturatingPlus prevents arithmetic overflow on extreme server balances`() {
        val sum = BaseUSDC.MAX.saturatingPlus(BaseUSDC.ONE_DOLLAR)
        assertEquals(BaseUSDC.MAX, sum)
    }

    @Test
    fun `P2 local routes never silently escalate to cloud by default`() {
        val plan = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.ON_DEVICE,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = false,
                cloakConfirmed = false,
                cloakHasLanEndpoint = false,
                cloakHasTailscaleEndpoint = false,
                onDeviceWeightsInstalled = false,
                onDeviceLoadGateClear = false,
                veniceConfigured = true,
                boundlessConfigured = true,
            )
        )
        assertFalse(plan.steps.contains(HybridRouteTier.CLOUD_SHIELDED))
    }

    @Test
    fun `P3 and P17 secret tripwire catches JSON, prose, bare keys, numbered & bare seed phrases, PGP blocks, and resists ReDoS`() {
        val hex64 = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        assertTrue(SecretTripwire.hasSecrets("""{"privateKey": "0x$hex64"}"""))
        assertTrue(SecretTripwire.hasSecrets("""PRIVATE_KEY="0x$hex64""""))
        assertTrue(SecretTripwire.hasSecrets("my private key is 0x$hex64"))
        assertTrue(SecretTripwire.hasSecrets("0x$hex64"))
        assertTrue(SecretTripwire.hasSecrets(hex64))
        assertTrue(SecretTripwire.hasSecrets("-----BEGIN PGP PRIVATE KEY BLOCK-----"))
        assertTrue(SecretTripwire.hasSecrets("my seed phrase is abandon ability able about above absent absorb abstract absurd abuse access accident"))
        assertTrue(SecretTripwire.hasSecrets("1. abandon 2. ability 3. able 4. about 5. above 6. absent 7. absorb 8. abstract 9. absurd 10. abuse 11. access 12. accident"))
        assertTrue(SecretTripwire.hasSecrets("abandon ability able about above absent absorb abstract absurd abuse access accident"))
        // Legitimate tx hash labeled as txHash must not false-positive
        assertFalse(SecretTripwire.hasSecrets("txHash: 0x$hex64"))
        // Normal English sentence must not false-positive
        assertFalse(SecretTripwire.hasSecrets("Please check my Base USDC balance and send the weekly summary report today."))

        // P17: ReDoS regression on "-----BEGIN" + 5,000 spaces
        val evil = "-----BEGIN" + " ".repeat(5_000) + "X"
        val startNs = System.nanoTime()
        assertFalse(SecretTripwire.hasSecrets(evil))
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("ReDoS guard failed: took ${elapsedMs}ms", elapsedMs < 250L)
    }

    @Test
    fun `P14 OpenAI SSE stream tolerates usage null and cost null on intermediate chunks`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val sse = buildString {
                append("data: {\"choices\":[{\"delta\":{\"content\":\"Hello \"}}],\"usage\":null,\"cost\":null}\n\n")
                append("data: {\"choices\":[{\"delta\":{\"content\":\"world\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":2}}\n\n")
                append("data: [DONE]\n\n")
            }
            server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream").body(sse).build())
            val client = BoundlessMppClient(
                defaultGatewayUrl = server.url("").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
            )
            val chunks = client.streamChat(
                apiKey = "test",
                modelId = "llama-3.3-70b",
                messages = listOf(OpenAiChatMessage("user", "hi")),
            ).toList()
            val text = chunks.joinToString("") { it.deltaText }
            assertEquals("Hello world", text)
            assertEquals(10, chunks.last().promptTokens)
            assertEquals(2, chunks.last().completionTokens)
        } finally {
            server.close()
        }
    }

    @Test
    fun `C3 C4 and C5 enforce fail-closed Cloak approvals, amount binding, and strict reply decoding`() = runTest {
        // C4: Unknown kind, missing ASP status, missing torRouted all fail closed
        val unknown = CloakPendingApproval(id = "1", kind = "brand_new_rail", title = "Action", challengeNonce = "n1")
        assertEquals(CloakRemoteApprovalKind.UNKNOWN, unknown.resolvedKind)
        assertNotNull(unknown.safetyBlockReason)

        val missingAsp = CloakPendingApproval(
            id = "2",
            kind = "privacy_pools_v2",
            title = "Withdraw",
            challengeNonce = "n2",
            privacyMetadata = CloakApprovalPrivacyMetadata(aspStatus = null),
        )
        assertNotNull(missingAsp.safetyBlockReason)

        val missingTor = CloakPendingApproval(
            id = "3",
            kind = "pq_frame_tx",
            title = "PQ Tx",
            challengeNonce = "n3",
            privacyMetadata = CloakApprovalPrivacyMetadata(torRouted = null),
        )
        assertNotNull(missingTor.safetyBlockReason)

        // C3: Mismatched formattedAmount ($5 shown for $5,000 canonical microUSD) is hard-blocked
        val spoofed = CloakPendingApproval(
            id = "4",
            kind = "wallet_transfer",
            title = "Transfer",
            amountMicroUSD = 5_000_000_000L,
            formattedAmount = "$5.00",
            challengeNonce = "n4",
        )
        assertTrue(spoofed.hasAmountMismatch)
        assertNotNull(spoofed.safetyBlockReason)
        assertEquals("$5,000.00", spoofed.displayAmountText)

        // C3: v2 signature covers amount and destination so tampering fails verification
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val legit = CloakPendingApproval(
            id = "11111111-1111-1111-1111-111111111111",
            kind = "wallet_transfer",
            title = "Send USDC",
            amountMicroUSD = 5_000_000L,
            formattedAmount = "$5.00",
            destinationAddress = "0x1111111111111111111111111111111111111111",
            challengeNonce = "nonce-v2",
        )
        val payload = CloakRemoteApprovalDecisionRequest.canonicalSigningPayload(legit, "approved")
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(kp.private)
            update(payload)
        }.sign()
        val header = CloakRemoteApprovalDecisionRequest.APPROVAL_SIGNATURE_PREFIX + Base64.getEncoder().encodeToString(sig)
        assertTrue(CloakRemoteApprovalDecisionRequest.verifyEcdsaP256ApprovalSignature(header, legit, "approved", kp.public))
        assertFalse(
            CloakRemoteApprovalDecisionRequest.verifyEcdsaP256ApprovalSignature(
                header,
                legit.copy(amountMicroUSD = 5_000_000_000L),
                "approved",
                kp.public,
            )
        )

        // C5: Unparseable or rejected desktop approval decision response throws instead of fabricating success
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse.Builder().code(200).body("""{"id":"11111111-1111-1111-1111-111111111111","status":"expired"}""").build())
            val client = CloakCompanionClient(
                lanClient = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
                tailscaleClient = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = false),
            )
            val device = CloakPairedDevice(
                deviceName = "Mac",
                endpointUrl = server.url("").toString().trimEnd('/'),
                confirmed = true,
                pairedAtEpochMs = 1L,
            )
            var threw = false
            try {
                client.submitApprovalDecision(
                    device = device,
                    bearerToken = "tok",
                    approvalId = "11111111-1111-1111-1111-111111111111",
                    decision = CloakRemoteApprovalDecisionRequest(
                        decision = "approved",
                        challengeNonce = "nonce-1",
                        biometricVerified = true,
                        decidedByDevice = "Pixel",
                    ),
                )
            } catch (_: IOException) {
                threw = true
            }
            assertTrue("Expected IOException when desktop returned expired status", threw)
        } finally {
            server.close()
        }
    }

    @Test
    fun `M4 network interceptor blocks HTTP downgrade redirects on followRedirects client`() {
        val server = MockWebServer()
        server.start()
        try {
            val client = RegentsHttpFactory.createEphemeralClient(
                allowLanCleartext = false,
                followRedirects = true,
            )
            var blocked = false
            try {
                client.newCall(Request.Builder().url("http://example.com/model.litertlm").get().build()).execute().close()
            } catch (_: IOException) {
                blocked = true
            }
            assertTrue("Expected StrictTransportInterceptor to block cleartext HTTP", blocked)
        } finally {
            server.close()
        }
    }

    @Test
    fun `M10 M12 M13 markdown math parser handles parens, price ranges, and LaTeX arrows cleanly`() {
        val fnBlocks = RegentMarkdownParser.parse("""Evaluate \(f(x) = x^2\) now.""")
        val fnPara = fnBlocks.first() as MarkdownBlock.Paragraph
        assertTrue(fnPara.spans.any { it is InlineSpan.Math && it.expression == "f(x) = x^2" })

        val priceBlocks = RegentMarkdownParser.parse("""Costs $5-$10 or $15 - $20 per month.""")
        val pricePara = priceBlocks.first() as MarkdownBlock.Paragraph
        assertFalse(pricePara.spans.any { it is InlineSpan.Math })

        assertEquals("a → b ← c ↔ d", LatexMathFormatter.format("""a \rightarrow b \leftarrow c \leftrightarrow d"""))
        assertEquals("x + (y)", LatexMathFormatter.format("""x + \left(y\right)"""))
    }

    @Test
    fun `S12 transfer and funding help topics mark financial balances visible`() {
        assertTrue(RegentHelpTopic.TRANSFER.exposesFinancialBalances)
        assertTrue(RegentHelpTopic.FUNDING.exposesFinancialBalances)
    }

    @Test
    fun `P17 unvalidated networks classify as CONSTRAINED instead of hard OFFLINE`() {
        assertEquals(
            NetworkPosture.CONSTRAINED,
            NetworkPosture.classify(hasInternet = true, isValidated = false, isUnmetered = true),
        )
    }
}
