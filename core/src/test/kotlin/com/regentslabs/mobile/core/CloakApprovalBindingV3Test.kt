package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.CloakApprovalBindingV3
import com.regentslabs.mobile.core.model.CloakMinimalPushWakeupPayload
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.network.RegentsJson
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class CloakApprovalBindingV3Test {
    @Test
    fun canonicalJcsMatchesSharedCrossLanguageVectorAndVerifiesP256() {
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
}
