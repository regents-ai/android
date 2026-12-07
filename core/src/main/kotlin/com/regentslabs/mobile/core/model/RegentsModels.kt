package com.regentslabs.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI
import java.time.Instant
import java.util.Locale

// MARK: - Portfolio & Base Balances (/mobile/portfolio, /balances/evm, /auth/cdp-token)

@Serializable
data class CdpSessionTokenResponse(
    val token: String,
    val expiresAt: String? = null,
)

@Serializable
data class BaseWalletHoldings(
    @SerialName("wallet_address") val walletAddress: String,
    @SerialName("eth_balance") val ethBalance: String = "0",
    @SerialName("usdc_balance") val usdcBalance: String = "0",
) {
    val usdc: BaseUSDC
        get() = BaseUSDC.parse(usdcBalance) ?: BaseUSDC.ZERO
}

@Serializable
data class BasePortfolio(
    @SerialName("chain_id") val chainId: Int = BaseChain.CHAIN_ID.toInt(),
    @SerialName("block_number") val blockNumber: Long = 0L,
    val wallets: List<BaseWalletHoldings> = emptyList(),
)

@Serializable
data class MobilePortfolioResponse(
    val portfolio: BasePortfolio,
)

@Serializable
data class EvmTokenBalance(
    val token: TokenInfo = TokenInfo(),
    val amount: TokenAmount = TokenAmount(),
    val usdPrice: Double? = null,
    val usdValue: Double? = null,
) {
    @Serializable
    data class TokenInfo(
        val symbol: String? = null,
        val contractAddress: String? = null,
        val name: String? = null,
    )

    @Serializable
    data class TokenAmount(
        val amount: String = "0",
        val decimals: Int = 6,
    )
}

@Serializable
data class EvmBalancesResponse(
    val address: String,
    val network: String = BaseChain.NETWORK_ID,
    val balances: List<EvmTokenBalance> = emptyList(),
    val totalBalances: Int = 0,
)

@Serializable
data class HostedOnrampSessionResponse(
    val session: SessionUrl? = null,
    val onrampUrl: String? = null,
) {
    @Serializable
    data class SessionUrl(val onrampUrl: String)

    val resolvedUrl: String?
        get() = RampTransaction.validatedCoinbaseCheckoutUrl(session?.onrampUrl ?: onrampUrl)
}

@Serializable
data class WalletSummaryItem(
    val address: String,
    val label: String = "Wallet",
    val kind: String = "smart_account",
    val network: String = BaseChain.NETWORK_ID,
    val usdcMicroUnits: Long = 0L,
    val ethBalance: String? = null,
    val isPrimary: Boolean = false,
    val isConnectedVault: Boolean = false,
    val source: String = "privy",
) {
    val usdc: BaseUSDC get() = BaseUSDC.fromMicroUnits(usdcMicroUnits) ?: BaseUSDC.ZERO
}

// MARK: - Ramps (/mobile/ramps/*)

@Serializable
enum class RampDirection(val wire: String) {
    @SerialName("buy") BUY("buy"),
    @SerialName("sell") SELL("sell"),
}

@Serializable
enum class RampMethod(val wire: String) {
    @SerialName("coinbase") COINBASE("coinbase"),
    @SerialName("applePay") APPLE_PAY("applePay"),
}

@Serializable
enum class RampAmountSide(val wire: String) {
    @SerialName("fiat") FIAT("fiat"),
    @SerialName("crypto") CRYPTO("crypto"),
}

@Serializable
data class RampOptions(
    val currencies: List<String> = listOf("USD"),
    val paymentMethods: List<String> = listOf("CARD", "ACH_BANK_ACCOUNT", "COINBASE_BALANCE"),
    val limitsByCurrency: Map<String, Map<String, LimitRange>>? = null,
    val paymentMethodsByCurrency: Map<String, List<String>>? = null,
    val guestApplePay: Boolean = false,
) {
    @Serializable
    data class LimitRange(
        val min: String? = null,
        val max: String? = null,
    )
}

