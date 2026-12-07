package com.regentslabs.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RegentsAccountSummary(
    val userId: String = "",
    val handle: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val smartAccountAddress: String? = null,
    val embeddedWalletAddress: String? = null,
    val createdAt: String? = null,
    val passkeyCount: Int = 0,
    val cloakLinked: Boolean = false,
)

@Serializable
data class WalletPortfolioResponse(
    val totalUsd: Double = 0.0,
    val smartAccountAddress: String? = null,
    val wallets: List<WalletSummaryItem> = emptyList(),
    val updatedAt: String? = null,
)

@Serializable
data class WalletSummaryItem(
    val address: String,
    val label: String = "Wallet",
    val kind: String = "smart_account",
    val network: String = BaseChain.NETWORK_ID,
    val usdcMicroUnits: Long = 0L,
    val usdcFormatted: String? = null,
    val ethBalance: String? = null,
    val isPrimary: Boolean = false,
    val isConnectedVault: Boolean = false,
    val source: String = "privy",
) {
    val usdc: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(usdcMicroUnits)
            ?: usdcFormatted?.let { BaseUSDC.parse(it) }
            ?: BaseUSDC.ZERO
}

@Serializable
data class EvmBalanceResponse(
    val address: String,
    val network: String = BaseChain.NETWORK_ID,
    val usdcMicroUnits: Long = 0L,
    val usdcBalance: String? = null,
    val ethBalance: String? = null,
) {
    val usdc: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(usdcMicroUnits)
            ?: usdcBalance?.let { BaseUSDC.parse(it) }
            ?: BaseUSDC.ZERO
}

@Serializable
data class CdpSessionTokenResponse(
    val token: String,
    val expiresAt: String? = null,
)

/**
 * Tolerates both newer backend schema (`paired: Boolean`, `createdAt`) and legacy schema (`trust`, `addedAt`).
 */
@Serializable
data class AgentRecord(
    val id: String,
    val name: String,
    val handle: String? = null,
    val description: String? = null,
    val walletAddress: String? = null,
    val paired: Boolean? = null,
    val trust: String? = null,
    val status: String = "active",
    val createdAt: String? = null,
    val addedAt: String? = null,
    val lastActiveAt: String? = null,
    val spendLimitDailyMicroUnits: Long? = null,
    val spentTodayMicroUnits: Long = 0L,
    val autoApproveUnderMicroUnits: Long? = null,
) {
    val isPaired: Boolean
        get() = paired ?: (trust.equals("paired", ignoreCase = true) || trust.equals("trusted", ignoreCase = true))

    val effectiveCreatedAt: String
        get() = createdAt ?: addedAt.orEmpty()

    val effectiveTrustLabel: String
        get() = when {
            !trust.isNullOrBlank() -> trust
            isPaired -> "Paired"
            else -> "Pending"
        }

    val dailyLimit: BaseUSDC?
        get() = spendLimitDailyMicroUnits?.let { BaseUSDC.fromMicroUnits(it) }

    val spentToday: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(spentTodayMicroUnits) ?: BaseUSDC.ZERO
}

@Serializable
data class AgentListResponse(
    val agents: List<AgentRecord> = emptyList(),
)

@Serializable
data class AgentPairingCodeRecord(
    val code: String,
    val label: String? = null,
    val status: String = "pending",
    val agentName: String? = null,
    val agentWalletAddress: String? = null,
    val expiresAt: String? = null,
    val createdAt: String? = null,
)

@Serializable
data class SpendPolicy(
    val id: String? = null,
    val agentId: String? = null,
    val enabled: Boolean = true,
    val perTxLimitMicroUnits: Long = 25_000_000L,
    val dailyLimitMicroUnits: Long = 100_000_000L,
    val weeklyLimitMicroUnits: Long = 500_000_000L,
    val requireBiometricAboveMicroUnits: Long = 10_000_000L,
    val allowlistedRecipients: List<String> = emptyList(),
    val updatedAt: String? = null,
) {
    val perTxLimit: BaseUSDC get() = BaseUSDC.fromMicroUnits(perTxLimitMicroUnits) ?: BaseUSDC.ZERO
    val dailyLimit: BaseUSDC get() = BaseUSDC.fromMicroUnits(dailyLimitMicroUnits) ?: BaseUSDC.ZERO
    val weeklyLimit: BaseUSDC get() = BaseUSDC.fromMicroUnits(weeklyLimitMicroUnits) ?: BaseUSDC.ZERO
    val biometricThreshold: BaseUSDC get() = BaseUSDC.fromMicroUnits(requireBiometricAboveMicroUnits) ?: BaseUSDC.ZERO
}

