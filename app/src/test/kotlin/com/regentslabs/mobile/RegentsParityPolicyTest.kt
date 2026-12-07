package com.regentslabs.mobile

import com.regentslabs.mobile.core.model.ActiveGuarantee
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyState
import com.regentslabs.mobile.core.model.SystemPromptPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegentsParityPolicyTest {

    @Test
    fun `4-subsystem universal privacy state preserves baseline across master toggles`() {
        val initial = RegentUniversalPrivacyState()
            .withSubsystem(RegentPrivacySubsystem.BALANCE_SHIELD, true)
        assertEquals(1, initial.activeCount)
        assertTrue(initial.hideBalances)
        assertEquals(AllowedConnectionsPolicy.CLOUD_ALLOWED, initial.allowedConnectionsPolicy)

        // Turning master ON activates all 4 shields and hard-blocks remote AI
        val masterOn = initial.withMasterEnabled(true)
        assertTrue(masterOn.isMasterEnabled)
        assertEquals(4, masterOn.activeCount)
        assertTrue(masterOn.hideBalances)
        assertTrue(masterOn.appSwitcherCurtain)
        assertTrue(masterOn.maskWidgets)
        assertTrue(masterOn.cloakLocalOnly)
        assertEquals(AllowedConnectionsPolicy.LOCAL_ONLY, masterOn.allowedConnectionsPolicy)

        // Turning master OFF restores the user's pre-master baseline (BALANCE_SHIELD = true only)
        val restored = masterOn.withMasterEnabled(false)
        assertFalse(restored.isMasterEnabled)
        assertEquals(1, restored.activeCount)
        assertTrue(restored.hideBalances)
        assertFalse(restored.appSwitcherCurtain)
        assertFalse(restored.maskWidgets)
        assertFalse(restored.cloakLocalOnly)
    }

    @Test
    fun `active guarantees reflect route, shield, review gate, and local memory posture`() {
        val veniceGuarantees = ActiveGuarantee.evaluate(
            route = InferenceRoute.VENICE_TEE,
            policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
            shieldEnabled = true,
            reviewBeforeCloudSend = true,
            hasLocalMemory = true,
            toolsEnabled = true,
        )
        assertTrue(veniceGuarantees.any { it.id == "venice-tee" && it.isStrong })
        assertTrue(veniceGuarantees.any { it.id == "privacy-shield" && it.isStrong })
        assertTrue(veniceGuarantees.any { it.id == "review-cloud" && it.isStrong })
        assertTrue(veniceGuarantees.any { it.id == "human-signed" && it.isStrong })
        // Local memory guarantee must NOT claim local memory is active on cloud routes
        assertFalse(veniceGuarantees.any { it.id == "local-mem" })

        val localGuarantees = ActiveGuarantee.evaluate(
            route = InferenceRoute.ON_DEVICE,
            policy = AllowedConnectionsPolicy.LOCAL_ONLY,
            shieldEnabled = true,
            reviewBeforeCloudSend = false,
            hasLocalMemory = true,
            toolsEnabled = true,
        )
        assertTrue(localGuarantees.any { it.id == "local-exec" && it.isStrong })
        assertTrue(localGuarantees.any { it.id == "local-mem" && it.isStrong })
        assertTrue(localGuarantees.any { it.id == "policy-local" && it.isStrong })
    }

    @Test
    fun `inference parameters clamp extremes and presets resolve safely`() {
        val clamped = InferenceParameters(
            temperature = 9.0,
            topP = -1.0,
            topK = -5,
            repetitionPenalty = 5.0,
            maxTokens = 999999,
            stopSequences = listOf("  END  ", ""),
        ).clamped()

        assertEquals(2.0, clamped.temperature, 0.0001)
        assertEquals(0.05, clamped.topP, 0.0001)
        assertEquals(0, clamped.topK)
        assertEquals(2.0, clamped.repetitionPenalty, 0.0001)
        assertEquals(8192, clamped.maxTokens)
        assertEquals(listOf("END"), clamped.stopSequences)

        assertTrue(InferenceParameters.DETERMINISTIC_CODE.usesGreedyFastPath)
        assertFalse(InferenceParameters.CREATIVE.usesGreedyFastPath)
        assertEquals("default", SystemPromptPreset.byId("nonexistent").id)
        assertEquals("Security Auditor", SystemPromptPreset.byId("security").name)
    }
}
