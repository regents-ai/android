package com.regentslabs.mobile.core.model

import kotlinx.serialization.Serializable

/**
 * Pure-Kotlin network quality classification built from Android `NetworkCapabilities`,
 * including Android 16 (API 36) `NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED` (satellite / constrained links),
 * `NET_CAPABILITY_NOT_CONGESTED`, `NET_CAPABILITY_VALIDATED`, `linkDownstreamBandwidthKbps`,
 * and system Data Saver posture.
 */
@Serializable
enum class NetworkPosture(val label: String) {
    OFFLINE("Offline"),
    CONSTRAINED("Low bandwidth"),
    METERED("Metered"),
    FAST_UNMETERED("Fast");

    val isOnline: Boolean
        get() = this != OFFLINE

    val isLowBandwidth: Boolean
        get() = this == OFFLINE || this == CONSTRAINED

    val prefersCompactCloudPayloads: Boolean
        get() = this == CONSTRAINED

    val allowsParallelModelDownload: Boolean
        get() = this == FAST_UNMETERED

    /** Trims prior cloud context turns on constrained/2G/satellite links to slash upload bytes and latency. */
    val maxCloudHistoryTurns: Int
        get() = when (this) {
            CONSTRAINED -> 4
            else -> 8
        }

    /** Caps output token budget on constrained links so answers stream fast instead of stalling. */
    fun recommendedMaxOutputTokens(configuredMax: Int): Int = when (this) {
        CONSTRAINED -> configuredMax.coerceIn(128, 640)
        else -> configuredMax
    }

    /** Skips non-essential background fan-out (ramp option matrices, remote model lists) on low-bandwidth links. */
    val shouldSkipOptionalBackgroundSync: Boolean
        get() = this == OFFLINE || this == CONSTRAINED

    /** Warns before multi-gigabyte on-device model downloads on metered or constrained links (Build 23 parity). */
    val shouldWarnBeforeLargeDownload: Boolean
        get() = this == METERED || this == CONSTRAINED

    /** Adaptive read timeout for idempotent API GETs (longer on slow cellular/satellite links). */
    val recommendedApiReadTimeoutMs: Long
        get() = when (this) {
            CONSTRAINED -> 25_000L
            METERED -> 20_000L
            else -> 15_000L
        }

    /** Adaptive parallel Range segment count to avoid TCP congestion thrashing on constrained/metered links. */
    val recommendedDownloadSegments: Int
        get() = when (this) {
            OFFLINE -> 0
            CONSTRAINED -> 1
            METERED -> 2
            FAST_UNMETERED -> 4
        }

    /** Adaptive page size for unified activity history on constrained links. */
    val recommendedActivityPageLimit: Int
        get() = if (this == CONSTRAINED) 25 else 50

    /** Adaptive concurrency cap for secondary receipt polling during wallet refresh. */
    val maxConcurrentSecondaryRequests: Int
        get() = when (this) {
            OFFLINE -> 0
            CONSTRAINED -> 1
            METERED -> 2
            FAST_UNMETERED -> 5
        }

    companion object {
        const val LOW_BANDWIDTH_THRESHOLD_KBPS = 250

        fun classify(
            hasInternet: Boolean,
            isValidated: Boolean,
            isUnmetered: Boolean,
            isCongested: Boolean = false,
            isBandwidthConstrained: Boolean = false,
            isDataSaverActive: Boolean = false,
            downstreamKbps: Int = 0,
        ): NetworkPosture {
            if (!hasInternet) return OFFLINE
            // Networks where Android's connectivity probe hasn't validated yet (VPNs, corporate DNS, proxies)
            // degrade to CONSTRAINED rather than blocking all requests as OFFLINE.
            if (!isValidated) return CONSTRAINED
            val slowDownstream = downstreamKbps in 1..LOW_BANDWIDTH_THRESHOLD_KBPS
            if (isBandwidthConstrained || isCongested || isDataSaverActive || slowDownstream) {
                return CONSTRAINED
            }
            return if (isUnmetered) FAST_UNMETERED else METERED
        }
    }
}

@Serializable
enum class DownloadNetworkPolicy {
    /** Requires unconstrained Wi-Fi; pauses with checkpoints preserved on metered/constrained links. */
    WIFI_ONLY,
    /** Explicitly permits metered cellular or constrained transfers ("Download Anyway"). */
    ALLOW_METERED,
}

/**
 * Tink-encrypted local Stale-While-Revalidate snapshot of a signed-in wallet workspace.
 * Hydrates balances, paired agents, pending requests, activity, and Venice credit in <20 ms
 * on cold launch or offline / 2G / subway startup.
 */
@Serializable
data class OfflineWalletSnapshot(
    val smartAccountAddress: String? = null,
    val smartAccountUsdcMicroUnits: Long = 0L,
    val connectedVaults: List<WalletSummaryItem> = emptyList(),
    val agents: List<AgentRecord> = emptyList(),
    val paymentRequests: List<PaymentRequestRecord> = emptyList(),
    val activityFeed: List<UnifiedActivityItem> = emptyList(),
    val veniceBalance: VeniceAccountBalance? = null,
    val cachedAtEpochMs: Long,
) {
    val smartAccountUsdc: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(smartAccountUsdcMicroUnits) ?: BaseUSDC.ZERO

    fun freshnessLabel(nowEpochMs: Long = System.currentTimeMillis()): String {
        val elapsedSec = ((nowEpochMs - cachedAtEpochMs) / 1_000L).coerceAtLeast(0L)
        return when {
            elapsedSec < 60L -> "just now"
            elapsedSec < 3_600L -> "${elapsedSec / 60L}m ago"
            elapsedSec < 86_400L -> "${elapsedSec / 3_600L}h ago"
            else -> "${elapsedSec / 86_400L}d ago"
        }
    }
}

/**
 * Tink-encrypted offline cloud prompt queued when the user sends a remote AI prompt with no signal
 * (airplane, elevator, subway). Automatically dispatches when connectivity returns, or can be
 * executed immediately on-device in 1 tap.
 */
@Serializable
data class QueuedOfflinePrompt(
    val id: String,
    val threadId: String,
    val rawPrompt: String,
    val route: InferenceRoute,
    val modelId: String,
    val queuedAtEpochMs: Long,
    val attachments: List<ChatAttachment> = emptyList(),
)
