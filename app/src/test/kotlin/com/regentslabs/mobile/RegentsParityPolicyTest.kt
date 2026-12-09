package com.regentslabs.mobile

import com.regentslabs.mobile.core.model.ActiveGuarantee
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyState
import com.regentslabs.mobile.core.model.RegentsMachineDirectory
import com.regentslabs.mobile.core.model.SystemPromptPreset
import com.regentslabs.mobile.core.model.UnifiedInboxItem
import com.regentslabs.mobile.core.network.ParallelRangePlanner
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.data.auth.PrivyAuthManager
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.RegentsUiState
import com.regentslabs.mobile.viewmodel.stores.ChatStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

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

    @Test
    fun `cloud tool loop output redacts PII and withholds secrets via PrivacyShieldPolicy`() {
        val map = RedactionMap()
        val rawToolOut = "Smart account 0x1111111111111111111111111111111111111111 owned by alice@regents.sh (Project Falcon)"
        val redacted = ChatStore.redactCloudToolOutput(
            rawOutput = rawToolOut,
            redactionMap = map,
            shieldEnabled = true,
            customEntities = listOf("Project Falcon"),
        )
        assertFalse(redacted.contains("0x1111111111111111111111111111111111111111"))
        assertFalse(redacted.contains("alice@regents.sh"))
        assertFalse(redacted.contains("Project Falcon"))
        assertTrue(redacted.contains("[ETH_1]"))
        assertTrue(redacted.contains("[EMAIL_1]"))
        assertTrue(redacted.contains("[ENTITY_1]"))

        val leakedSecret = "Found key " + listOf("sk-ant-", "1234567890abcdef1234567890").joinToString("")
        val withheld = ChatStore.redactCloudToolOutput(
            rawOutput = leakedSecret,
            redactionMap = map,
            shieldEnabled = true,
            customEntities = emptyList(),
        )
        assertTrue(withheld.contains("withheld"))
        assertFalse(withheld.contains("sk-ant-"))
    }

    @Test
    fun `LiteRT-LM hardware RAM and thermal gates fail closed on unsafe devices`() {
        val gemma4b = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_DEFAULT_ID }
        val healthy = DeviceTelemetrySnapshot(
            totalRamGb = 12.0,
            availableRamGb = 4.5,
            isLowMemory = false,
            meetsLocalModelRamGate = true,
            thermalLabel = "Nominal",
            thermalSevere = false,
            deviceLabel = "Pixel 9 Pro",
        )
        assertNull(OnDeviceInferenceEngine.checkLoadGate(gemma4b, healthy))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4b, healthy.copy(thermalSevere = true, thermalLabel = "Severe")))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4b, healthy.copy(isLowMemory = true)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4b, healthy.copy(totalRamGb = 6.0, meetsLocalModelRamGate = false)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4b, healthy.copy(availableRamGb = 1.1)))
    }

    @Test
    fun `LiteRT-LM SHA-256 validator enforces pinned checksums and blocks unverified by default`() {
        val validHash = "a".repeat(64)
        assertEquals(validHash, OnDeviceInferenceEngine.validateExpectedSha256(validHash.uppercase(), false, "m1"))

        var threwMalformed = false
        try {
            OnDeviceInferenceEngine.validateExpectedSha256("not-a-valid-sha", true, "m1")
        } catch (_: IOException) {
            threwMalformed = true
        }
        assertTrue(threwMalformed)

        var threwUnverified = false
        try {
            OnDeviceInferenceEngine.validateExpectedSha256(null, allowUnverifiedChecksum = false, "m1")
        } catch (_: IOException) {
            threwUnverified = true
        }
        assertTrue(threwUnverified)
        assertNull(OnDeviceInferenceEngine.validateExpectedSha256(null, allowUnverifiedChecksum = true, "m1"))
    }

    @Test
    fun `Privy eth_sendTransaction serializer escapes fields safely without raw string interpolation`() {
        val encoded = PrivyAuthManager.encodeEthSendTransactionParams(
            from = "0x1111111111111111111111111111111111111111",
            to = "0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913",
            valueHex = "0x0",
            data = "0x\"injected\":true",
            chainId = 8453L,
        )
        assertTrue(encoded.contains("\"chainId\":\"0x2105\""))
        assertTrue(encoded.contains("\\\"injected\\\""))
    }

    @Test
    fun `hybrid cascade respects LiteRT-LM load gate and LOCAL_ONLY zero-cloud invariant`() {
        val gemma4b = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_DEFAULT_ID }
        val overheated = DeviceTelemetrySnapshot(
            totalRamGb = 12.0,
            availableRamGb = 5.0,
            isLowMemory = false,
            meetsLocalModelRamGate = true,
            thermalLabel = "Severe",
            thermalSevere = true,
            deviceLabel = "Pixel 9 Pro",
        )
        val loadGateClear = OnDeviceInferenceEngine.checkLoadGate(gemma4b, overheated) == null
        assertFalse(loadGateClear)

        // Under CLOUD_ALLOWED, when thermal gate blocks LiteRT-LM, cascade prefers Desktop SSE then escalates to shielded cloud
        val cloudAllowedPlan = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.ON_DEVICE,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = true,
                onDeviceLoadGateClear = loadGateClear,
                veniceConfigured = true,
                allowCloudEscalation = true,
            )
        )
        assertEquals(
            listOf(
                HybridRouteTier.CLOAK_MESH_LAN,
                HybridRouteTier.CLOAK_MESH_TAILSCALE,
                HybridRouteTier.CLOUD_SHIELDED,
                HybridRouteTier.ON_DEVICE_LITERT,
            ),
            cloudAllowedPlan.steps,
        )

        // Under LOCAL_ONLY, thermal gate still never leaks to Tailscale or Cloud
        val localOnlyPlan = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.ON_DEVICE,
                policy = AllowedConnectionsPolicy.LOCAL_ONLY,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = true,
                onDeviceLoadGateClear = loadGateClear,
                veniceConfigured = true,
                allowCloudEscalation = true,
            )
        )
        assertEquals(
            listOf(HybridRouteTier.CLOAK_MESH_LAN, HybridRouteTier.ON_DEVICE_LITERT),
            localOnlyPlan.steps,
        )

        // Sanity check 64 MiB parallel threshold & remote CloakMeshModel descriptor mapping
        assertEquals(64L * 1024L * 1024L, ParallelRangePlanner.DEFAULT_MIN_PARALLEL_BYTES)
        val meshDesc = CloakMeshModel(id = "qwen3-32b", name = "Qwen 3 32B", quant = "Q4_K_M", loaded = true).toModelDescriptor()
        assertEquals(InferenceRoute.CLOAK_DESKTOP, meshDesc.route)
    }

    @Test
    fun `multi-desktop preferences resolve active device and scoped bearer keys cleanly`() {
        val mac = CloakPairedDevice(
            deviceId = "mac-1",
            deviceName = "Mac Studio",
            endpointUrl = "http://192.168.1.10:17654",
            platform = "macos",
            pairedAtEpochMs = 1L,
        )
        val linux = CloakPairedDevice(
            deviceId = "linux-2",
            deviceName = "GPU Rig",
            endpointUrl = "http://192.168.1.20:17654",
            platform = "linux",
            pairedAtEpochMs = 2L,
        )
        val prefs = RegentsPreferences(
            pairedCloakDevices = listOf(mac, linux),
            activeCloakDeviceId = "linux-2",
        )
        assertEquals("linux-2", prefs.pairedCloakDevice?.deviceId)
        assertEquals("mac-1", prefs.copy(activeCloakDeviceId = "missing").pairedCloakDevice?.deviceId)
        assertEquals("cloak_bearer_token_mac-1", SecureVaultStore.cloakBearerTokenKey("mac-1"))
        assertEquals("cloak_bearer_token_linux-2", SecureVaultStore.cloakBearerTokenKey("linux-2"))
    }

    @Test
    fun `unified inbox deduplicates local requests and reflects desktop keyboard presence`() {
        val state = RegentsUiState(
            paymentRequests = listOf(
                PaymentRequestRecord(id = "pay_1", agentName = "Hermes", amount = "5.00", status = "waiting"),
            ),
            cloakApprovals = listOf(
                CloakPendingApproval(id = "app_1", kind = "secret_tripwire", title = "Tripwire", challengeNonce = "n1"),
            ),
            unifiedInbox = listOf(
                // Duplicate of local payment request -> must not double-count
                UnifiedInboxItem(id = "inb_dup_pay", kind = "siwa_payment_request", externalId = "pay_1", title = "Dup Pay", status = "pending"),
                // Duplicate of local LAN approval -> must not double-count
                UnifiedInboxItem(id = "inb_dup_app", kind = "cloak_approval", externalId = "app_1", title = "Dup App", status = "pending"),
                // Distinct routine item -> included & counted
                UnifiedInboxItem(id = "inb_routine_1", kind = "techtree_routine", title = "Eval Complete", summary = "All tests passed", status = "pending"),
            ),
            cloakControlStatus = CloakRemoteControlStatus(activeAtKeyboard = false),
            machineDirectory = RegentsMachineDirectory(desktopActiveAtKeyboard = false),
            inboxDesktopActiveAtKeyboard = false,
        )

        assertEquals(1, state.dedupedUnifiedInbox.size)
        assertEquals("inb_routine_1", state.dedupedUnifiedInbox.first().id)
        assertEquals(3, state.pendingApprovalsCount)
        assertFalse(state.isDesktopActiveAtKeyboard)

        assertTrue(state.copy(inboxDesktopActiveAtKeyboard = true).isDesktopActiveAtKeyboard)
        assertTrue(state.copy(cloakControlStatus = CloakRemoteControlStatus(activeAtKeyboard = true)).isDesktopActiveAtKeyboard)
        assertTrue(state.copy(machineDirectory = RegentsMachineDirectory(desktopActiveAtKeyboard = true)).isDesktopActiveAtKeyboard)
    }
}
