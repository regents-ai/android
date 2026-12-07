package com.regentslabs.mobile.core.model

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Locale

/**
 * Canonical Base Mainnet + USDC constants matching Regents iOS 3.0 and regents-mobile-server.
 */
object BaseChain {
    const val CHAIN_ID: Long = 8453L
    const val NETWORK_ID: String = "base"
    const val NETWORK_DISPLAY_NAME: String = "Base"
    const val USDC_CONTRACT: String = "0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913"
    const val USDC_SYMBOL: String = "USDC"
    const val USDC_DECIMALS: Int = 6
    const val MICRO_UNITS_PER_DOLLAR: Long = 1_000_000L
    const val EIP712_DOMAIN_NAME: String = "USD Coin"
    const val EIP712_DOMAIN_VERSION: String = "2"
    const val ERC20_TRANSFER_SELECTOR: String = "0xa9059cbb"
    const val ERC20_TRANSFER_CALLDATA_LENGTH: Int = 138
}

/**
 * Validated 20-byte EVM address (0x + 40 hex chars).
 */
@Serializable
@JvmInline
value class EvmAddress private constructor(val value: String) {

    val canonical: String
        get() = value.lowercase(Locale.US)

    val shortened: String
        get() = "${value.take(6)}…${value.takeLast(4)}"

    fun equalsIgnoreCase(other: String): Boolean = value.equals(other.trim(), ignoreCase = true)

    fun equalsIgnoreCase(other: EvmAddress): Boolean = value.equals(other.value, ignoreCase = true)

    override fun toString(): String = value

    companion object {
        private val ADDRESS_REGEX = Regex("^0x[0-9a-fA-F]{40}$")

        fun parse(raw: String?): EvmAddress? {
            val trimmed = raw?.trim().orEmpty()
            if (!ADDRESS_REGEX.matches(trimmed)) return null
            return EvmAddress(trimmed)
        }

        fun require(raw: String): EvmAddress =
            parse(raw) ?: throw IllegalArgumentException("Invalid EVM address: $raw")

        fun isValid(raw: String?): Boolean = parse(raw) != null
    }
}

/**
 * Exact 6-decimal USDC value on Base mainnet represented as integer micro-units (1_000_000 = $1.00).
 * Never uses floating-point arithmetic for ledger math or calldata encoding.
 */
