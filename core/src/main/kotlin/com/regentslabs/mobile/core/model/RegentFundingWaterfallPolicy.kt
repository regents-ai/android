package com.regentslabs.mobile.core.model

import kotlinx.serialization.Serializable

/**
 * Deterministic funding waterfall policy matching Regents iOS 3.0.
 *
 * Given a target Base USDC payment or Venice x402 top-up amount, checks:
 * 1. Active Regents smart account Base USDC balance
 * 2. Connected external / Cloak desktop vaults (Base USDC)
 * 3. Hosted Onramp (Google Pay / Debit Card / ACH / Coinbase balance)
 */
object RegentFundingWaterfallPolicy {

    @Serializable
    data class VaultCandidate(
        val id: String,
        val label: String,
        val address: EvmAddress,
        val baseUsdcBalance: BaseUSDC,
        val source: String,
    )

    @Serializable
    sealed interface FundingPlan {
        @Serializable
        data class Ready(
            val required: BaseUSDC,
            val available: BaseUSDC,
        ) : FundingPlan

        @Serializable
        data class TransferFromVault(
            val required: BaseUSDC,
            val currentSmartAccountBalance: BaseUSDC,
            val shortfall: BaseUSDC,
            val recommendedVault: VaultCandidate,
            val coversFullShortfall: Boolean,
        ) : FundingPlan

        @Serializable
        data class FundViaOnramp(
            val required: BaseUSDC,
            val currentSmartAccountBalance: BaseUSDC,
            val shortfall: BaseUSDC,
            val suggestedTopUpAmount: BaseUSDC,
        ) : FundingPlan
    }

    fun evaluate(
        required: BaseUSDC,
        smartAccountBalance: BaseUSDC,
        connectedVaults: List<VaultCandidate>,
    ): FundingPlan {
        if (smartAccountBalance >= required) {
            return FundingPlan.Ready(required = required, available = smartAccountBalance)
        }
        val shortfall = required - smartAccountBalance

        val fullCoverageVault = connectedVaults
            .filter { it.baseUsdcBalance >= shortfall }
            .maxByOrNull { it.baseUsdcBalance }
        if (fullCoverageVault != null) {
            return FundingPlan.TransferFromVault(
                required = required,
                currentSmartAccountBalance = smartAccountBalance,
                shortfall = shortfall,
                recommendedVault = fullCoverageVault,
                coversFullShortfall = true,
            )
        }

        val partialVault = connectedVaults
            .filter { it.baseUsdcBalance.isPositive }
            .maxByOrNull { it.baseUsdcBalance }
        if (partialVault != null) {
            return FundingPlan.TransferFromVault(
                required = required,
                currentSmartAccountBalance = smartAccountBalance,
                shortfall = shortfall,
                recommendedVault = partialVault,
                coversFullShortfall = false,
            )
        }

        // Round suggested onramp up to nearest $5 minimum ($10 floor for smooth hosted checkout),
        // saturating safely at BaseUSDC.MAX so extreme shortfalls never overflow Long.
        val minOnramp = BaseUSDC.TEN_DOLLARS
        val step = 5_000_000L
        val quotient = shortfall.microUnits / step
        val remainder = shortfall.microUnits % step
        val roundedDollars = when {
            remainder == 0L -> shortfall.microUnits
            quotient >= Long.MAX_VALUE / step -> Long.MAX_VALUE
            else -> (quotient + 1L) * step
        }
        val suggested = BaseUSDC(maxOf(minOnramp.microUnits, roundedDollars))

        return FundingPlan.FundViaOnramp(
            required = required,
            currentSmartAccountBalance = smartAccountBalance,
            shortfall = shortfall,
            suggestedTopUpAmount = suggested,
        )
    }
}
