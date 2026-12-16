package com.regentslabs.mobile

import com.regentslabs.mobile.core.model.ActiveGuarantee
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.model.CloakDesktopHardwareFit
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakOpenFaceProvenance
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyState
import com.regentslabs.mobile.core.model.SystemPromptPreset
import com.regentslabs.mobile.core.network.ParallelRangePlanner
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.data.auth.PrivyAuthManager
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.NotificationPromptGuard
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.ui.components.formatCount
import com.regentslabs.mobile.ui.components.middleTruncateFileName
import com.regentslabs.mobile.ui.components.normalizeDisplayName
import com.regentslabs.mobile.ui.components.pluralize
import com.regentslabs.mobile.ui.features.chat.CloakMeshBadgeTone
import com.regentslabs.mobile.ui.features.chat.cloakMeshPillStateDescription
import com.regentslabs.mobile.ui.features.chat.formatCloakMeshMetadataLine
import com.regentslabs.mobile.ui.features.chat.resolveCloakMeshPrimaryBadge
import com.regentslabs.mobile.ui.features.help.ActiveHelpWindowCapture
import com.regentslabs.mobile.ui.features.wallet.parseMinorUnits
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
    fun `LiteRT-LM hardware RAM and thermal gates fail closed across per-model tiers`() {
        val qwen15b = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_BUDGET_ID }
        val nanbeige43 = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_NANBEIGE_ID }
        val gemma4E2b = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_DEFAULT_ID }
        val gemma4E4b = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_E4B_ID }
        val miniCpm5 = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_MINICPM5_ID }
        assertTrue(nanbeige43.isRecommended)
        assertTrue(nanbeige43.supportsThinking)

        val phone4Gb = DeviceTelemetrySnapshot(
            totalRamGb = 4.0,
            availableRamGb = 1.6,
            isLowMemory = false,
            meetsLocalModelRamGate = false,
            thermalLabel = "Nominal",
            thermalSevere = false,
            deviceLabel = "Budget Android",
        )
        val phone8Gb = phone4Gb.copy(totalRamGb = 8.0, availableRamGb = 2.6, meetsLocalModelRamGate = true, deviceLabel = "Pixel 9")
        val phone12Gb = phone8Gb.copy(totalRamGb = 12.0, availableRamGb = 4.5, deviceLabel = "Pixel 9 Pro")
        val phone16Gb = phone12Gb.copy(totalRamGb = 16.0, availableRamGb = 6.2, deviceLabel = "Pixel 10 Pro XL")

        // 4 GB phone: Qwen 1.5B allowed; Nanbeige 4.3 / Gemma 4 E2B / E4B / MiniCPM5 blocked
        assertNull(OnDeviceInferenceEngine.checkLoadGate(qwen15b, phone4Gb))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(nanbeige43, phone4Gb))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone4Gb))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E4b, phone4Gb))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(miniCpm5, phone4Gb))

        // 8 GB phone (typical usable RAM ~7.2 GB on 8 GB hardware -> M9): Qwen 1.5B + Nanbeige 4.3 + Gemma 4 E2B allowed; E4B + MiniCPM5 blocked
        val phone8GbRealUsable = phone8Gb.copy(totalRamGb = 7.2, availableRamGb = 2.4, meetsLocalModelRamGate = true)
        assertNull(OnDeviceInferenceEngine.checkLoadGate(qwen15b, phone8Gb))
        assertNull(OnDeviceInferenceEngine.checkLoadGate(nanbeige43, phone8Gb))
        assertNull(OnDeviceInferenceEngine.checkLoadGate(nanbeige43, phone8GbRealUsable))
        assertNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone8Gb))
        assertNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone8GbRealUsable))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E4b, phone8Gb))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(miniCpm5, phone8Gb))

        // 12 GB phone: up through Gemma 4 E4B allowed; MiniCPM5 15B-A2.5B blocked
        assertNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone12Gb))
        assertNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E4b, phone12Gb))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(miniCpm5, phone12Gb))

        // 16 GB flagship: all 4 curated models allowed, unless free RAM / thermal / low-memory fails
        assertNull(OnDeviceInferenceEngine.checkLoadGate(miniCpm5, phone16Gb))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(miniCpm5, phone16Gb.copy(availableRamGb = 4.2)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E4b, phone12Gb.copy(availableRamGb = 2.5)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone12Gb.copy(thermalSevere = true, thermalLabel = "Severe")))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone12Gb.copy(isLowMemory = true)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone12Gb.copy(totalRamGb = 6.0, meetsLocalModelRamGate = false)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma4E2b, phone12Gb.copy(availableRamGb = 1.1)))
    }

    @Test
    fun `all curated on-device LiteRT-LM models use pinned commits, verified SHA-256 hashes, and legacy migration`() {
        val localModels = DefaultModels.curatedModels.filter { it.route == InferenceRoute.ON_DEVICE }
        assertEquals(5, localModels.size)
        assertEquals(DefaultModels.ON_DEVICE_NANBEIGE_ID, localModels.first().id)
        assertTrue(localModels.first().isRecommended)
        localModels.forEach { model ->
            val url = requireNotNull(model.downloadUrl) { "Missing downloadUrl for ${model.id}" }
            assertTrue("Expected HTTPS HF URL for ${model.id}", url.startsWith("https://huggingface.co/"))
            assertFalse("Unpinned /resolve/main/ URL for ${model.id}", url.contains("/resolve/main/"))
            assertTrue("Expected .litertlm artifact for ${model.id}", url.endsWith(".litertlm"))
            assertNotNull("Expected pinned SHA-256 for ${model.id}", OnDeviceInferenceEngine.validateExpectedSha256(model.sha256, allowUnverifiedChecksum = false, modelId = model.id))
            assertTrue("Expected positive sizeBytes for ${model.id}", (model.sizeBytes ?: 0L) > 1_000_000_000L)
            assertTrue("Expected positive minRamGb for ${model.id}", (model.minRamGb ?: 0.0) >= 3.5)
            assertTrue("Expected positive minAvailableRamGb for ${model.id}", (model.minAvailableRamGb ?: 0.0) >= 1.2)
        }
        assertEquals(DefaultModels.ON_DEVICE_DEFAULT_ID, DefaultModels.normalizeModelId(DefaultModels.LEGACY_ON_DEVICE_DEFAULT_ID))
        assertEquals(DefaultModels.ON_DEVICE_DEFAULT_ID, DefaultModels.normalizeModelId(null))
        assertEquals(DefaultModels.ON_DEVICE_E4B_ID, DefaultModels.normalizeModelId(DefaultModels.ON_DEVICE_E4B_ID))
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
    fun `ActiveHelpWindowCapture never holds a strong Window reference`() {
        val refField = ActiveHelpWindowCapture::class.java.getDeclaredField("overrideWindowRef")
        assertEquals(java.lang.ref.WeakReference::class.java, refField.type)
        val strongWindowFields = ActiveHelpWindowCapture::class.java.declaredFields
            .filter { android.view.Window::class.java.isAssignableFrom(it.type) }
        assertTrue(
            "ActiveHelpWindowCapture must not retain a strong Window reference",
            strongWindowFields.isEmpty(),
        )
        ActiveHelpWindowCapture.setOverrideWindow(null)
        assertNull(ActiveHelpWindowCapture.consumeOverrideWindow())
    }

    @Test
    fun `break-ui formatting helpers preserve extensions, normalize whitespace, and pluralize`() {
        val v12 = middleTruncateFileName("Q3 Board Deck — FINAL (revised) v12 [approved by legal].pdf", 24)
        val v13 = middleTruncateFileName("Q3 Board Deck — FINAL (revised) v13 [approved by legal].pdf", 24)
        assertTrue(v12.endsWith(".pdf"))
        assertTrue(v13.endsWith(".pdf"))
        assertTrue(v12.length <= 24)
        assertTrue(v13.length <= 24)

        val shortV12 = middleTruncateFileName("Q3-report-final-v12.pdf", 18)
        val shortV13 = middleTruncateFileName("Q3-report-final-v13.pdf", 18)
        assertTrue(shortV12 != shortV13)
        assertTrue(shortV12.endsWith("v12.pdf"))
        assertTrue(shortV13.endsWith("v13.pdf"))

        assertEquals("dana lee", normalizeDisplayName("  dana   lee  "))
        assertEquals("1,284", formatCount(1_284))
        assertEquals("1 linked wallet", pluralize(1, "linked wallet"))
        assertEquals("2 linked wallets", pluralize(2, "linked wallet"))
        assertEquals("0 notes", pluralize(0, "note"))
        assertEquals("1 note", pluralize(1, "note"))
    }

    @Test
    fun `NotificationPromptGuard blocks double-taps and recovers across ON_RESUME, split-screen focus, and ceiling`() {
        val guard = NotificationPromptGuard()
        assertFalse(guard.isInFlight(1_000L))

        // 1. Double-tap blocked while in-flight, cleared on normal callback
        guard.beginLaunch(1_000L)
        assertTrue(guard.isInFlight(1_100L))
        guard.onPause()
        guard.onResultCallback()
        assertFalse(guard.isInFlight(1_200L))

        // 2. Missing ActivityResultCallback after ON_PAUSE -> ON_RESUME clears inFlight
        guard.beginLaunch(2_000L)
        guard.onPause()
        assertTrue(guard.isInFlight(2_100L))
        guard.onResume(2_200L)
        assertFalse(guard.isInFlight(2_200L))

        // 3. API 29+ split-screen/multi-resume: no ON_PAUSE/ON_RESUME, recovers on window focus loss -> regain
        guard.beginLaunch(5_000L)
        guard.onWindowFocusChanged(hasFocus = false, nowMs = 5_050L)
        assertTrue(guard.isInFlight(5_100L))
        guard.onWindowFocusChanged(hasFocus = true, nowMs = 5_200L)
        assertFalse(guard.isInFlight(5_200L))

        // 4. Conservative 20s upper bound auto-expires even if zero lifecycle/focus events arrive
        guard.beginLaunch(10_000L)
        assertTrue(guard.isInFlight(20_000L))
        assertFalse(guard.isInFlight(30_000L))

        // 5. Synchronous launch failure clears immediately
        guard.beginLaunch(40_000L)
        guard.onLaunchFailed()
        assertFalse(guard.isInFlight(40_010L))
    }

    @Test
    fun `ChatStore delete and transfer error helpers preserve CHECKSUM_MISMATCH and reject false-success snackbars`() {
        val mismatch = "Saved model failed its SHA-256 verification."
        val combined = ChatStore.combineModelFailure("Could not remove corrupted copy.", mismatch)
        assertTrue(combined.contains("Could not remove corrupted copy."))
        assertTrue(combined.contains(mismatch))
        assertEquals(mismatch, ChatStore.combineModelFailure(mismatch, mismatch))

        val corruptedState = OnDeviceInferenceEngine.ModelDownloadState(
            modelId = "nanbeige-4.3-3b",
            installed = true,
            statusLabel = "Installed (2800 MB)",
            installedFailure = mismatch,
        )

        // 1. Exception during delete: exits "Removing…", preserves CHECKSUM_MISMATCH, emits error snackbar
        val (errState, errSnackbar) = ChatStore.resolveDeleteModelOutcome(
            descriptorName = "Nanbeige 4.3 3B",
            current = corruptedState,
            result = null,
            inspected = corruptedState,
            error = IOException("Permission denied"),
        )
        assertFalse(errState.downloading)
        assertTrue(errState.failure!!.contains("Permission denied"))
        assertTrue(errState.failure.contains(mismatch))
        assertTrue(errSnackbar.startsWith("Could not remove Nanbeige 4.3 3B"))
        assertFalse(errSnackbar.startsWith("Removed"))

        // 2. Primary weights fail File.delete() == false: preserves CHECKSUM_MISMATCH, never posts success snackbar
        val (keptState, keptSnackbar) = ChatStore.resolveDeleteModelOutcome(
            descriptorName = "Nanbeige 4.3 3B",
            current = corruptedState,
            result = OnDeviceInferenceEngine.DeleteModelResult(
                primaryWeightsRemoved = false,
                remainingWeightFiles = listOf("nanbeige-4.3-3b.litertlm"),
                failureMessage = "Could not remove local model weights from storage.",
            ),
            inspected = corruptedState,
            error = null,
        )
        assertTrue(keptState.failure!!.contains(mismatch))
        assertTrue(keptState.failure.contains("Could not remove local model weights"))
        assertFalse(keptSnackbar.startsWith("Removed local"))

        // 3. Partial delete: primary weights removed, stubborn .part remains -> retains hasResidualFiles + warning
        val residualInspected = OnDeviceInferenceEngine.ModelDownloadState(
            modelId = "nanbeige-4.3-3b",
            installed = false,
            installedBytes = 1024L,
            statusLabel = "Paused (0 MB downloaded)",
            hasResidualFiles = true,
        )
        val (partialState, partialSnackbar) = ChatStore.resolveDeleteModelOutcome(
            descriptorName = "Nanbeige 4.3 3B",
            current = corruptedState,
            result = OnDeviceInferenceEngine.DeleteModelResult(
                primaryWeightsRemoved = true,
                remainingResidualFiles = listOf("nanbeige-4.3-3b.part"),
                failureMessage = "Removed model weights, but a partial download file could not be cleared. Tap 'Clear partial download' to retry.",
            ),
            inspected = residualInspected,
            error = null,
        )
        assertTrue(partialState.hasResidualFiles)
        assertNotNull(partialState.transferFailure)
        assertTrue(partialSnackbar.contains("Clear partial download"))

        // 4. Clean delete (and deferred engine close)
        val cleanInspected = OnDeviceInferenceEngine.ModelDownloadState(
            modelId = "nanbeige-4.3-3b",
            installed = false,
            statusLabel = "Ready to download",
            hasResidualFiles = false,
        )
        val (cleanState, cleanSnackbar) = ChatStore.resolveDeleteModelOutcome(
            descriptorName = "Nanbeige 4.3 3B",
            current = corruptedState,
            result = OnDeviceInferenceEngine.DeleteModelResult(primaryWeightsRemoved = true, deferredEngineClose = true),
            inspected = cleanInspected,
            error = null,
        )
        assertNull(cleanState.transferFailure)
        assertTrue(cleanSnackbar.contains("Removed Nanbeige 4.3 3B"))
        assertTrue(cleanSnackbar.contains("release memory"))
    }

    @Test
    fun `CloakMesh UI helpers announce TalkBack security cautions and preserve Loaded state on OpenFace models`() {
        val cautionModel = CloakMeshModel(
            id = "openface:org/pickle-model",
            name = "Pickle Model",
            loaded = true,
            pinned = true,
            quant = "Q4_K_M",
            sizeBytes = 4_900_000_000L,
            openface = CloakOpenFaceProvenance(
                trustState = "verified_witness",
                verifiedWitnessCount = 2,
                securityAuditStatus = "caution_pickle",
            ),
        )
        // Control Deck (includePinned = true) and Chat strip (includePinned = false) both announce caution to TalkBack
        val deckDesc = cloakMeshPillStateDescription(cautionModel, isSelected = false, includePinned = true)!!
        assertTrue(deckDesc.contains("Loaded on desktop"))
        assertTrue(deckDesc.contains("Caution: Pickle"))

        val unapprovedModel = CloakMeshModel(
            id = "openface:org/unapproved",
            name = "Unapproved",
            pinned = true,
            openface = CloakOpenFaceProvenance(trustState = "valid_unapproved_signer"),
        )
        val unapprovedDesc = cloakMeshPillStateDescription(unapprovedModel, isSelected = false, includePinned = true)!!
        assertTrue(unapprovedDesc.contains("Pinned on desktop"))
        assertTrue(unapprovedDesc.contains("Unapproved signer, HTTPS only"))

        // Loaded OpenFace verified model keeps verified badge AND surfaces "Loaded on desktop" in metadata line
        val loadedVerified = CloakMeshModel(
            id = "openface:org/verified",
            name = "Mirage 8B",
            loaded = true,
            quant = "Q4_K_M",
            sizeBytes = 4_920_000_000L,
            measuredTokPerSec = 75.8,
            contextWindow = 32_768,
            openface = CloakOpenFaceProvenance(trustState = "verified_witness", verifiedWitnessCount = 2),
            hardwareFit = CloakDesktopHardwareFit(status = "optimal", desktopHardwareLabel = "Apple Silicon · 48 GB"),
        )
        val verifiedBadge = resolveCloakMeshPrimaryBadge(loadedVerified)!!
        assertEquals("OpenFace · 2 witnesses", verifiedBadge.label)
        assertEquals(CloakMeshBadgeTone.VERIFIED, verifiedBadge.tone)
        val verifiedMeta = formatCloakMeshMetadataLine(
            meshModel = loadedVerified,
            fallbackContextWindow = 65_536,
            fallbackSizeBytes = 4_920_000_000L,
            desktopShortLabel = "Mac",
            showsLoadedBadge = verifiedBadge.tone == CloakMeshBadgeTone.LOADED,
        )
        assertTrue("Expected Loaded on desktop in metadata line: $verifiedMeta", verifiedMeta.startsWith("Loaded on desktop · "))
        assertTrue(verifiedMeta.contains("Q4_K_M"))
        assertTrue(verifiedMeta.contains("75.8 tok/s"))

        // Loaded OpenFace model with unknown future trustState falls through to Loaded on desktop badge cleanly
        val loadedUnknownTrust = CloakMeshModel(
            id = "openface:org/future",
            name = "Future Model",
            loaded = true,
            quant = "Q4_K_M",
            openface = CloakOpenFaceProvenance(trustState = "future_trust_v9"),
        )
        val fallbackBadge = resolveCloakMeshPrimaryBadge(loadedUnknownTrust)!!
        assertEquals("Loaded on desktop", fallbackBadge.label)
        assertEquals(CloakMeshBadgeTone.LOADED, fallbackBadge.tone)
        val fallbackMeta = formatCloakMeshMetadataLine(
            meshModel = loadedUnknownTrust,
            fallbackContextWindow = 65_536,
            fallbackSizeBytes = null,
            desktopShortLabel = "Mac",
            showsLoadedBadge = fallbackBadge.tone == CloakMeshBadgeTone.LOADED,
        )
        assertFalse("Should not duplicate Loaded on desktop when badge already shows it", fallbackMeta.contains("Loaded on desktop"))

        // Combined pickle caution + unapproved signer must announce BOTH to TalkBack, and sub-1K context must not show 0K ctx
        val doubleCaution = CloakMeshModel(
            id = "openface:org/double-caution",
            name = "Double Caution",
            contextWindow = 512,
            openface = CloakOpenFaceProvenance(
                trustState = "valid_unapproved_signer",
                securityAuditStatus = "caution_pickle",
            ),
        )
        val doubleDesc = cloakMeshPillStateDescription(doubleCaution, isSelected = false, includePinned = false)!!
        assertTrue(doubleDesc.contains("Caution: Pickle"))
        assertTrue(doubleDesc.contains("Unapproved signer, HTTPS only"))
        val smallCtxMeta = formatCloakMeshMetadataLine(
            meshModel = doubleCaution,
            fallbackContextWindow = 512,
            fallbackSizeBytes = null,
            desktopShortLabel = "Mac",
            showsLoadedBadge = false,
        )
        assertTrue("Expected 512 ctx instead of 0K ctx: $smallCtxMeta", smallCtxMeta.contains("512 ctx"))
        assertFalse(smallCtxMeta.contains("0K ctx"))
    }

    @Test
    fun `RegentsUiState preserves Locked to Local Only state across post-lockdown desktop disconnect`() {
        val fresh = RegentsUiState()
        assertFalse(fresh.isCloakLockedToLocalOnly)

        val lockedWithoutLiveStatus = fresh.copy(
            cloakLockdownState = CloakRemoteCommandDeliveryState.EXECUTED,
            cloakControlStatus = null,
        )
        assertTrue(lockedWithoutLiveStatus.isCloakLockedToLocalOnly)

        val pendingConnectivity = fresh.copy(
            cloakLockdownState = CloakRemoteCommandDeliveryState.UNREACHABLE_PENDING_CONNECTIVITY,
            cloakControlStatus = null,
        )
        assertFalse(pendingConnectivity.isCloakLockedToLocalOnly)

        val lockedByControlStatus = fresh.copy(
            cloakControlStatus = CloakRemoteControlStatus(
                securityProfile = "localOnly",
                appsPaused = true,
            ),
        )
        assertTrue(lockedByControlStatus.isCloakLockedToLocalOnly)
    }

    @Test
    fun `RegentsUiState merges desktop capabilities across control status, paired device, and fingerprint-matched NSD`() {
        val pairedConfirmed = CloakPairedDevice(
            deviceName = "Mac Studio",
            endpointUrl = "http://192.168.1.50:8742",
            fingerprint = "0123456789abcdef",
            confirmed = true,
            capabilities = listOf("approvals-v3"),
            pairedAtEpochMs = 1L,
        )
        // Unconfirmed paired device must NEVER enable OpenFace browse
        val unconfirmedState = RegentsUiState(
            preferences = RegentsPreferences(pairedCloakDevice = pairedConfirmed.copy(confirmed = false, capabilities = listOf("openface-browse"))),
        )
        assertFalse(unconfirmedState.supportsOpenFaceBrowse)

        // Confirmed without openface-browse capability -> false
        val withoutCap = RegentsUiState(
            preferences = RegentsPreferences(pairedCloakDevice = pairedConfirmed),
        )
        assertFalse(withoutCap.supportsOpenFaceBrowse)
        assertEquals(setOf("approvals-v3"), withoutCap.cloakCapabilities)

        // Control status advertising openface-browse -> true
        val viaControlStatus = withoutCap.copy(
            cloakControlStatus = CloakRemoteControlStatus(
                securityProfile = "privateCloud",
                capabilities = listOf("OpenFace-Browse", "agent-home"),
            ),
        )
        assertTrue(viaControlStatus.supportsOpenFaceBrowse)
        assertTrue("agent-home" in viaControlStatus.cloakCapabilities)

        // NSD TXT with mismatched fingerprint must NOT leak capabilities into paired device
        val mismatchedNsd = withoutCap.copy(
            discoveredCloakServices = listOf(
                DiscoveredCloakService(
                    serviceName = "Other Mac",
                    host = "192.168.1.99",
                    port = 8742,
                    endpointUrl = "http://192.168.1.99:8742",
                    txt = CloakBonjourTxtRecord(
                        deviceName = "Other Mac",
                        fingerprint = "fedcba9876543210",
                        capabilities = setOf("openface-browse"),
                    ),
                )
            ),
        )
        assertFalse(mismatchedNsd.supportsOpenFaceBrowse)

        // NSD TXT with matching fingerprint enables OpenFace browse cleanly
        val matchedNsd = withoutCap.copy(
            discoveredCloakServices = listOf(
                DiscoveredCloakService(
                    serviceName = "Mac Studio",
                    host = "192.168.1.50",
                    port = 8742,
                    endpointUrl = "http://192.168.1.50:8742",
                    txt = CloakBonjourTxtRecord(
                        deviceName = "Mac Studio",
                        fingerprint = "0123456789ABCDEF",
                        capabilities = setOf("openface-browse"),
                    ),
                )
            ),
        )
        assertTrue(matchedNsd.supportsOpenFaceBrowse)
    }

    @Test
    fun `RegentsUiState gates supportsAztecZkTls on confirmed device capability and parseMinorUnits handles EU commas`() {
        val paired = CloakPairedDevice(
            deviceName = "Mac Studio",
            endpointUrl = "http://192.168.1.50:8742",
            fingerprint = "0123456789abcdef",
            confirmed = true,
            capabilities = listOf("openface-browse"),
            pairedAtEpochMs = 1L,
        )
        val withoutAztec = RegentsUiState(preferences = RegentsPreferences(pairedCloakDevice = paired))
        assertFalse(withoutAztec.supportsAztecZkTls)

        val withAztecControl = withoutAztec.copy(
            cloakControlStatus = CloakRemoteControlStatus(
                securityProfile = "privateCloud",
                capabilities = listOf("aztec-zktls"),
            ),
        )
        assertTrue(withAztecControl.supportsAztecZkTls)

        // Unconfirmed paired device must never advertise supportsAztecZkTls
        val unconfirmed = withAztecControl.copy(
            preferences = RegentsPreferences(pairedCloakDevice = paired.copy(confirmed = false)),
        )
        assertFalse(unconfirmed.supportsAztecZkTls)

        // European decimal comma and standard dot amounts parse accurately without dropping fractional cents
        assertEquals(1250, parseMinorUnits("12,50"))
        assertEquals(1250, parseMinorUnits("12.50"))
        assertEquals(10000, parseMinorUnits("100"))
        assertEquals(500000, parseMinorUnits("5000.00"))
        assertNull(parseMinorUnits("12.345"))
        assertNull(parseMinorUnits("-5.00"))
        assertNull(parseMinorUnits(""))
    }
}
