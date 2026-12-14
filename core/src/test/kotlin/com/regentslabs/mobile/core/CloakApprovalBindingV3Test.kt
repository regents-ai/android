package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.CloakApprovalAgentHomeMetadata
import com.regentslabs.mobile.core.model.CloakApprovalBindingV3
import com.regentslabs.mobile.core.model.CloakApprovalClearSignField
import com.regentslabs.mobile.core.model.CloakApprovalClearSignMetadata
import com.regentslabs.mobile.core.model.CloakMinimalPushWakeupPayload
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.CloakRemoteApprovalKind
import com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.CloakSignatureException
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.core.network.RegentsJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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

class CloakApprovalBindingV3Test {
    @Test
    fun canonicalJcsMatchesSharedCrossLanguageVectorAndVerifiesP256() {
        assertEquals("p256-der-base64:", CloakRemoteApprovalDecisionRequest.APPROVAL_SIGNATURE_PREFIX)

        val binding = CloakApprovalBindingV3(
            schemaVersion = 3,
            approvalId = "00000000-0000-4000-8000-000000000001",
            operationKind = "tm.claim",
            stage = "claimOrFund",
            destination = "base:0x1111111111111111111111111111111111111111",
            artifactOrArgsSha256 = "sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            maxCostMicroUsd = 2_500_000L,
            currency = "USDC",
            expiresAtRfc3339 = "2026-12-14T12:00:00Z",
            policyEpoch = 7L,
            postureHash = "sha256:1111111111111111111111111111111111111111111111111111111111111111",
            challengeNonce = "nonce-fixed-01",
            approvingPrincipalId = "00000000-0000-4000-8000-0000000000aa",
            approvingDeviceId = "iphone-se-01",
        )
        assertEquals(
            "sha256:4edd8703876f50b83b65d36c347744eadb615c9fb54486a8558c36e889b4ad8c",
            binding.canonicalSha256(),
        )

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val payload = CloakRemoteApprovalDecisionRequest.canonicalSigningPayloadV3(binding, "approved")
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(kp.private)
        signer.update(payload)
        val sigHeader = CloakRemoteApprovalDecisionRequest.APPROVAL_SIGNATURE_PREFIX +
            Base64.getEncoder().encodeToString(signer.sign())
        assertTrue(sigHeader.startsWith("p256-der-base64:"))

        assertTrue(
            CloakRemoteApprovalDecisionRequest.verifyEcdsaP256BindingV3Signature(
                sigHeader,
                binding,
                "approved",
                kp.public,
            ),
        )
        // ClaimOrFund signature MUST NOT verify for FinalPublish or drifted PolicyEpoch.
        assertFalse(
            CloakRemoteApprovalDecisionRequest.verifyEcdsaP256BindingV3Signature(
                sigHeader,
                binding.copy(stage = "finalPublish"),
                "approved",
                kp.public,
            ),
        )
        assertFalse(
            CloakRemoteApprovalDecisionRequest.verifyEcdsaP256BindingV3Signature(
                sigHeader,
                binding.copy(policyEpoch = 8L),
                "approved",
                kp.public,
            ),
        )
    }

    @Test
    fun minimalPushWakeupExcludesSensitiveMetadata() {
        val wakeup = CloakMinimalPushWakeupPayload(
            deviceFingerprint = "0123456789abcdef",
            proposalId = "00000000-0000-4000-8000-000000000001",
        )
        val encoded = RegentsJson.default.encodeToString(wakeup)
        assertTrue(encoded.contains("\"proposalId\""))
        assertFalse(encoded.contains("amount"))
        assertFalse(encoded.contains("destination"))
        assertFalse(encoded.contains("prompt"))
    }

    @Test
    fun pairDeviceOmitsUnknownPublicKeyAlgorithmFieldForGoDisallowUnknownFields() = runTest {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val spkiB64 = Base64.getEncoder().encodeToString(kpg.generateKeyPair().public.encoded)

        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse.Builder().code(202).body("""{"status":"pending"}""").build())
            server.enqueue(MockResponse.Builder().code(202).body("""{"status":"pending"}""").build())

            val client = CloakCompanionClient()
            val endpoint = server.url("/").toString().trimEnd('/')
            val res = client.pairDevice(
                endpointUrl = endpoint,
                tailscaleUrl = null,
                inviteToken = "invite-token-123",
                mobileDeviceName = "Google Pixel 9",
                devicePublicKeySpkiB64 = spkiB64,
            )
            assertFalse(res.device.confirmed)