@Serializable
data class RampTransaction(
    val id: String,
    val direction: RampDirection = RampDirection.BUY,
    val method: RampMethod = RampMethod.COINBASE,
    val status: String = "awaitingCheckout",
    val amount: String = "0",
    val amountSide: RampAmountSide = RampAmountSide.FIAT,
    val currency: String = "USD",
    val country: String = "US",
    val subdivision: String? = null,
    val paymentMethod: String? = null,
    val walletAddress: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val checkoutUrl: String? = null,
    val quote: Quote? = null,
    val settlement: Quote? = null,
    val transfer: Transfer? = null,
    val providerId: String? = null,
    val userOperationHash: String? = null,
    val transactionHash: String? = null,
    val failureReason: String? = null,
    val refundAddress: String? = null,
) {
    @Serializable
    data class Quote(
        val fiatAmount: String? = null,
        val cryptoAmount: String? = null,
        val fees: String? = null,
        val fiatCurrency: String = "USD",
        val expiresAt: String? = null,
        val estimatedArrival: String? = null,
    )

    @Serializable
    data class Transfer(
        val address: String,
        val amount: String,
        val expiresAt: String,
        val currency: String,
        val network: String,
    )

    val parsedAmount: BaseUSDC
        get() = BaseUSDC.parse(settlement?.cryptoAmount ?: quote?.cryptoAmount ?: amount) ?: BaseUSDC.ZERO

    val verifiedCheckoutUrl: String?
        get() = validatedCoinbaseCheckoutUrl(checkoutUrl)

    val explorerUrl: String?
        get() = transactionHash?.takeIf { UnifiedActivityItem.isValidTxHash(it) }
            ?.let { "https://basescan.org/tx/$it" }

    /**
     * Strict sell-transfer verification matching `RampModels.swift`:
     * prevents spoofed off-ramp destination addresses, expired quotes, or wrong chains/assets.
     */
    fun transferForSigning(wallet: EvmAddress, nowEpochMs: Long = System.currentTimeMillis()): Transfer? {
        if (direction != RampDirection.SELL || status != "transferRequired" || method != RampMethod.COINBASE) return null
        if (!wallet.equalsIgnoreCase(walletAddress)) return null
        if (userOperationHash != null || transactionHash != null) return null
        val t = transfer ?: return null
        if (!t.currency.equals("USDC", ignoreCase = true) || !t.network.equals("base", ignoreCase = true)) return null
        val dest = EvmAddress.parse(t.address) ?: return null
        if (dest.equalsIgnoreCase(wallet)) return null
        if (dest.equalsIgnoreCase(BaseChain.USDC_CONTRACT)) return null
        if (dest.canonical == "0x" + "0".repeat(40)) return null
        val deadlineMs = runCatching { Instant.parse(t.expiresAt).toEpochMilli() }.getOrNull() ?: return null
        if (deadlineMs <= nowEpochMs) return null
        if (amountSide != RampAmountSide.CRYPTO) return null
        val requested = BaseUSDC.parse(amount) ?: return null
        val transferAmt = BaseUSDC.parse(t.amount) ?: return null
        if (transferAmt != requested) return null
        return t
    }

    companion object {
        fun validatedCoinbaseCheckoutUrl(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase(Locale.US) ?: return null
            if (host != "pay.coinbase.com") return null
            if (uri.port != -1 && uri.port != 443) return null
            if (uri.userInfo != null) return null
            return uri.toString()
        }
    }
}

@Serializable
data class RampActivityResponse(
    val transactions: List<RampTransaction> = emptyList(),
)

// MARK: - My Agents & SIWA Pairing (/mobile/agents*)

@Serializable
enum class AgentKind(val wire: String, val displayName: String) {
    @SerialName("muse") MUSE("muse", "Muse"),
    @SerialName("grok_bot") GROK_BOT("grok_bot", "Grok Bot"),
    @SerialName("hermes") HERMES("hermes", "Hermes"),
    @SerialName("other") OTHER("other", "Other agent"),
}

/**
 * Tolerates BOTH live `regents-mobile-server` schema (`trust`, `addedAt`, `kind`, `usdcBalance`)
 * AND alternate schema (`paired`, `createdAt`).
 */