@Serializable
@JvmInline
value class BaseUSDC(val microUnits: Long) : Comparable<BaseUSDC> {

    init {
        require(microUnits >= 0L) { "BaseUSDC microUnits must be non-negative: $microUnits" }
    }

    val isZero: Boolean get() = microUnits == 0L
    val isPositive: Boolean get() = microUnits > 0L

    operator fun plus(other: BaseUSDC): BaseUSDC =
        BaseUSDC(Math.addExact(microUnits, other.microUnits))

    operator fun minus(other: BaseUSDC): BaseUSDC {
        require(microUnits >= other.microUnits) {
            "Insufficient BaseUSDC: $microUnits < ${other.microUnits}"
        }
        return BaseUSDC(microUnits - other.microUnits)
    }

    fun saturatingMinus(other: BaseUSDC): BaseUSDC =
        if (microUnits <= other.microUnits) ZERO else BaseUSDC(microUnits - other.microUnits)

    override fun compareTo(other: BaseUSDC): Int = microUnits.compareTo(other.microUnits)

    fun toAtomicString(): String = microUnits.toString()

    fun toBigDecimal(): BigDecimal =
        BigDecimal.valueOf(microUnits, BaseChain.USDC_DECIMALS)

    fun formattedDollars(
        includeSymbol: Boolean = true,
        trimTrailingSubCents: Boolean = true,
    ): String {
        val whole = microUnits / BaseChain.MICRO_UNITS_PER_DOLLAR
        val frac = microUnits % BaseChain.MICRO_UNITS_PER_DOLLAR
        val wholeFormatted = String.format(Locale.US, "%,d", whole)
        val fracPadded = String.format(Locale.US, "%06d", frac)
        val fractionalPart = if (trimTrailingSubCents) {
            val trimmed = fracPadded.trimEnd('0')
            when {
                trimmed.length <= 2 -> fracPadded.substring(0, 2)
                else -> trimmed
            }
        } else {
            fracPadded
        }
        val prefix = if (includeSymbol) "$" else ""
        return "$prefix$wholeFormatted.$fractionalPart"
    }

    fun formattedWithTicker(): String = "${formattedDollars(includeSymbol = false)} ${BaseChain.USDC_SYMBOL}"

    /**
     * Encodes ERC-20 `transfer(address,uint256)` calldata (138 chars: 0xa9059cbb + 64 + 64).
     */
    fun encodeErc20TransferCalldata(recipient: EvmAddress): String {
        val paddedRecipient = recipient.canonical.removePrefix("0x").padStart(64, '0')
        val paddedAmount = microUnits.toString(16).padStart(64, '0')
        return "${BaseChain.ERC20_TRANSFER_SELECTOR}$paddedRecipient$paddedAmount"
    }

    override fun toString(): String = formattedDollars()

    companion object {
        val ZERO = BaseUSDC(0L)
        val ONE_CENT = BaseUSDC(10_000L)
        val ONE_DOLLAR = BaseUSDC(1_000_000L)
        val TEN_DOLLARS = BaseUSDC(10_000_000L)
        val TWENTY_FIVE_DOLLARS = BaseUSDC(25_000_000L)
        val FIFTY_DOLLARS = BaseUSDC(50_000_000L)
        val ONE_HUNDRED_DOLLARS = BaseUSDC(100_000_000L)
        val MAX = BaseUSDC(Long.MAX_VALUE)

        private val MAX_ATOMIC = BigInteger.valueOf(Long.MAX_VALUE)
        private val HUMAN_DECIMAL_REGEX = Regex("^\\d*(?:\\.\\d{0,6})?$")

        fun fromMicroUnits(microUnits: Long): BaseUSDC? =
            if (microUnits >= 0L) BaseUSDC(microUnits) else null

        fun fromDollars(dollars: Double): BaseUSDC? {
            if (!dollars.isFinite() || dollars < 0.0) return null
            val scaled = BigDecimal.valueOf(dollars)
                .movePointRight(BaseChain.USDC_DECIMALS)
                .setScale(0, RoundingMode.HALF_UP)
            return fromBigIntegerAtomic(scaled.toBigIntegerExact())
        }

        /**
         * Parses user-entered dollar amounts such as "12.50", "$1,234.567890", ".25", "5 USDC".
         * Rejects negative values and inputs with more than 6 decimal places to prevent silent rounding.
         */
        fun parse(raw: String?): BaseUSDC? {
            val cleaned = raw
                ?.trim()
                ?.removePrefix("$")
                ?.removeSuffix("USDC")
                ?.removeSuffix("usdc")
                ?.replace(",", "")
                ?.replace("_", "")
                ?.trim()
                .orEmpty()
            if (cleaned.isEmpty() || cleaned == ".") return null
            if (!HUMAN_DECIMAL_REGEX.matches(cleaned)) return null

            return runCatching {
                val decimal = BigDecimal(cleaned)
                if (decimal.signum() < 0) return null
                val atomic = decimal.movePointRight(BaseChain.USDC_DECIMALS).toBigIntegerExact()
                fromBigIntegerAtomic(atomic)
            }.getOrNull()
        }

        /**
         * Parses atomic integer or EIP-681 scientific notation uint256 strings (e.g., "1500000", "1.5e6", "2e6").
         */
        fun fromAtomicString(raw: String?): BaseUSDC? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.startsWith("-")) return null
            return runCatching {
                val decimal = BigDecimal(trimmed)
                if (decimal.signum() < 0) return null
                val atomic = decimal.toBigIntegerExact()
                fromBigIntegerAtomic(atomic)
            }.getOrNull()
        }

        private fun fromBigIntegerAtomic(atomic: BigInteger): BaseUSDC? {
            if (atomic < BigInteger.ZERO || atomic > MAX_ATOMIC) return null
            return BaseUSDC(atomic.longValueExact())
        }
    }
}