            val pairReq = server.takeRequest()
            val bodyJson = pairReq.body!!.utf8()
            val obj = RegentsJson.default.parseToJsonElement(bodyJson).jsonObject
            assertEquals(setOf("name", "token", "publicKey"), obj.keys)
            assertFalse(bodyJson.contains("publicKeyAlgorithm"))
        } finally {
            server.close()
        }
    }

    @Test
    fun pendingApprovalsAllowsUnsignedDesktopReplyWhileFailingClosedOnTamperedHmacAndSignedFetch() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val client = CloakCompanionClient()
            val bearer = "companion-bearer-token-p0-2"
            val device = CloakPairedDevice(
                deviceName = "Mac Studio",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                pairedAtEpochMs = 1L,
            )
            val pendingBody = """
                {
                  "approvals": [
                    {
                      "id": "00000000-0000-4000-8000-000000000001",
                      "kind": "taskmarket_action",
                      "title": "Claim Taskmarket Bounty",
                      "summary": "Lock 2.50 USDC claim bond",
                      "amountMicroUSD": 2500000,
                      "formattedAmount": "$2.50 USDC",
                      "sourceRail": "taskmarket",
                      "destinationRail": "base",
                      "destinationAddress": "0x1111111111111111111111111111111111111111",
                      "status": "pending",
                      "expiresAt": "2099-12-14T12:00:00Z",
                      "challengeNonce": "nonce-fixed-01",
                      "schemaVersion": 3,
                      "stage": "claimOrFund",
                      "artifactOrArgsSha256": "sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                      "currency": "USDC",
                      "policyEpoch": 7,
                      "postureHash": "sha256:1111111111111111111111111111111111111111111111111111111111111111",
                      "approvingPrincipalId": "00000000-0000-4000-8000-0000000000aa"
                    }
                  ]
                }
            """.trimIndent()

            // 1. Unsigned 200 OK from Go `reply(...)` MUST succeed on GET /v1/approvals/pending.
            server.enqueue(MockResponse.Builder().code(200).body(pendingBody).build())
            val unsignedList = client.getPendingApprovals(device, bearer)
            assertEquals(1, unsignedList.size)
            assertEquals(CloakRemoteApprovalKind.TASKMARKET_ACTION, unsignedList.first().resolvedKind)
            assertNull(unsignedList.first().safetyBlockReason)

            // 2. Valid HMAC-signed GET /v1/approvals/pending MUST succeed.
            val validSig = CloakCompanionClient.computeSignatureHeader(bearer, pendingBody.toByteArray(Charsets.UTF_8))
            server.enqueue(MockResponse.Builder().code(200).addHeader("X-Cloak-Signature", validSig).body(pendingBody).build())
            assertEquals(1, client.getPendingApprovals(device, bearer).size)

            // 3. Forged X-Cloak-Signature on GET /v1/approvals/pending MUST fail closed.
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Cloak-Signature", "hmac-sha256=${"0".repeat(64)}")
                    .body(pendingBody)
                    .build()
            )
            var threwTampered = false
            try {
                client.getPendingApprovals(device, bearer)
            } catch (_: CloakSignatureException) {
                threwTampered = true
            }
            assertTrue("Tampered signature on /v1/approvals/pending must fail closed", threwTampered)

            // 4. Unsigned GET /v1/approvals/{id} MUST still fail closed (Desktop signs single-fetch via writeSignedJSON).
            val singleBody = RegentsJson.default.encodeToString(unsignedList.first())
            server.enqueue(MockResponse.Builder().code(200).body(singleBody).build())
            var threwUnsignedSingle = false
            try {
                client.fetchApproval(device, bearer, "00000000-0000-4000-8000-000000000001")
            } catch (_: CloakSignatureException) {
                threwUnsignedSingle = true
            }
            assertTrue("Unsigned /v1/approvals/{id} must still fail closed", threwUnsignedSingle)
        } finally {
            server.close()
        }
    }

    @Test
    fun approvalBindingV3DecisionWirePayloadOmitsPublicKeyUsesP256PrefixAndHandles409EpochDrift() = runTest {
        val approval = CloakPendingApproval(
            id = "00000000-0000-4000-8000-000000000001",
            kind = "taskmarket_action",
            title = "Claim Bounty",
            amountMicroUSD = 2_500_000L,
            formattedAmount = "$2.50 USDC",
            sourceRail = "taskmarket",
            destinationRail = "base",
            destinationAddress = "0x1111111111111111111111111111111111111111",
            expiresAt = "2099-12-14T12:00:00Z",
            challengeNonce = "nonce-fixed-01",
            schemaVersion = 3,
            stage = "claimOrFund",
            artifactOrArgsSha256 = "sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            currency = null, // defaults to "USD" matching Go handoff/companion.go:1049
            policyEpoch = 7L,
            postureHash = "sha256:1111111111111111111111111111111111111111111111111111111111111111",
            approvingPrincipalId = "00000000-0000-4000-8000-0000000000aa",
        )
        val binding = approval.toApprovalBindingV3("Google Pixel 9")
        assertNotNull(binding)
        assertEquals("base:0x1111111111111111111111111111111111111111", binding!!.destination)
        assertEquals("USD", binding.currency)
        assertEquals(7L, binding.policyEpoch)
        // Missing required v3 stage or invalid sha256 fails closed.
        assertNull(approval.copy(stage = "invalidStage").toApprovalBindingV3("Google Pixel 9"))
        assertNull(approval.copy(artifactOrArgsSha256 = "not-a-sha").toApprovalBindingV3("Google Pixel 9"))

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val sigBytes = Signature.getInstance("SHA256withECDSA").apply {
            initSign(kp.private)
            update(CloakRemoteApprovalDecisionRequest.canonicalSigningPayloadV3(binding, "approved"))
        }.sign()
        val sigHeader = CloakRemoteApprovalDecisionRequest.APPROVAL_SIGNATURE_PREFIX +
            Base64.getEncoder().encodeToString(sigBytes)

        val req = CloakRemoteApprovalDecisionRequest(
            decision = "approved",
            challengeNonce = approval.challengeNonce,
            biometricVerified = true,
            decidedByDevice = "Google Pixel 9",
            signature = sigHeader,
            signaturePayloadVersion = 3,
            approvingDeviceId = "Google Pixel 9",
            expectedPolicyEpoch = binding.policyEpoch,
        )

        val server = MockWebServer()
        server.start()
        try {
            val client = CloakCompanionClient()
            val device = CloakPairedDevice(
                deviceName = "Mac Studio",
                endpointUrl = server.url("/").toString().trimEnd('/'),
                pairedAtEpochMs = 1L,
            )

            // 1. 200 OK wire body MUST match Go approvalDecisionRequest (zero unknown "publicKey" key).
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body("""{"id":"00000000-0000-4000-8000-000000000001","status":"approved","biometricVerified":true,"deliveryState":"acknowledged","policyEpoch":7}""")
                    .build()
            )
            val okResp = client.submitApprovalDecision(device, "tok-v3", approval.id, req)
            assertEquals("approved", okResp.status)
            val sentBody = server.takeRequest().body!!.utf8()
            val sentObj = RegentsJson.default.parseToJsonElement(sentBody).jsonObject
            val goAllowedKeys = setOf(
                "decision", "challengeNonce", "biometricVerified", "decidedByDevice",
                "signature", "signaturePayloadVersion", "approvingDeviceId", "expectedPolicyEpoch", "note",
            )
            assertTrue("Unexpected keys in decision JSON: ${sentObj.keys - goAllowedKeys}", goAllowedKeys.containsAll(sentObj.keys))
            assertFalse(sentBody.contains("\"publicKey\""))
            assertTrue(sentBody.contains("\"signature\":\"p256-der-base64:"))
            assertEquals("3", sentObj["signaturePayloadVersion"].toString())
            assertEquals("7", sentObj["expectedPolicyEpoch"].toString())

            // 2. 409 policy_epoch_drift MUST be detected accurately with calm user copy.
            server.enqueue(MockResponse.Builder().code(409).body("policy_epoch_drift\n").build())
            var driftErr: Throwable? = null
            try {
                client.submitApprovalDecision(device, "tok-v3", approval.id, req)
            } catch (e: Throwable) {
                driftErr = e
            }
            assertNotNull(driftErr)
            assertTrue(CloakCompanionClient.isPolicyEpochDrift(driftErr!!))
            assertEquals(
                "Desktop security settings changed — refresh to review the latest request",
                CloakCompanionClient.POLICY_EPOCH_DRIFT_MESSAGE,
            )
            assertFalse(CloakCompanionClient.isPolicyEpochDrift(RegentsApiException(409, "conflict", body = "approval already finalized")))
        } finally {
            server.close()
        }
    }

    @Test
    fun trackedLockdownAndPairing401CopyDifferentiateExpiredQrVsDeclinedDevice() = runTest {
        val server = MockWebServer()
        server.start()
        val endpoint = server.url("/").toString().trimEnd('/')
        val bearer = "companion-lockdown-bearer"
        val device = CloakPairedDevice(
            deviceName = "Mac Studio",
            endpointUrl = endpoint,
            pairedAtEpochMs = 1L,
        )
        val client = CloakCompanionClient()
        try {
            // 1. Confirmed localOnly lockdown -> EXECUTED
            val lockedJson = """{"version":1,"platform":"macos","deviceName":"Mac Studio","securityProfile":"localOnly","appsPaused":true,"connectedAppCount":0,"earn":{"providers":[]},"updatedAt":"2026-12-14T12:00:00Z"}"""
            val lockedSig = CloakCompanionClient.computeSignatureHeader(bearer, lockedJson.toByteArray(Charsets.UTF_8))
            server.enqueue(MockResponse.Builder().code(200).addHeader("X-Cloak-Signature", lockedSig).body(lockedJson).build())
            val executed = client.lockDesktopToLocalOnlyTracked(device, bearer)
            assertEquals(CloakRemoteCommandDeliveryState.EXECUTED, executed.deliveryState)
            assertEquals(true, executed.status?.isLocalOnly)

            // 2. Desktop responded 200 OK without switching to localOnly -> ACKNOWLEDGED (never falsely EXECUTED)
            val unlockedJson = lockedJson.replace("localOnly", "privateCloud")
            val unlockedSig = CloakCompanionClient.computeSignatureHeader(bearer, unlockedJson.toByteArray(Charsets.UTF_8))
            server.enqueue(MockResponse.Builder().code(200).addHeader("X-Cloak-Signature", unlockedSig).body(unlockedJson).build())
            val unconfirmed = client.lockDesktopToLocalOnlyTracked(device, bearer)
            assertEquals(CloakRemoteCommandDeliveryState.ACKNOWLEDGED, unconfirmed.deliveryState)

            // 3. 401 invitation unavailable vs 401 device not paired
            val expiredQrErr = RegentsApiException(401, "Cloak companion error", body = "invitation unavailable\n")
            val revokedErr = RegentsApiException(401, "Cloak companion error", body = "device not paired\n")
            assertTrue(CloakCompanionClient.isInvitationUnavailable(expiredQrErr))
            assertFalse(CloakCompanionClient.isDeviceNotPaired(expiredQrErr))
            assertTrue(CloakCompanionClient.formatPairingError(expiredQrErr, "Mac Studio").contains("QR expired", ignoreCase = true))

            assertTrue(CloakCompanionClient.isDeviceNotPaired(revokedErr))
            assertFalse(CloakCompanionClient.isInvitationUnavailable(revokedErr))
            assertTrue(CloakCompanionClient.formatPairingError(revokedErr, "Mac Studio").contains("declined", ignoreCase = true))

            // Connectivity error detection for post-lockdown offline preservation
            assertTrue(CloakCompanionClient.isConnectivityFailure(IOException("Connection refused")))
            assertFalse(CloakCompanionClient.isConnectivityFailure(revokedErr))
            assertFalse(CloakCompanionClient.isConnectivityFailure(CloakSignatureException("bad hmac")))
        } finally {
            server.close()
        }

        // 4. Desktop unreachable after shutdown -> UNREACHABLE_PENDING_CONNECTIVITY
        val unreachable = client.lockDesktopToLocalOnlyTracked(device, bearer)
        assertEquals(CloakRemoteCommandDeliveryState.UNREACHABLE_PENDING_CONNECTIVITY, unreachable.deliveryState)
        assertNull(unreachable.status)
    }

    @Test
    fun newApprovalKindsAndClearSignMetadataDecodeAndValidateFailClosedV3BeforeBiometrics() {
        val expectedNewKinds = mapOf(
            "agent_home_proposal" to CloakRemoteApprovalKind.AGENT_HOME_PROPOSAL,
            "erc7730_clear_sign" to CloakRemoteApprovalKind.ERC7730_CLEAR_SIGN,
            "safe_exec_tx" to CloakRemoteApprovalKind.SAFE_EXEC_TX,
            "allowance_revoke" to CloakRemoteApprovalKind.ALLOWANCE_REVOKE,
            "arkhai_deal" to CloakRemoteApprovalKind.ARKHAI_DEAL,
            "secrets_broker_lease" to CloakRemoteApprovalKind.SECRETS_BROKER_LEASE,
            "secret_tripwire" to CloakRemoteApprovalKind.SECRET_TRIPWIRE,
        )
        expectedNewKinds.forEach { (wire, kind) ->
            assertEquals(kind, CloakRemoteApprovalKind.parse(wire))
        }
        assertTrue(CloakRemoteApprovalKind.ERC7730_CLEAR_SIGN.isClearSignWalletAction)
        assertTrue(CloakRemoteApprovalKind.SAFE_EXEC_TX.isClearSignWalletAction)
        assertTrue(CloakRemoteApprovalKind.ALLOWANCE_REVOKE.isClearSignWalletAction)
        assertFalse(CloakRemoteApprovalKind.AGENT_HOME_PROPOSAL.isClearSignWalletAction)

        val validSha = "sha256:${"a".repeat(64)}"
        val validPosture = "sha256:${"b".repeat(64)}"
        val baseV3 = CloakPendingApproval(
            id = "00000000-0000-4000-8000-000000000099",
            kind = "erc7730_clear_sign",
            title = "Approve Uniswap Router",
            amountMicroUSD = 1_000_000L,
            formattedAmount = "$1.00 USDC",
            destinationRail = "base",
            destinationAddress = "0x1111111111111111111111111111111111111111",
            expiresAt = "2099-12-14T12:00:00Z",
            challengeNonce = "nonce-clear-sign-1",
            clearSignMetadata = CloakApprovalClearSignMetadata(
                intentLabel = "Swap 1.00 USDC for ETH",
                protocolName = "Uniswap v4",
                contractAddress = "0x1111111111111111111111111111111111111111",
                chainId = 8453L,
                isUnlimitedApproval = true,
                warnings = listOf("Unlimited ERC-20 allowance requested"),
                fields = listOf(CloakApprovalClearSignField("Spender", "Uniswap Router")),
                clearSignGuardHash = validSha,
            ),
            agentHomeMetadata = CloakApprovalAgentHomeMetadata(
                packName = "ops-pack",
                proposingAgent = "planner",
                targetAgent = "executor",
                fileCount = 2,
            ),
            schemaVersion = 3,
            stage = "execute",
            artifactOrArgsSha256 = validSha,
            currency = "USDC",
            policyEpoch = 4L,
            postureHash = validPosture,
        )

        assertNull(baseV3.bindingV3ValidationError)
        assertNull(baseV3.safetyBlockReason)
        assertNotNull(baseV3.toApprovalBindingV3("Pixel 9"))
        assertTrue(baseV3.redactionViolations().isEmpty())
        assertTrue(baseV3.clearSignMetadata!!.requiresExplicitRiskAck)

        // Uppercase hex in sha256 digest MUST fail closed (RFC 8785 / Rust parity)
        val upperHex = baseV3.copy(artifactOrArgsSha256 = "sha256:${"A".repeat(64)}")
        assertNotNull(upperHex.bindingV3ValidationError)
        assertNotNull(upperHex.safetyBlockReason)
        assertNull(upperHex.toApprovalBindingV3("Pixel 9"))

        // Non-hex digest of length 71 MUST fail closed
        val nonHex = baseV3.copy(postureHash = "sha256:${"z".repeat(64)}")
        assertNotNull(nonHex.bindingV3ValidationError)
        assertNotNull(nonHex.safetyBlockReason)
        assertNull(nonHex.toApprovalBindingV3("Pixel 9"))

        // Invalid RFC 3339 expiresAt MUST fail closed
        val badExpiry = baseV3.copy(expiresAt = "tomorrow")
        assertNotNull(badExpiry.bindingV3ValidationError)
        assertNotNull(badExpiry.safetyBlockReason)
        assertNull(badExpiry.toApprovalBindingV3("Pixel 9"))

        // Missing policyEpoch MUST fail closed for v3
        val missingEpoch = baseV3.copy(policyEpoch = null)
        assertNotNull(missingEpoch.bindingV3ValidationError)
        assertNotNull(missingEpoch.safetyBlockReason)
        assertNull(missingEpoch.toApprovalBindingV3("Pixel 9"))

        // Missing stage MUST fail closed for v3
        val missingStage = baseV3.copy(stage = null)
        assertNotNull(missingStage.bindingV3ValidationError)
        assertNotNull(missingStage.safetyBlockReason)
        assertNull(missingStage.toApprovalBindingV3("Pixel 9"))

        // ClearSign metadata redaction guard catches leaked filesystem paths
        val leakedClearSign = CloakApprovalClearSignMetadata(
            intentLabel = "Load /Users/sean/secret.key",
        )
        assertTrue(leakedClearSign.redactionViolations().isNotEmpty())
    }
}