@Serializable
data class AgentRecord(
    val id: String,
    val name: String,
    val kind: String = "other",
    val walletAddress: String = "",
    val trust: String? = null,
    val paired: Boolean? = null,
    val addedAt: String? = null,
    val createdAt: String? = null,
    val usdcBalance: String? = null,
    val description: String? = null,
    val status: String = "active",
    val spendLimitDailyMicroUnits: Long? = null,
    val spentTodayMicroUnits: Long = 0L,
) {
    val agentKind: AgentKind
        get() = AgentKind.entries.firstOrNull { it.wire.equals(kind, ignoreCase = true) } ?: AgentKind.OTHER

    val isPaired: Boolean
        get() = paired ?: (trust.equals("paired", ignoreCase = true) || trust.equals("trusted", ignoreCase = true))

    val effectiveAddedAt: String
        get() = addedAt ?: createdAt.orEmpty()

    val effectiveTrustLabel: String
        get() = when {
            trust.equals("address_only", ignoreCase = true) -> "Address only"
            isPaired -> "Paired"
            !trust.isNullOrBlank() -> trust
            else -> "Address only"
        }

    val balanceUsdc: BaseUSDC?
        get() = usdcBalance?.let { BaseUSDC.parse(it) }

    val dailyLimit: BaseUSDC?
        get() = spendLimitDailyMicroUnits?.let { BaseUSDC.fromMicroUnits(it) }

    val spentToday: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(spentTodayMicroUnits) ?: BaseUSDC.ZERO
}

@Serializable
data class AgentsListResponse(
    val agents: List<AgentRecord> = emptyList(),
    val balancesAvailable: Boolean = true,
)

@Serializable
data class SingleAgentResponse(
    val agent: AgentRecord,
)

@Serializable
data class PairingCodeIssued(
    val code: String,
    val expiresAt: String = "",
    val name: String = "",
    val kind: String = "other",
)

@Serializable
data class PairingCodeStatus(
    val status: String, // "waiting" | "needs_confirmation" | "awaiting_confirmation" | "expired" | "gone"
    val walletAddress: String? = null,
    val expiresAt: String? = null,
) {
    val isReadyToConfirm: Boolean
        get() = status.equals("needs_confirmation", ignoreCase = true) ||
            status.equals("awaiting_confirmation", ignoreCase = true)

    val isExpired: Boolean
        get() = status.equals("expired", ignoreCase = true) || status.equals("gone", ignoreCase = true)
}

// MARK: - Payment Requests (/mobile/payment-requests*)

/**
 * Matches `MobilePaymentRequest` in `RegentsModels.swift` & `server/src/paymentRequests.ts`:
 * fields `agentId`, `agentName`, `agentWallet`, `to`, `amount`, `amountRaw`, `note`, `createdAt`, `status` (`waiting|paid|declined`), `txHash`.
 */
@Serializable
data class PaymentRequestRecord(
    val id: String,
    val agentId: String = "",
    val agentName: String = "Agent",
    val agentWallet: String = "",
    val to: String = "",
    val recipient: String? = null,
    val recipientLabel: String? = null,
    val amount: String = "0",
    val amountRaw: String? = null,
    val amountMicroUnits: Long? = null,
    val note: String = "",
    val memo: String? = null,
    val createdAt: String = "",
    val status: String = "waiting", // "waiting" | "paid" | "declined"
    val txHash: String? = null,
    val riskFlags: List<String> = emptyList(),
) {
    val effectiveRecipient: String
        get() = to.ifBlank { recipient.orEmpty() }

    val recipientAddress: EvmAddress?
        get() = EvmAddress.parse(effectiveRecipient)

    val effectiveNote: String
        get() = note.ifBlank { memo.orEmpty() }

    val parsedAmount: BaseUSDC
        get() = amountMicroUnits?.let { BaseUSDC.fromMicroUnits(it) }
            ?: amountRaw?.let { BaseUSDC.fromAtomicString(it) }
            ?: BaseUSDC.parse(amount)
            ?: BaseUSDC.ZERO

    val isWaiting: Boolean
        get() = status.equals("waiting", ignoreCase = true) ||
            status.equals("pending", ignoreCase = true) ||
            status.equals("awaiting_approval", ignoreCase = true)
}

