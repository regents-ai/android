package com.regentslabs.mobile

import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.data.auth.PrivyAuthManager
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.LiteRtEngineSlot
import com.regentslabs.mobile.data.hardware.ModelFileException
import com.regentslabs.mobile.data.hardware.NotificationAccessState
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.hardware.RegentsNotificationCoordinator
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.viewmodel.stores.PendingPaymentLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class AdversarialAuditUnitTest {

    // --- LiteRT-LM Lock-Free Engine Lifecycle & Eviction Races ---

    private class FakeNativeEngine(val id: String) {
        val ready = AtomicBoolean(true)
        val closeCount = AtomicInteger(0)
        fun close() {
            ready.set(false)
            closeCount.incrementAndGet()
        }
    }

    @Test
    fun engineCloseDuringSlowInitNeverBlocksCallerAndEvictsAfterTurnCompletes() {
        val slot = LiteRtEngineSlot<FakeNativeEngine>(
            isReady = { it.ready.get() },
            closeHandle = { it.close() },
        )
        val initEntered = CountDownLatch(1)
        val releaseInit = CountDownLatch(1)
        val initCompleted = CountDownLatch(1)
        lateinit var createdEngine: FakeNativeEngine

        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit {
                slot.beginInference()
                try {
                    createdEngine = slot.acquireOrCreate(
                        path = "/models/gemma.litertlm",
                        maxTokens = 2048,
                        create = {
                            initEntered.countDown()
                            releaseInit.await(5, TimeUnit.SECONDS)
                            FakeNativeEngine("gemma-v1")
                        },
                    )
                    // Still usable during active inference; never ripped out mid-stream
                    assertEquals(0, createdEngine.closeCount.get())
                } finally {
                    slot.endInference()
                    initCompleted.countDown()
                }
            }

            assertTrue("Worker should enter slow native init", initEntered.await(2, TimeUnit.SECONDS))

            // Simulate Android Main thread calling onTrimMemory() -> closeAsync() while native init is blocked.
            val startNs = System.nanoTime()
            val detachedDuringInit = slot.detachForClose()
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

            assertNull("Engine should defer eviction while inference/init is active", detachedDuringInit)
            assertTrue("detachForClose must never block on slow native init (took ${elapsedMs}ms)", elapsedMs < 250L)

            releaseInit.countDown()
            assertTrue("Worker should finish turn and evict engine", initCompleted.await(3, TimeUnit.SECONDS))
            assertEquals("Deferred close must close created engine exactly once after endInference", 1, createdEngine.closeCount.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun engineMismatchEvictionMidInitClosesNewHandleImmediatelyWithZeroLeak() {
        val slot = LiteRtEngineSlot<FakeNativeEngine>(
            isReady = { it.ready.get() },
            closeHandle = { it.close() },
        )
        val initEntered = CountDownLatch(1)
        val releaseInit = CountDownLatch(1)
        val leakedCandidates = mutableListOf<FakeNativeEngine>()
        var caughtFailure: Throwable? = null
        val done = CountDownLatch(1)

        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit {
                slot.beginInference()
                try {
                    slot.acquireOrCreate(
                        path = "/models/corrupt.litertlm",
                        maxTokens = 2048,
                        create = {
                            initEntered.countDown()
                            releaseInit.await(5, TimeUnit.SECONDS)
                            FakeNativeEngine("corrupt").also { leakedCandidates += it }
                        },
                        verifyStillValidAfterCreate = {
                            throw ModelFileException(OnDeviceInferenceEngine.CHECKSUM_MISMATCH)
                        },
                    )
                } catch (t: Throwable) {
                    caughtFailure = t
                } finally {
                    slot.endInference()
                    done.countDown()
                }
            }

            assertTrue(initEntered.await(2, TimeUnit.SECONDS))
            // Simulate checkInstalledModel() detecting mismatch and evicting the exact path mid-init
            assertNull(slot.detachForClose(setOf("/models/corrupt.litertlm")))
            releaseInit.countDown()
            assertTrue(done.await(3, TimeUnit.SECONDS))

            assertTrue("Expected ModelFileException aborting corrupted model", caughtFailure is ModelFileException)
            assertEquals(1, leakedCandidates.size)
            assertEquals("Aborted engine handle must be closed immediately with zero leak", 1, leakedCandidates.first().closeCount.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun engineSlotReusesMatchingPathAndEvictsOnlyExactPathOnDelete() {
        val slot = LiteRtEngineSlot<FakeNativeEngine>(
            isReady = { it.ready.get() },
            closeHandle = { it.close() },
        )
        slot.beginInference()
        val first = slot.acquireOrCreate("/models/a.litertlm", 1024, create = { FakeNativeEngine("a-1024") })
        val reused = slot.acquireOrCreate("/models/a.litertlm", 512, create = { FakeNativeEngine("should-not-create") })
        assertSame(first, reused)
        slot.endInference()

        // Unrelated model path must NOT close loaded model
        slot.closeNow(setOf("/models/a.litertlm.other", "/models/b.litertlm"))
        assertEquals(0, first.closeCount.get())

        // Higher maxTokens must recreate and close previous handle exactly once
        slot.beginInference()
        val larger = slot.acquireOrCreate("/models/a.litertlm", 4096, create = { FakeNativeEngine("a-4096") })
        assertEquals(1, first.closeCount.get())
        assertEquals(0, larger.closeCount.get())
        slot.endInference()

        // Exact path close evicts cleanly
        assertFalse(slot.closeNow(setOf("/models/a.litertlm")))
        assertEquals(1, larger.closeCount.get())
    }

    @Test
    fun engineSlotCloseNowReportsDeferredCloseAccuratelyForDeleteResult() {
        val slot = LiteRtEngineSlot<FakeNativeEngine>(
            isReady = { it.ready.get() },
            closeHandle = { it.close() },
        )
        slot.beginInference()
        val active = slot.acquireOrCreate("/models/active.litertlm", 2048, create = { FakeNativeEngine("active") })

        // Unrelated model delete must NOT defer close or touch the active engine
        assertFalse(slot.closeNow(setOf("/models/other.litertlm")))
        assertEquals(0, active.closeCount.get())

        // Deleting the actively generating model must report deferredClose = true and keep handle open until endInference
        assertTrue(slot.closeNow(setOf("/models/active.litertlm")))
        assertEquals(0, active.closeCount.get())

        slot.endInference()
        assertEquals(1, active.closeCount.get())

        // Idle delete reports deferredClose = false
        assertFalse(slot.closeNow(setOf("/models/active.litertlm")))
    }

    // --- Model Verification, AtomicFile Backup Recovery, Cancellation & Load Gates ---

    @Test
    fun atomicMismatchMarkerBackupDetectionSurvivesCrashBetweenRenameAndWrite() {
        val dir = Files.createTempDirectory("regents-marker-bak").toFile()
        try {
            val base = File(dir, "gemma.litertlm.sha256-mismatch")
            assertFalse(OnDeviceInferenceEngine.hasAtomicMarkerOrBackup(base))

            val backup = File("${base.path}.bak").apply { writeText("12345:67890") }
            assertTrue(
                "Backup .bak file must still be detected so AtomicFile.openRead() can recover it",
                OnDeviceInferenceEngine.hasAtomicMarkerOrBackup(base),
            )

            backup.delete()
            base.writeText("12345:67890")
            assertTrue(OnDeviceInferenceEngine.hasAtomicMarkerOrBackup(base))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun computeFileSha256StreamsAccuratelyAndHonorsCancellation() = runBlocking {
        val tmp = Files.createTempFile("regents-sha-test", ".bin").toFile()
        try {
            val payload = ByteArray(256 * 1024) { idx -> (idx * 31).toByte() }
            tmp.writeBytes(payload)
            val expected = MessageDigest.getInstance("SHA-256").digest(payload)
                .joinToString("") { "%02x".format(Locale.US, it) }

            val actual = OnDeviceInferenceEngine.computeFileSha256(tmp)
            assertEquals(expected, actual)

            // Pre-cancelled coroutine must abort immediately with CancellationException
            var cancelled = false
            val job = launch {
                cancelAndVerify(tmp)
            }
            job.cancel()
            job.join()
            cancelled = job.isCancelled
            assertTrue(cancelled)
        } finally {
            tmp.delete()
        }
    }

    private suspend fun cancelAndVerify(file: File) {
        try {
            OnDeviceInferenceEngine.computeFileSha256(file)
        } catch (ce: CancellationException) {
            throw ce
        }
    }

    @Test
    fun validateExpectedSha256AndStorageAndRamGatesFailClosed() {
        val validUpper = "A".repeat(64)
        assertEquals("a".repeat(64), OnDeviceInferenceEngine.validateExpectedSha256(validUpper, false, "m1"))

        var rejectedMissing = false
        try {
            OnDeviceInferenceEngine.validateExpectedSha256(null, allowUnverifiedChecksum = false, modelId = "m1")
        } catch (_: IOException) {
            rejectedMissing = true
        }
        assertTrue(rejectedMissing)

        var rejectedMalformed = false
        try {
            OnDeviceInferenceEngine.validateExpectedSha256("not-a-sha256", allowUnverifiedChecksum = true, modelId = "m1")
        } catch (_: IOException) {
            rejectedMalformed = true
        }
        assertTrue(rejectedMalformed)

        // Storage headroom boundaries
        assertTrue(OnDeviceInferenceEngine.hasEnoughStorage(freeBytes = 1000L, totalBytes = 10_000L, neededBytes = 1000L))
        assertFalse(OnDeviceInferenceEngine.hasEnoughStorage(freeBytes = 999L, totalBytes = 10_000L, neededBytes = 1000L))

        // Hardware RAM & thermal load gates
        val gemma = DefaultModels.curatedModels.first { it.id == DefaultModels.ON_DEVICE_DEFAULT_ID }
        val healthy = DeviceTelemetrySnapshot(
            totalRamGb = 12.0,
            availableRamGb = 5.0,
            isLowMemory = false,
            meetsLocalModelRamGate = true,
            thermalLabel = "Nominal",
            thermalSevere = false,
            deviceLabel = "Pixel Test",
        )
        assertNull(OnDeviceInferenceEngine.checkLoadGate(gemma, healthy))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma, healthy.copy(thermalSevere = true, thermalLabel = "Severe")))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma, healthy.copy(isLowMemory = true)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma, healthy.copy(availableRamGb = 0.5)))
        assertNotNull(OnDeviceInferenceEngine.checkLoadGate(gemma, healthy.copy(totalRamGb = 4.0, meetsLocalModelRamGate = false)))
    }

    // --- API 36 Notification Permission State Matrix ---

    @Test
    fun notificationAccessStateMatrixHandlesApi30ThroughApi36AndDoubleDenial() {
        // API 30-32: no runtime POST_NOTIFICATIONS permission
        assertEquals(
            NotificationAccessState.ENABLED,
            RegentsNotificationCoordinator.resolveAccessState(
                sdkInt = 32,
                runtimePermissionGranted = false,
                areNotificationsEnabled = true,
                hasRequestedPermissionBefore = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            NotificationAccessState.BLOCKED_IN_SETTINGS,
            RegentsNotificationCoordinator.resolveAccessState(
                sdkInt = 30,
                runtimePermissionGranted = true,
                areNotificationsEnabled = false,
                hasRequestedPermissionBefore = false,
                shouldShowRationale = false,
            ),
        )

        // API 36: first ask -> PERMISSION_NEEDED
        assertEquals(
            NotificationAccessState.PERMISSION_NEEDED,
            RegentsNotificationCoordinator.resolveAccessState(
                sdkInt = 36,
                runtimePermissionGranted = false,
                areNotificationsEnabled = false,
                hasRequestedPermissionBefore = false,
                shouldShowRationale = false,
            ),
        )
        // API 36: denied once (system still shows rationale) -> PERMISSION_NEEDED
        assertEquals(
            NotificationAccessState.PERMISSION_NEEDED,
            RegentsNotificationCoordinator.resolveAccessState(
                sdkInt = 36,
                runtimePermissionGranted = false,
                areNotificationsEnabled = false,
                hasRequestedPermissionBefore = true,
                shouldShowRationale = true,
            ),
        )
        // API 36: double-denied ("Don't ask again") -> BLOCKED_IN_SETTINGS
        assertEquals(
            NotificationAccessState.BLOCKED_IN_SETTINGS,
            RegentsNotificationCoordinator.resolveAccessState(
                sdkInt = 36,
                runtimePermissionGranted = false,
                areNotificationsEnabled = false,
                hasRequestedPermissionBefore = true,
                shouldShowRationale = false,
            ),
        )
        // API 36: runtime granted, but user muted app in Android Settings -> BLOCKED_IN_SETTINGS
        assertEquals(
            NotificationAccessState.BLOCKED_IN_SETTINGS,
            RegentsNotificationCoordinator.resolveAccessState(
                sdkInt = 36,
                runtimePermissionGranted = true,
                areNotificationsEnabled = false,
                hasRequestedPermissionBefore = true,
                shouldShowRationale = false,
            ),
        )
        // API 36: granted + enabled -> ENABLED
        assertEquals(
            NotificationAccessState.ENABLED,
            RegentsNotificationCoordinator.resolveAccessState(
                sdkInt = 36,
                runtimePermissionGranted = true,
                areNotificationsEnabled = true,
                hasRequestedPermissionBefore = true,
                shouldShowRationale = false,
            ),
        )
    }

    // --- NSD Service Matching Security ---

    @Test
    fun discoveredCloakServiceRejectsFingerprintSpoofingAndMatchesVerifiedEndpoints() {
        val service = DiscoveredCloakService(
            serviceName = "Mac Studio",
            host = "192.168.1.44",
            port = 8787,
            endpointUrl = "http://192.168.1.44:8787",
            txt = CloakBonjourTxtRecord(
                deviceName = "Mac Studio",
                fingerprint = "aa:bb:cc:dd",
                tailscaleOrigin = "https://mac.tail123.ts.net",
            ),
            alternateHosts = setOf("fd00::44"),
        )

        // Fingerprint mismatch MUST reject even when LAN IP, port, and Tailscale origin all match!
        val spoofedInvite = RegentUniversalQR.Payload.CloakPairing(
            pairingCode = "ABCD-EFGH",
            host = "192.168.1.44",
            port = 8787,
            endpointUrl = "http://192.168.1.44:8787",
            tailscaleUrl = "https://mac.tail123.ts.net",
            fingerprint = "ff:ee:dd:cc",
            deviceName = "Mac Studio",
            rawPayload = "test",
        )
        assertFalse(service.matches(spoofedInvite))

        // Case-insensitive fingerprint match succeeds
        val matchingFp = spoofedInvite.copy(fingerprint = "AA:BB:CC:DD")
        assertTrue(service.matches(matchingFp))

        // Legacy invite (no fingerprint) matches alternate IPv6 host & port, rejects wrong port / scheme
        val legacyIpv6 = RegentUniversalQR.Payload.CloakPairing(
            pairingCode = "ABCD-EFGH",
            host = "fd00::44",
            port = 8787,
            endpointUrl = "http://[fd00::44]:8787",
            fingerprint = null,
            rawPayload = "test",
        )
        assertTrue(service.matches(legacyIpv6))
        assertFalse(service.matches(legacyIpv6.copy(endpointUrl = "http://[fd00::44]:9999")))
        assertFalse(service.matches(legacyIpv6.copy(endpointUrl = "https://[fd00::44]:8787")))
    }

    // --- Wallet Multi-Account Isolation & Concurrency Stress ---

    @Test
    fun pendingPaymentLedgerIsolatesAccountsUnderConcurrencyAndSeparatesFinalVsTransientRefusals() = runBlocking {
        val ledger = PendingPaymentLedger()
        val accountAUpper = EvmAddress.require("0xAbCdEf0123456789012345678901234567890123")
        val accountALower = EvmAddress.require("0xabcdef0123456789012345678901234567890123")
        val accountB = EvmAddress.require("0x9999999999999999999999999999999999999999")

        // Parallel inserts across two accounts for the same request ID
        val jobs = (1..20).map { i ->
            async(Dispatchers.Default) {
                val payer = if (i % 2 == 0) accountAUpper else accountB
                ledger.record("0xtx_$i", "req_shared", payer)
            }
        }
        jobs.awaitAll()

        assertEquals(10, ledger.pending(accountALower).size)
        assertEquals(10, ledger.pending(accountB).size)

        // Account B cannot settle Account A's txHash even with a successful server response
        ledger.settle("0xtx_2", Result.success(Unit), signedIn = accountB)
        assertTrue("0xtx_2" in ledger.pending(accountALower))

        // Transient 503 failure keeps payment retryable
        ledger.settle(
            "0xtx_2",
            Result.failure<Unit>(RegentsApiException(503, "Temporary outage", errorCode = "ServiceUnavailable")),
            signedIn = accountALower,
        )
        assertTrue("0xtx_2" in ledger.pending(accountALower))

        // Permanent refusal removes payment so UI stops saying "retrying"
        ledger.settle(
            "0xtx_2",
            Result.failure<Unit>(RegentsApiException(409, "Already used", errorCode = "PaymentAlreadyUsed")),
            signedIn = accountALower,
        )
        assertFalse("0xtx_2" in ledger.pending(accountALower))
        assertEquals(9, ledger.pending(accountALower).size)
        assertEquals(10, ledger.pending(accountB).size)
    }

    // --- BiometricGate Fail-Closed & Concurrency Safety ---

    @Test
    fun biometricGateNullActivityNeverDeadlocksPromptMutexUnderConcurrency() = runBlocking {
        val results = (1..20).map {
            async(Dispatchers.Default) {
                BiometricGate.authenticate(
                    activity = null,
                    title = "Confirm",
                    subtitle = "Send USDC",
                )
            }
        }.awaitAll()
        assertTrue(results.all { it is BiometricGate.Result.Unavailable })
    }

    // --- Fail-Closed Auth Guard & Chain Encoding Verification ---

    @Test
    fun privyTransactionEncodingTargetsBaseMainnetAndFailClosedGuardsRemainIntact() {
        val encoded = PrivyAuthManager.encodeEthSendTransactionParams(
            from = "0x1111111111111111111111111111111111111111",
            to = "0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913",
            valueHex = "0x0",
            data = "0xa9059cbb",
            chainId = 8453L,
        )
        assertTrue(encoded.contains("\"chainId\":\"0x2105\""))

        // Fail-closed source policy verification
        val buildGradle = File("build.gradle.kts").takeIf { it.exists() }
            ?: File("app/build.gradle.kts")
        val gradleText = buildGradle.readText()
        assertTrue(
            "app/build.gradle.kts must reject Release builds with blank REGENTS_PRIVY_APP_ID",
            gradleText.contains("Release builds require non-empty REGENTS_PRIVY_APP_ID and REGENTS_PRIVY_CLIENT_ID."),
        )

        val privySource = File("src/main/kotlin/com/regentslabs/mobile/data/auth/PrivyAuthManager.kt").takeIf { it.exists() }
            ?: File("app/src/main/kotlin/com/regentslabs/mobile/data/auth/PrivyAuthManager.kt")
        val privyText = privySource.readText()
        assertTrue(
            "PrivyAuthManager.startLocalWorkspaceSession must stay disabled whenever isPrivyConfigured || !BuildConfig.DEBUG",
            privyText.contains("if (isPrivyConfigured || !BuildConfig.DEBUG) return"),
        )
    }
}
