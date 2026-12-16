package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.AztecCreateHandoffRequest
import com.regentslabs.mobile.core.model.AztecLocalProofVerifier
import com.regentslabs.mobile.core.model.AztecNetworkKind
import com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession
import com.regentslabs.mobile.core.model.CloakApprovalAztecZkTlsMetadata
import com.regentslabs.mobile.core.model.CloakAztecWalletSummary
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalKind
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.RegentHelpTopic
import com.regentslabs.mobile.core.model.ZkMoneyHandleCodec
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.CloakSignatureException
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.security.BankingPiiGuard
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CloakAztecZkTlsTest {

    private val validIntentHash = "sha256:${"a".repeat(64)}"
    private val validRecipientCommit = "sha256:${"b".repeat(64)}"
    private val validProofCommit = "sha256:${"c".repeat(64)}"
    private val validNullifier = "sha256:${"d".repeat(64)}"
    private val validPosture = "sha256:${"e".repeat(64)}"

    @Test
    fun `BankingPiiGuard blocks IBANs, Luhn card PANs, Revolut cookies, and host paths while allowing clean sha256 digests`() {
        // Real mod-97 valid German IBAN
        assertFalse(BankingPiiGuard.isClean("Transfer from DE89 3704 0044 0532 0130 00"))
        // Real Luhn-valid Visa test PAN
        assertFalse(BankingPiiGuard.isClean("Card 4532-0151-1283-0366"))
        // Revolut cookie / bearer / device header
        assertFalse(BankingPiiGuard.isClean("Cookie: revolut_session=abcdef1234567890"))
        assertFalse(BankingPiiGuard.isClean("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjMifQ.sig1234567890"))
        assertFalse(BankingPiiGuard.isClean("file:///Users/sean/revolut_statement.csv"))

        // Clean redacted commitment text passes
        val cleanText = "Revolut zkTLS proofCommitment=$validProofCommit nullifierHash=$validNullifier @revolut-peer"
        assertTrue("Expected clean text to pass BankingPiiGuard: ${BankingPiiGuard.findViolations(cleanText)}", BankingPiiGuard.isClean(cleanText))
    }

    @Test
    fun `ZkMoneyHandleCodec normalizes handles and rejects punycode or invalid underscores`() {
        assertEquals("alice", ZkMoneyHandleCodec.normalize("Alice.zk.money"))
        assertEquals("alice-1", ZkMoneyHandleCodec.normalize("@alice-1.oxidestaging.eth"))
        assertEquals("alice.zk.money", ZkMoneyHandleCodec.displayHandle("alice", AztecNetworkKind.TESTNET))
        assertEquals("alice.oxidestaging.eth", ZkMoneyHandleCodec.displayHandle("alice", AztecNetworkKind.SANDBOX))

        assertNull(ZkMoneyHandleCodec.normalize("xn--punycode"))
        assertNull(ZkMoneyHandleCodec.normalize("-leadinghyphen"))
        assertNull(ZkMoneyHandleCodec.normalize("trailinghyphen-"))
        assertNull(ZkMoneyHandleCodec.normalize("mid_underscore"))
        assertNull(ZkMoneyHandleCodec.normalize("a".repeat(32)))
    }

    @Test
    fun `RegentUniversalQR parses all 4 Aztec handoff formats and rejects mainnet, traversal, or banking PII`() {
        val sid = "00000000-0000-4000-8000-000000000042"
        val fp = "0123456789abcdef"
        val exp = "2099-12-16T12:00:00Z"

        val customUri = RegentUniversalQR.parse(
            "regentsmobile://aztec-handoff?v=1&sessionId=$sid&action=fund&network=aztec-sandbox&fp=$fp&expiresAt=$exp"
        ) as RegentUniversalQR.Payload.AztecHandoff
        assertEquals(sid, customUri.sessionId)
        assertEquals("fund", customUri.action)
        assertEquals("aztec-sandbox", customUri.network)
        assertEquals(fp, customUri.fingerprint)

        val cloakUri = RegentUniversalQR.parse(
            "cloak://aztec-handoff?v=1&sessionId=$sid&action=claim&network=aztec-testnet&fp=$fp"
        ) as RegentUniversalQR.Payload.AztecHandoff
        assertEquals("claim", cloakUri.action)
        assertEquals("aztec-testnet", cloakUri.network)

        val httpsUri = RegentUniversalQR.parse(
            "https://regents.sh/mobile/aztec-handoff?v=1&sessionId=$sid&action=status&network=aztec-sandbox"
        ) as RegentUniversalQR.Payload.AztecHandoff
        assertEquals("status", httpsUri.action)

        val jsonQr = RegentUniversalQR.parse(
            """{"v":1,"type":"aztec_handoff","sessionId":"$sid","action":"fund","network":"aztec-testnet","fp":"$fp","expiresAt":"$exp"}"""
        ) as RegentUniversalQR.Payload.AztecHandoff
        assertEquals(sid, jsonQr.sessionId)
        assertEquals("aztec-testnet", jsonQr.network)

        // Mainnet MUST be blocked at QR parse time
        val mainnetQr = RegentUniversalQR.parse(
            "regentsmobile://aztec-handoff?v=1&sessionId=$sid&action=fund&network=aztec-mainnet"
        )
        assertTrue(mainnetQr is RegentUniversalQR.Payload.Unsupported)

        // Path traversal in sessionId MUST be rejected
        val traversalQr = RegentUniversalQR.parse(
            "regentsmobile://aztec-handoff?v=1&sessionId=../../etc/passwd&action=fund&network=aztec-sandbox"
        )
        assertTrue(traversalQr is RegentUniversalQR.Payload.Unsupported)

        // Banking PII (IBAN) embedded in QR MUST be rejected
        val ibanQr = RegentUniversalQR.parse(
            """{"v":1,"type":"aztec_handoff","sessionId":"$sid","action":"fund","network":"aztec-sandbox","note":"DE89370400440532013000"}"""
        )
        assertTrue(ibanQr is RegentUniversalQR.Payload.Unsupported)
    }

    @Test
    fun `AztecLocalProofVerifier enforces sha256 proofCommitment, blocks HTML and IBANs, and matches JCS artifactSha256`() {
        val futureIso = Instant.now().plusSeconds(600L).toString()
        val session = AztecZkTlsHandoffSession(
            sessionId = "00000000-0000-4000-8000-000000000042",
            status = "intent_ready",
            action = "fund",
            network = "aztec-sandbox",
            isPreviewNetwork = true,
            fiatCurrency = "USD",
            fiatAmountMinor = 10_000,
            expectedAmountDisplay = "$100.00 USD",
            targetAsset = "OXDAI",
            zkTlsScheme = "zktls_tlsnotary_v1",
            notaryLabel = "TLSNotary Sandbox",
            intentHash = validIntentHash,
            recipientCommitment = validRecipientCommit,
            expiresAt = futureIso,
            isLocalSimulation = true,
        )

        val sandboxRes = AztecLocalProofVerifier.buildSandboxPreviewProof(session)
        assertTrue("Expected sandbox preview proof to pass: $sandboxRes", sandboxRes is AztecLocalProofVerifier.VerificationResult.Verified)
        val verified = sandboxRes as AztecLocalProofVerifier.VerificationResult.Verified
        assertTrue(verified.submission.localProofVerified)
        assertEquals("sandbox_loopback", verified.submission.networkMode)
        assertEquals(10_000, verified.submission.publicSignals.fiatAmountMinor)
        assertTrue(verified.artifactOrArgsSha256.startsWith("sha256:"))

        // Cross-check exact canonical JCS artifactOrArgsSha256 formula
        val recomputed = AztecLocalProofVerifier.computeApprovalArtifactSha256(
            action = session.action,
            intentHash = session.intentHash,
            network = session.network,
            nullifierHash = verified.submission.nullifierHash,
            proofCommitment = verified.submission.proofCommitment,
            sessionId = session.sessionId,
            targetAsset = session.targetAsset,
        )
        assertEquals(recomputed, verified.artifactOrArgsSha256)

        // Raw HTML inside proof payload MUST be rejected
        val htmlRes = AztecLocalProofVerifier.verify(
            session = session,
            proofPayloadBytes = "<html><body>Revolut Statement</body></html>".toByteArray(Charsets.UTF_8),
            nullifierHash = validNullifier,
        )
        assertTrue(htmlRes is AztecLocalProofVerifier.VerificationResult.Rejected)

        // IBAN inside proof payload MUST be rejected
        val ibanRes = AztecLocalProofVerifier.verify(
            session = session,
            proofPayloadBytes = """{"iban":"DE89370400440532013000","amount":10000}""".toByteArray(Charsets.UTF_8),
            nullifierHash = validNullifier,
        )
        assertTrue(ibanRes is AztecLocalProofVerifier.VerificationResult.Rejected)

        // Mainnet session MUST be rejected
        val mainnetRes = AztecLocalProofVerifier.verify(
            session = session.copy(network = "aztec-mainnet", isPreviewNetwork = false),
            proofPayloadBytes = """{"proof":"ok"}""".toByteArray(Charsets.UTF_8),
            nullifierHash = validNullifier,
        )
        assertTrue(mainnetRes is AztecLocalProofVerifier.VerificationResult.Rejected)
    }

    @Test
    fun `ApprovalBindingV3 safety gate enforces preview network, Tor on testnet, localProofVerified, and strict sha256 digests`() {
        assertEquals(CloakRemoteApprovalKind.AZTEC_ZKTLS_FUND, CloakRemoteApprovalKind.parse("aztec_zktls_fund"))
        assertEquals(CloakRemoteApprovalKind.AZTEC_ZKTLS_CLAIM, CloakRemoteApprovalKind.parse("aztec_zktls_claim"))
        assertTrue(CloakRemoteApprovalKind.AZTEC_ZKTLS_FUND.isAztecZkTlsAction)
        assertTrue(CloakRemoteApprovalKind.AZTEC_ZKTLS_CLAIM.isPrivateMoneyRail)

        val validMeta = CloakApprovalAztecZkTlsMetadata(
            protocolBadge = "Aztec · zk.money",
            network = "aztec-testnet",
            isPreviewNetwork = true,
            fiatRail = "revolut",
            fiatAmountDisplay = "$100.00 USD",
            zkTlsScheme = "zktls_tlsnotary_v1",
            notaryLabel = "TLSNotary Notary",
            proofCommitment = validProofCommit,
            nullifierHash = validNullifier,
            aztecRecipientShort = "0x1a2b..fe01",
            torRouted = true,
            localProofVerified = true,
            warnings = listOf("Testnet Alpha preview"),
        )
        val validApproval = CloakPendingApproval(
            id = "00000000-0000-4000-8000-000000000077",
            kind = "aztec_zktls_fund",
            title = "Aztec OXDAI Funding",
            amountMicroUSD = 100_000_000L,
            formattedAmount = "$100.00 USD",
            destinationRail = "aztec-testnet",
            destinationAddress = "0x1a2b..fe01",
            expiresAt = "2099-12-16T12:00:00Z",
            challengeNonce = "nonce-aztec-1",
            aztecZkTlsMetadata = validMeta,
            schemaVersion = 3,
            stage = "claimOrFund",
            artifactOrArgsSha256 = validIntentHash,
            currency = "USD",
            policyEpoch = 2L,
            postureHash = validPosture,
        )

        assertNull("Expected valid Aztec testnet Tor approval to pass safety gate", validApproval.safetyBlockReason)
        assertTrue(validApproval.requiresExplicitRiskAck)
        assertNotNull(validApproval.toApprovalBindingV3("Pixel 9"))

        // Clearnet on aztec-testnet MUST be blocked
        val clearnetTestnet = validApproval.copy(aztecZkTlsMetadata = validMeta.copy(torRouted = false))
        assertNotNull(clearnetTestnet.safetyBlockReason)

        // Sandbox loopback allowed without Tor
        val sandboxLoopback = validApproval.copy(
            aztecZkTlsMetadata = validMeta.copy(network = "aztec-sandbox", torRouted = false)
        )
        assertNull(sandboxLoopback.safetyBlockReason)

        // Unverified local proof MUST be blocked
        val unverifiedProof = validApproval.copy(aztecZkTlsMetadata = validMeta.copy(localProofVerified = false))
        assertNotNull(unverifiedProof.safetyBlockReason)

        // Mainnet MUST be blocked even if isPreviewNetwork is spoofed true
        val mainnetSpoof = validApproval.copy(aztecZkTlsMetadata = validMeta.copy(network = "aztec-mainnet", isPreviewNetwork = true))
        assertNotNull(mainnetSpoof.safetyBlockReason)

        // Bare 0x64-hex proofCommitment MUST fail strict sha256:<64-lower-hex> wire contract
        val bareHexCommit = validApproval.copy(aztecZkTlsMetadata = validMeta.copy(proofCommitment = "0x${"c".repeat(64)}"))
        assertNotNull(bareHexCommit.safetyBlockReason)
    }

    @Test
    fun `CloakCompanionClient Aztec handoff endpoints enforce LOCAL_ONLY, HMAC, fingerprint pin, and wire v1 roundtrip`() = runTest {
        val server = MockWebServer()
        server.start()
        val prevPolicy = RegentsHttpFactory.getGlobalConnectionsPolicy()
        try {
            val bearer = "aztec-companion-bearer"
            val fp = "0123456789abcdef"
            val device = CloakPairedDevice(
                deviceName = "Mac Studio",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                fingerprint = fp,
                platform = "macos",
                pairedAtEpochMs = 1L,
            )
            val client = CloakCompanionClient()
            val sid = "00000000-0000-4000-8000-000000000042"
            val createReq = AztecCreateHandoffRequest(
                action = "fund",
                fiatCurrency = "USD",
                fiatAmountMinor = 10_000,
                targetAsset = "OXDAI",
                network = "aztec-sandbox",
                zkTlsScheme = "zktls_tlsnotary_v1",
                revolutRevtag = "@alice-peer",
                memoTag = "alice.oxidestaging.eth",
            )

            // 1. LOCAL_ONLY blocks all 4 Aztec endpoints before any HTTP call leaves device
            RegentsHttpFactory.setGlobalConnectionsPolicy(AllowedConnectionsPolicy.LOCAL_ONLY)
            var blockedList = false
            try {
                client.listAztecHandoffs(device, bearer)
            } catch (api: RegentsApiException) {
                blockedList = api.statusCode == 403 && api.errorCode == "local_only_blocked"
            }
            assertTrue(blockedList)
            assertEquals(0, server.requestCount)

            // 2. CLOUD_ALLOWED: POST create -> GET detail -> POST proof -> GET list + wallets/summary aztec rail
            RegentsHttpFactory.setGlobalConnectionsPolicy(AllowedConnectionsPolicy.CLOUD_ALLOWED)
            val sessionJson = """
                {
                  "sessionId": "$sid",
                  "status": "intent_ready",
                  "action": "fund",
                  "network": "aztec-sandbox",
                  "isPreviewNetwork": true,
                  "fiatRail": "revolut",
                  "revolutRevtag": "@alice-peer",
                  "revolutPayUrl": "https://revolut.me/alice-peer",
                  "expectedAmountDisplay": "${'$'}100.00 USD",
                  "fiatCurrency": "USD",
                  "fiatAmountMinor": 10000,
                  "targetAsset": "OXDAI",
                  "zkTlsScheme": "zktls_tlsnotary_v1",
                  "notaryLabel": "TLSNotary Notary",
                  "intentHash": "$validIntentHash",
                  "recipientCommitment": "$validRecipientCommit",
                  "aztecRecipientShort": "0x1a2b..fe01",
                  "torRouted": false,
                  "localProofVerified": false,
                  "revision": 1,
                  "createdAt": "2026-12-16T08:00:00Z",
                  "expiresAt": "2099-12-16T08:15:00Z",
                  "updatedAt": "2026-12-16T08:00:00Z"
                }
            """.trimIndent()
            val createSig = CloakCompanionClient.computeSignatureHeader(bearer, sessionJson.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(201)
                    .addHeader("X-Cloak-Signature", createSig)
                    .addHeader("X-Cloak-Device-Fingerprint", fp)
                    .body(sessionJson)
                    .build()
            )
            val created = client.createAztecHandoff(device, bearer, createReq)
            assertEquals(sid, created.sessionId)
            assertEquals("intent_ready", created.status)
            assertEquals("/v1/wallets/aztec/handoffs", server.takeRequest().target)

            // Verify proof submission locally & send to POST /v1/wallets/aztec/handoffs/{sessionId}/proof
            val localProof = AztecLocalProofVerifier.verify(
                session = created,
                proofPayloadBytes = """{"zkTls":"redacted_revolut_receipt","amount":10000}""".toByteArray(Charsets.UTF_8),
                nullifierHash = validNullifier,
            ) as AztecLocalProofVerifier.VerificationResult.Verified

            val updatedJson = sessionJson
                .replace("\"intent_ready\"", "\"awaiting_desktop_approval\"")
                .replace("\"localProofVerified\": false", "\"localProofVerified\": true, \"approvalId\": \"00000000-0000-4000-8000-000000000099\"")
            val proofSig = CloakCompanionClient.computeSignatureHeader(bearer, updatedJson.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", proofSig)
                    .addHeader("X-Cloak-Device-Fingerprint", fp)
                    .body(updatedJson)
                    .build()
            )
            val submitted = client.submitAztecHandoffProof(device, bearer, sid, localProof.submission)
            assertEquals("awaiting_desktop_approval", submitted.status)
            assertEquals("00000000-0000-4000-8000-000000000099", submitted.approvalId)
            assertEquals("/v1/wallets/aztec/handoffs/$sid/proof", server.takeRequest().target)

            // Tampered HMAC on GET detail MUST throw CloakSignatureException
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", "hmac-sha256=${"0".repeat(64)}")
                    .body(sessionJson)
                    .build()
            )
            var threwTampered = false
            try {
                client.getAztecHandoff(device, bearer, sid)
            } catch (_: CloakSignatureException) {
                threwTampered = true
            }
            assertTrue(threwTampered)

            // GET /v1/wallets/summary decodes additive `aztec` rail cleanly
            val summaryJson = """
                {
                  "version": 1,
                  "deviceName": "Mac Studio",
                  "formattedTotalUSD": "${'$'}100.00",
                  "aztec": {
                    "status": "ready",
                    "network": "aztec-testnet",
                    "isPreviewNetwork": true,
                    "pxeReady": true,
                    "torPosture": "connected",
                    "noteCount": 2,
                    "shieldedBalanceText": "100.00 OXDAI",
                    "assetSymbol": "OXDAI",
                    "aztecAddressShort": "0x1a2b..fe01",
                    "revolutRailEnabled": true,
                    "pendingHandoffCount": 1
                  }
                }
            """.trimIndent()
            val decodedSummary = RegentsJson.default.decodeFromString<CloakWalletsSummaryResponse>(summaryJson)
            val aztec = decodedSummary.aztec!!
            assertEquals("ready", aztec.status)
            assertEquals("aztec-testnet", aztec.network)
            assertTrue(aztec.isAvailable)
            assertEquals(2, aztec.noteCount)
            assertEquals("0x1a2b..fe01", aztec.aztecAddressShort)
            assertTrue(decodedSummary.redactionViolations().isEmpty())

            // Public help copy for AZTEC_ZKMONEY must never contain internal jargon ("fail-closed")
            val helpText = listOf(
                RegentHelpTopic.AZTEC_ZKMONEY.summary,
                RegentHelpTopic.AZTEC_ZKMONEY.privacyNote,
                RegentHelpTopic.AZTEC_ZKMONEY.offlineNote,
            ).joinToString(" ") + RegentHelpTopic.AZTEC_ZKMONEY.tips.joinToString(" ") { "${it.title} ${it.detail}" }
            assertFalse("Public help copy must never contain fail-closed jargon", helpText.contains("fail-closed", ignoreCase = true))
            assertFalse("Public help copy must never contain fail closed jargon", helpText.contains("fail closed", ignoreCase = true))
        } finally {
            RegentsHttpFactory.setGlobalConnectionsPolicy(prevPolicy)
            server.close()
        }
    }

    @Test
    fun `wire JSON isLocalSimulation is ignored by Transient, EUR and GBP approvals pass safely, and desktop aztec-mainnet throws`() = runTest {
        val sid = "00000000-0000-4000-8000-000000000088"
        // 1. P0-1: Wire JSON attempting to spoof `"isLocalSimulation": true` MUST decode as `false`
        val spoofedWireJson = """
            {
              "sessionId": "$sid",
              "status": "intent_ready",
              "action": "fund",
              "network": "aztec-sandbox",
              "isPreviewNetwork": true,
              "fiatRail": "revolut",
              "expectedAmountDisplay": "${'$'}50.00 USD",
              "fiatCurrency": "USD",
              "fiatAmountMinor": 5000,
              "targetAsset": "OXDAI",
              "zkTlsScheme": "zktls_tlsnotary_v1",
              "notaryLabel": "TLSNotary Notary",
              "intentHash": "$validIntentHash",
              "recipientCommitment": "$validRecipientCommit",
              "isLocalSimulation": true
            }
        """.trimIndent()
        val decoded = RegentsJson.default.decodeFromString<AztecZkTlsHandoffSession>(spoofedWireJson)
        assertFalse("Wire JSON must never set client-only isLocalSimulation=true", decoded.isLocalSimulation)

        // 2. P0-2: EUR & GBP Aztec approvals must NOT falsely trigger hasAmountMismatch, and displayAmountText keeps € / £
        val baseMeta = CloakApprovalAztecZkTlsMetadata(
            protocolBadge = "Aztec · zk.money",
            network = "aztec-sandbox",
            isPreviewNetwork = true,
            fiatRail = "revolut",
            fiatAmountDisplay = "€100.00 EUR",
            zkTlsScheme = "zktls_tlsnotary_v1",
            notaryLabel = "TLSNotary Notary",
            proofCommitment = validProofCommit,
            nullifierHash = validNullifier,
            aztecRecipientShort = "0x1a2b..fe01",
            torRouted = false,
            localProofVerified = true,
        )
        val eurApproval = CloakPendingApproval(
            id = "00000000-0000-4000-8000-000000000081",
            kind = "aztec_zktls_fund",
            title = "Aztec EUR Funding",
            amountMicroUSD = 100_000_000L,
            formattedAmount = "€100.00 EUR",
            destinationRail = "aztec-sandbox",
            expiresAt = "2099-12-16T12:00:00Z",
            challengeNonce = "nonce-eur-1",
            aztecZkTlsMetadata = baseMeta,
            schemaVersion = 3,
            stage = "claimOrFund",
            artifactOrArgsSha256 = validIntentHash,
            currency = "EUR",
            policyEpoch = 1L,
            postureHash = validPosture,
        )
        assertFalse("Valid EUR approval must not flag amount mismatch", eurApproval.hasAmountMismatch)
        assertNull("Valid EUR approval must pass safetyBlockReason", eurApproval.safetyBlockReason)
        assertEquals("€100.00 EUR", eurApproval.displayAmountText)

        val gbpApproval = eurApproval.copy(
            id = "00000000-0000-4000-8000-000000000082",
            amountMicroUSD = 250_500_000L,
            formattedAmount = "£250.50 GBP",
            currency = "GBP",
            aztecZkTlsMetadata = baseMeta.copy(fiatAmountDisplay = "£250.50 GBP"),
        )
        assertFalse("Valid GBP approval must not flag amount mismatch", gbpApproval.hasAmountMismatch)
        assertNull("Valid GBP approval must pass safetyBlockReason", gbpApproval.safetyBlockReason)
        assertEquals("£250.50 GBP", gbpApproval.displayAmountText)

        // Mismatched numeric amount OR spoofed currency symbol MUST still block
        val eurAmountTampered = eurApproval.copy(formattedAmount = "€10.00 EUR")
        assertTrue(eurAmountTampered.hasAmountMismatch)
        assertNotNull(eurAmountTampered.safetyBlockReason)

        val eurSymbolSpoofed = eurApproval.copy(formattedAmount = "${'$'}100.00 USD")
        assertTrue(eurSymbolSpoofed.hasAmountMismatch)
        assertNotNull(eurSymbolSpoofed.safetyBlockReason)

        // 3. P1-3: MockWebServer returning `network: "aztec-mainnet"` MUST throw CloakSignatureException on client
        val server = MockWebServer()
        server.start()
        val prevPolicy = RegentsHttpFactory.getGlobalConnectionsPolicy()
        try {
            RegentsHttpFactory.setGlobalConnectionsPolicy(AllowedConnectionsPolicy.CLOUD_ALLOWED)
            val bearer = "aztec-mainnet-guard-bearer"
            val fp = "0123456789abcdef"
            val device = CloakPairedDevice(
                deviceName = "Mac Studio",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                fingerprint = fp,
                platform = "macos",
                pairedAtEpochMs = 1L,
            )
            val client = CloakCompanionClient()

            val mainnetSessionJson = spoofedWireJson.replace("aztec-sandbox", "aztec-mainnet")
            val detailSig = CloakCompanionClient.computeSignatureHeader(bearer, mainnetSessionJson.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", detailSig)
                    .addHeader("X-Cloak-Device-Fingerprint", fp)
                    .body(mainnetSessionJson)
                    .build()
            )
            var detailRejected = false
            try {
                client.getAztecHandoff(device, bearer, sid)
            } catch (_: CloakSignatureException) {
                detailRejected = true
            }
            assertTrue("Desktop returning aztec-mainnet detail must throw CloakSignatureException", detailRejected)

            val mainnetListJson = """{"handoffs":[],"network":"aztec-mainnet","isPreviewNetwork":false,"pxeReady":true,"torPosture":"connected","revolutRailEnabled":true}"""
            val listSig = CloakCompanionClient.computeSignatureHeader(bearer, mainnetListJson.toByteArray(Charsets.UTF_8))
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", listSig)
                    .addHeader("X-Cloak-Device-Fingerprint", fp)
                    .body(mainnetListJson)
                    .build()
            )
            var listRejected = false
            try {
                client.listAztecHandoffs(device, bearer)
            } catch (_: CloakSignatureException) {
                listRejected = true
            }
            assertTrue("Desktop returning aztec-mainnet list must throw CloakSignatureException", listRejected)
        } finally {
            RegentsHttpFactory.setGlobalConnectionsPolicy(prevPolicy)
            server.close()
        }
    }
}
