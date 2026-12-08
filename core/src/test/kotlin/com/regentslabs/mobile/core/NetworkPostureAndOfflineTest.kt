package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.OfflineWalletSnapshot
import com.regentslabs.mobile.core.model.QueuedOfflinePrompt
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.qr.RegentsAppLink
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPostureAndOfflineTest {

    @Test
    fun `classifies offline and unvalidated captive portals as OFFLINE`() {
        assertEquals(
            NetworkPosture.OFFLINE,
            NetworkPosture.classify(hasInternet = false, isValidated = false, isUnmetered = false),
        )
        assertEquals(
            NetworkPosture.OFFLINE,
            NetworkPosture.classify(hasInternet = true, isValidated = false, isUnmetered = true),
        )
    }

    @Test
    fun `classifies Android 16 satellite constrained, Data Saver, congested, and sub-250kbps links as CONSTRAINED`() {
        assertEquals(
            NetworkPosture.CONSTRAINED,
            NetworkPosture.classify(
                hasInternet = true,
                isValidated = true,
                isUnmetered = false,
                isBandwidthConstrained = true,
                downstreamKbps = 5_000,
            ),
        )
        assertEquals(
            NetworkPosture.CONSTRAINED,
            NetworkPosture.classify(
                hasInternet = true,
                isValidated = true,
                isUnmetered = true,
                isDataSaverActive = true,
                downstreamKbps = 50_000,
            ),
        )
        assertEquals(
            NetworkPosture.CONSTRAINED,
            NetworkPosture.classify(
                hasInternet = true,
                isValidated = true,
                isUnmetered = false,
                isCongested = true,
                downstreamKbps = 2_000,
            ),
        )
        assertEquals(
            NetworkPosture.CONSTRAINED,
            NetworkPosture.classify(
                hasInternet = true,
                isValidated = true,
                isUnmetered = false,
                downstreamKbps = 128,
            ),
        )
    }

    @Test
    fun `enforces compact cloud budgets on CONSTRAINED links and parallel downloads only on FAST_UNMETERED`() {
        val constrained = NetworkPosture.CONSTRAINED
        assertTrue(constrained.isLowBandwidth)
        assertTrue(constrained.prefersCompactCloudPayloads)
        assertTrue(constrained.shouldSkipOptionalBackgroundSync)
        assertFalse(constrained.allowsParallelModelDownload)
        assertEquals(4, constrained.maxCloudHistoryTurns)
        assertEquals(640, constrained.recommendedMaxOutputTokens(2048))
        assertEquals(256, constrained.recommendedMaxOutputTokens(256))

        val fast = NetworkPosture.classify(
            hasInternet = true,
            isValidated = true,
            isUnmetered = true,
            downstreamKbps = 100_000,
        )
        assertEquals(NetworkPosture.FAST_UNMETERED, fast)
        assertTrue(fast.allowsParallelModelDownload)
        assertFalse(fast.isLowBandwidth)
        assertEquals(8, fast.maxCloudHistoryTurns)
        assertEquals(2048, fast.recommendedMaxOutputTokens(2048))
    }

    @Test
    fun `round-trips OfflineWalletSnapshot and formats human freshness labels`() {
        val now = 1_796_700_000_000L
        val snap = OfflineWalletSnapshot(
            smartAccountAddress = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F",
            smartAccountUsdcMicroUnits = 125_500_000L,
            cachedAtEpochMs = now - 180_000L,
        )
        val encoded = RegentsJson.default.encodeToString(snap)
        val decoded = RegentsJson.default.decodeFromString<OfflineWalletSnapshot>(encoded)
        assertEquals(snap.smartAccountUsdcMicroUnits, decoded.smartAccountUsdcMicroUnits)
        assertEquals("$125.50", decoded.smartAccountUsdc.formattedDollars())
        assertEquals("3m ago", decoded.freshnessLabel(now))
        assertEquals("just now", decoded.copy(cachedAtEpochMs = now - 10_000L).freshnessLabel(now))
        assertEquals("2h ago", decoded.copy(cachedAtEpochMs = now - 7_200_000L).freshnessLabel(now))
    }

    @Test
    fun `round-trips QueuedOfflinePrompt cleanly`() {
        val item = QueuedOfflinePrompt(
            id = "q_1",
            threadId = "thread_1",
            rawPrompt = "Summarize Base gas trends",
            route = InferenceRoute.VENICE_TEE,
            modelId = "llama-3.3-70b",
            queuedAtEpochMs = 1_796_700_000_000L,
        )
        val encoded = RegentsJson.default.encodeToString(item)
        val decoded = RegentsJson.default.decodeFromString<QueuedOfflinePrompt>(encoded)
        assertEquals(item, decoded)
    }

    @Test
    fun `parses Quick Settings instant chat deep link into OpenNewChat`() {
        assertEquals(RegentsAppLink.OpenNewChat, RegentsAppLink.parse("regentsmobile://chat?new=1"))
        assertEquals(RegentsAppLink.OpenChat, RegentsAppLink.parse("regentsmobile://chat"))
    }
}
