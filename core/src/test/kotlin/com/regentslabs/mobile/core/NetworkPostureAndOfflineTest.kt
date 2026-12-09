package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.OfflineWalletSnapshot
import com.regentslabs.mobile.core.model.QueuedOfflinePrompt
import com.regentslabs.mobile.core.network.ParallelRangeDownloader
import com.regentslabs.mobile.core.network.RegentsApiClient
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.network.RegentsRetryPolicy
import com.regentslabs.mobile.core.qr.RegentsAppLink
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPostureAndOfflineTest {

    @Test
    fun `classifies offline as OFFLINE and unvalidated links as CONSTRAINED`() {
        assertEquals(
            NetworkPosture.OFFLINE,
            NetworkPosture.classify(hasInternet = false, isValidated = false, isUnmetered = false),
        )
        assertEquals(
            NetworkPosture.CONSTRAINED,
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

    @Test
    fun `retries idempotent GET on 503 but NEVER retries mutating POST (Build 23 retry policy)`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            // GET /mobile/agents: 503 -> 200 (must retry and succeed)
            server.enqueue(MockResponse.Builder().code(503).body("""{"error":{"message":"busy"}}""").build())
            server.enqueue(MockResponse.Builder().code(200).body("""{"agents":[]}""").build())

            val client = RegentsApiClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
                retryPolicy = RegentsRetryPolicy(maxIdempotentRetries = 2, baseDelayMs = 10L, maxDelayMs = 50L),
                networkPostureProvider = { NetworkPosture.FAST_UNMETERED },
                accessTokenProvider = { "test_token" },
            )
            val listRes = client.listAgents()
            assertEquals(0, listRes.agents.size)
            assertEquals(2, server.requestCount)

            // POST /auth/cdp-token: 503 must NOT retry!
            server.enqueue(MockResponse.Builder().code(503).body("""{"error":{"message":"down"}}""").build())
            val failed = runCatching { client.createCdpToken() }.isFailure
            assertTrue(failed)
            assertEquals(3, server.requestCount)
        } finally {
            server.close()
        }
    }

    @Test
    fun `distinguishes transient 503 HEAD failure from explicit Range unsupported so checkpoints stay intact`() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse.Builder().code(503).build())
            server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Length", "1024").build())

            val downloader = ParallelRangeDownloader(
                clientFactory = { RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true) },
            )
            val url = server.url("/model.litertlm").toString()
            val transient = downloader.probeHeadDetailed(url)
            assertTrue(transient is ParallelRangeDownloader.HeadProbeResult.TransientFailure)

            val unsupported = downloader.probeHeadDetailed(url)
            assertEquals(ParallelRangeDownloader.HeadProbeResult.Unsupported, unsupported)
        } finally {
            server.close()
        }
    }

    @Test
    fun `HybridInferenceCascade skips LAN on cellular-only and skips Tailscale and cloud when offline`() {
        // Offline + no Wi-Fi: strictly On-Device only
        val offlineNoWifi = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.CLOAK_DESKTOP,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = true,
                onDeviceLoadGateClear = true,
                veniceConfigured = true,
                isInternetOnline = false,
                isLocalWiFiAvailable = false,
            )
        )
        assertEquals(listOf(HybridRouteTier.ON_DEVICE_LITERT), offlineNoWifi.steps)
        assertFalse(offlineNoWifi.allowTailscale)
        assertFalse(offlineNoWifi.allowsCloud)

        // Online on cellular (no local Wi-Fi): skips LAN, goes straight to Tailscale -> On-Device
        val cellularOnly = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.CLOAK_DESKTOP,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = true,
                onDeviceLoadGateClear = true,
                veniceConfigured = true,
                isInternetOnline = true,
                isLocalWiFiAvailable = false,
            )
        )
        assertEquals(
            listOf(HybridRouteTier.CLOAK_MESH_TAILSCALE, HybridRouteTier.ON_DEVICE_LITERT),
            cellularOnly.steps,
        )
    }
}