@Serializable
data class PaymentRequestListResponse(
    val requests: List<PaymentRequestRecord> = emptyList(),
)

@Serializable
data class PaymentRequestSingleResponse(
    val request: PaymentRequestRecord,
)

/**
 * Exact `PreparePaymentRequestResponse` wire envelope from `POST /mobile/payment-requests/:id/prepare`:
 * `{ "wallet_action": { "action", "chain_id", "request_id", "to", "value", "data", "expected_signer", "recipient", "amount_raw" } }`
 */
@Serializable
data class WirePreparedUsdcTransfer(
    val action: String,
    @SerialName("chain_id") val chainId: Long,
    @SerialName("request_id") val requestId: String = "",
    val to: String,
    val value: String,
    val data: String,
    @SerialName("expected_signer") val expectedSigner: String,
    val recipient: String = "",
    @SerialName("amount_raw") val amountRaw: String = "",
) {
    fun toPreparedTransfer(): PreparedUsdcTransfer = PreparedUsdcTransfer(
        action = action,
        chainId = chainId,
        to = to,
        value = value,
        data = data,
        expectedSigner = expectedSigner,
    )
}

@Serializable
data class PreparePaymentRequestResponse(
    @SerialName("wallet_action") val walletAction: WirePreparedUsdcTransfer,
)

// MARK: - Techtree First-Party Writing Model Orders (/api/v1/techtree/writing/orders)

@Serializable
data class WritingModelOrder(
    val id: String,
    val handle: String? = null,
    val product: String? = TWEET_WRITER_PRODUCT,
    val stage: String = "needsExamples",
    val quote: Quote? = null,
    val websiteURL: String? = null,
) {
    @Serializable
    data class Quote(
        val totalMinor: Int,
        val currency: String = "USD",
        val expiresAt: String = "",
    ) {
        val formattedUsd: String
            get() = String.format(Locale.US, "$%.2f", totalMinor / 100.0)
    }

    val stageLabel: String
        get() = when (stage) {
            "needsExamples" -> "Needs Examples"
            "preparingRelease" -> "Preparing Release"
            "choosePayment" -> "Choose Payment"
            "awaitingPayment" -> "Awaiting Payment"
            "paymentPending" -> "Payment Pending"
            "queued" -> "Queued"
            "training" -> "Training"
            "evaluating" -> "Evaluating"
            "ready" -> "Ready"
            "failed" -> "Failed"
            "refunded" -> "Refunded"
            "expired" -> "Expired"
            else -> "Unavailable"
        }

    /**
     * Exact canonical Techtree URL verification matching `WritingModelOrder.swift`.
     */
    fun verifiedWebsiteUrl(siteHost: String = "regents.sh"): String? {
        val raw = websiteURL ?: return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.host.equals(siteHost, ignoreCase = true)) return null
        if (uri.port != -1 || uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        val prefix = "/techtree/account/orders/"
        val path = uri.rawPath.orEmpty()
        if (!path.startsWith(prefix)) return null
        val suffix = path.removePrefix(prefix)
        if (!suffix.equals(id, ignoreCase = true)) return null
        return raw
    }

    companion object {
        const val TWEET_WRITER_PRODUCT = "tweet-writer-v5"
    }
}

@Serializable
data class WritingModelOrdersResponse(
    val orders: List<WritingModelOrder> = emptyList(),
)

// MARK: - Venice Balance & Rate Limits

@Serializable
data class VeniceAccountBalance(
    val usd: Double? = null,
    val diem: Double? = null,
    val canSpend: Boolean = true,
) {
    val usdUsdc: BaseUSDC
        get() = usd?.let { BaseUSDC.fromDollars(it) } ?: BaseUSDC.ZERO
}

@Serializable
data class VeniceTopUpTerms(
    val payTo: EvmAddress,
    val minimumAmount: BaseUSDC,
    val maxTimeoutSeconds: Int,
    val domainName: String,
    val domainVersion: String,
)

@Serializable
data class VeniceTopUpReceipt(
    val creditedUsd: Double,
    val newBalanceUsd: Double,
)