/**
 * Server-prepared Base USDC transfer payload returned by `POST /mobile/payment-requests/:id/prepare`.
 * Verified strictly on-device before signing.
 */
@Serializable
data class PreparedUsdcTransfer(
    val action: String,
    val chainId: Long,
    val to: String,
    val value: String,
    val data: String,
    val expectedSigner: String,
) {
    sealed interface ValidationResult {
        data class Valid(
            val recipient: EvmAddress,
            val amount: BaseUSDC,
        ) : ValidationResult

        data class Invalid(val reason: String) : ValidationResult
    }

    fun validate(
        smartAccountAddress: String,
        expectedRecipient: EvmAddress? = null,
        expectedAmount: BaseUSDC? = null,
    ): ValidationResult {
        if (action != "pay") {
            return ValidationResult.Invalid("Unexpected action '$action'; expected 'pay'.")
        }
        if (chainId != BaseChain.CHAIN_ID) {
            return ValidationResult.Invalid("Wrong chainId $chainId; Base mainnet (${BaseChain.CHAIN_ID}) is required.")
        }
        if (!to.equals(BaseChain.USDC_CONTRACT, ignoreCase = true)) {
            return ValidationResult.Invalid("Contract '$to' is not Base USDC (${BaseChain.USDC_CONTRACT}).")
        }
        if (value.trim() != "0" && value.trim() != "0x0") {
            return ValidationResult.Invalid("Native ETH value must be 0 for ERC-20 USDC transfer.")
        }
        if (!expectedSigner.equals(smartAccountAddress.trim(), ignoreCase = true)) {
            return ValidationResult.Invalid("Prepared signer '$expectedSigner' does not match active smart account.")
        }
        val normalizedData = data.trim().lowercase(Locale.US)
        if (!normalizedData.startsWith(BaseChain.ERC20_TRANSFER_SELECTOR) ||
            normalizedData.length != BaseChain.ERC20_TRANSFER_CALLDATA_LENGTH
        ) {
            return ValidationResult.Invalid("Calldata is not a canonical ERC-20 transfer(address,uint256).")
        }
        val hexPayload = normalizedData.removePrefix("0x")
        if (!hexPayload.all { it in '0'..'9' || it in 'a'..'f' }) {
            return ValidationResult.Invalid("Calldata contains non-hex characters.")
        }

        // First 32-byte word after 4-byte selector: upper 12 bytes must be zero.
        val recipientWord = hexPayload.substring(8, 72)
        if (recipientWord.substring(0, 24) != "0".repeat(24)) {
            return ValidationResult.Invalid("Recipient ABI word has non-zero padding.")
        }
        val decodedRecipient = EvmAddress.parse("0x${recipientWord.substring(24)}")
            ?: return ValidationResult.Invalid("Decoded recipient is not a valid EVM address.")

        // Second 32-byte word: uint256 micro-units (must be strictly > 0).
        val amountWord = hexPayload.substring(72, 136)
        val amountBigInt = BigInteger(amountWord, 16)
        if (amountBigInt <= BigInteger.ZERO) {
            return ValidationResult.Invalid("Transfer amount must be greater than zero.")
        }
        if (amountBigInt > BigInteger.valueOf(Long.MAX_VALUE)) {
            return ValidationResult.Invalid("Transfer amount overflows 64-bit micro-units.")
        }
        val decodedAmount = BaseUSDC(amountBigInt.longValueExact())

        if (expectedRecipient != null && !decodedRecipient.equalsIgnoreCase(expectedRecipient)) {
            return ValidationResult.Invalid(
                "Calldata recipient ${decodedRecipient.shortened} does not match expected ${expectedRecipient.shortened}."
            )
        }
        if (expectedAmount != null && decodedAmount != expectedAmount) {
            return ValidationResult.Invalid(
                "Calldata amount ${decodedAmount.formattedDollars()} does not match expected ${expectedAmount.formattedDollars()}."
            )
        }
        return ValidationResult.Valid(decodedRecipient, decodedAmount)
    }
}