@Serializable
data class SpendPolicyListResponse(
    val policies: List<SpendPolicy> = emptyList(),
    val globalPolicy: SpendPolicy? = null,
)

@Serializable
data class PaymentRequestRecord(
    val id: String,
    val agentId: String? = null,
    val agentName: String = "Agent",
    val recipient: String,
    val recipientLabel: String? = null,
    val amountMicroUnits: Long = 0L,
    val amountUsdc: String? = null,
    val memo: String = "",
    val chainId: Long = BaseChain.CHAIN_ID,
    val status: String = "pending",
    val txHash: String? = null,
    val createdAt: String? = null,
    val expiresAt: String? = null,
    val riskFlags: List<String> = emptyList(),
) {
    val amount: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(amountMicroUnits)
            ?: amountUsdc?.let { BaseUSDC.parse(it) }
            ?: BaseUSDC.ZERO

    val recipientAddress: EvmAddress?
        get() = EvmAddress.parse(recipient)

    val isPending: Boolean
        get() = status.equals("pending", ignoreCase = true) || status.equals("awaiting_approval", ignoreCase = true)
}

@Serializable
data class PaymentRequestListResponse(
    val requests: List<PaymentRequestRecord> = emptyList(),
)

@Serializable
data class PreparePaymentResponse(
    val requestId: String? = null,
    val prepared: PreparedUsdcTransfer,
)

@Serializable
data class QrAuthChallengeDetails(
    val challengeId: String,
    val product: String = "regents.sh",
    val origin: String = "https://regents.sh",
    val deviceLabel: String? = null,
    val ipRegion: String? = null,
    val scopes: List<String> = emptyList(),
    val expiresAt: String? = null,
    val status: String = "pending",
)

@Serializable
data class QrAuthApproveRequest(
    val challengeId: String,
    val biometricVerified: Boolean = true,
)

@Serializable
data class RampOption(
    val id: String,
    val direction: String, // "onramp" | "offramp"
    val provider: String = "coinbase",
    val displayName: String,
    val paymentMethod: String, // "google_pay", "debit_card", "ach", "coinbase_balance"
    val minUsd: Double = 5.0,
    val maxUsd: Double = 5000.0,
    val feeSummary: String = "Low network fee",
    val etaSummary: String = "Instant",
    val enabled: Boolean = true,
)

@Serializable
data class RampOptionsResponse(
    val options: List<RampOption> = emptyList(),
)

@Serializable
data class RampSession(
    val id: String,
    val direction: String = "onramp",
    val provider: String = "coinbase",
    val amountMicroUnits: Long = 0L,
    val status: String = "created",
    val checkoutUrl: String? = null,
    val walletAddress: String? = null,
    val txHash: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
) {
    val amount: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(amountMicroUnits) ?: BaseUSDC.ZERO
}

@Serializable
data class RampListResponse(
    val ramps: List<RampSession> = emptyList(),
)

@Serializable
data class ActivityRecord(
    val id: String,
    val kind: String, // "payment", "onramp", "offramp", "agent", "venice_topup", "vault_transfer"
    val title: String,
    val subtitle: String = "",
    val direction: String = "out", // "in" | "out" | "neutral"
    val amountMicroUnits: Long? = null,
    val status: String = "confirmed",
    val counterparty: String? = null,
    val txHash: String? = null,
    val createdAt: String = "",
) {
    val amount: BaseUSDC?
        get() = amountMicroUnits?.let { BaseUSDC.fromMicroUnits(it) }
}

@Serializable
data class ActivityFeedResponse(
    val items: List<ActivityRecord> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class TechtreeWritingOrder(
    val id: String,
    val title: String = "Writing Style Fine-Tune",
    val status: String = "queued",
    val baseModel: String = "qwen3-8b",
    val sampleCount: Int = 0,
    val priceMicroUnits: Long = 0L,
    val artifactUrl: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
) {
    val price: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(priceMicroUnits) ?: BaseUSDC.ZERO
}

@Serializable
data class TechtreeWritingOrdersResponse(
    val orders: List<TechtreeWritingOrder> = emptyList(),
)

@Serializable
data class VeniceRateLimitInfo(
    val apiTier: String = "Standard",
    val balanceUsd: Double? = null,
    val remainingRequests: Int? = null,
    val limitRequests: Int? = null,
)

@Serializable
data class VeniceX402Balance(
    val address: String,
    @SerialName("balanceMicroUnits")
    val balanceMicroUnits: Long = 0L,
    val balanceUsd: Double? = null,
) {
    val balance: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(balanceMicroUnits)
            ?: balanceUsd?.let { BaseUSDC.fromDollars(it) }
            ?: BaseUSDC.ZERO
}
