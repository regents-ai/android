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

    val isZeroAddress: Boolean
        get() = canonical == ZERO_ADDRESS

    val isUsdcContract: Boolean
        get() = equalsIgnoreCase(BaseChain.USDC_CONTRACT)

    /**
     * Returns true if the address is all-lowercase, all-uppercase, or has a valid EIP-55 Keccak-256 checksum.
     * Catches single-character typos in mixed-case addresses before funds are sent.
     */
    val hasValidEip55Checksum: Boolean
        get() {
            val hex = value.removePrefix("0x")
            val hasUpper = hex.any { it in 'A'..'F' }
            val hasLower = hex.any { it in 'a'..'f' }
            if (!hasUpper || !hasLower) return true
            val hash = keccak256Hex(hex.lowercase(Locale.US))
            for (i in 0 until 40) {
                val c = hex[i]
                if (c in '0'..'9') continue
                val nibble = Character.digit(hash[i], 16)
                val shouldBeUpper = nibble >= 8
                if (shouldBeUpper && c !in 'A'..'F') return false
                if (!shouldBeUpper && c !in 'a'..'f') return false
            }
            return true
        }

    /**
     * Validates this address as a safe Base USDC transfer recipient.
     * Returns a user-facing refusal reason if unsafe, or null if valid.
     */
    fun validateTransferRecipient(
        sender: EvmAddress? = null,
        requireValidMixedCaseChecksum: Boolean = true,
    ): String? = when {
        isZeroAddress -> "Cannot send Base USDC to the zero burn address (0x0000…0000)."
        isUsdcContract -> "Cannot send Base USDC to the USDC token contract itself."
        sender != null && equalsIgnoreCase(sender) -> "Recipient address matches your own active wallet."
        requireValidMixedCaseChecksum && !hasValidEip55Checksum ->
            "Invalid mixed-case EIP-55 address checksum. Verify the recipient address carefully."
        else -> null
    }

    fun equalsIgnoreCase(other: String): Boolean = value.equals(other.trim(), ignoreCase = true)

    fun equalsIgnoreCase(other: EvmAddress): Boolean = value.equals(other.value, ignoreCase = true)

    override fun toString(): String = value

    companion object {
        const val ZERO_ADDRESS = "0x0000000000000000000000000000000000000000"
        private val ADDRESS_REGEX = Regex("^0x[0-9a-fA-F]{40}$")

        fun parse(raw: String?): EvmAddress? {
            val trimmed = raw?.trim().orEmpty()
            if (!ADDRESS_REGEX.matches(trimmed)) return null
            return EvmAddress(trimmed)
        }

        fun require(raw: String): EvmAddress =
            parse(raw) ?: throw IllegalArgumentException("Invalid EVM address: $raw")

        fun isValid(raw: String?): Boolean = parse(raw) != null

        /** Pure-Kotlin Keccak-256 (original Ethereum padding 0x01) for EIP-55 checksum validation. */
        internal fun keccak256Hex(ascii: String): String {
            val input = ascii.toByteArray(Charsets.US_ASCII)
            val rate = 136
            val state = LongArray(25)
            val paddedLen = ((input.size / rate) + 1) * rate
            val padded = ByteArray(paddedLen)
            System.arraycopy(input, 0, padded, 0, input.size)
            padded[input.size] = 0x01
            padded[paddedLen - 1] = (padded[paddedLen - 1].toInt() or 0x80).toByte()

            var offset = 0
            while (offset < paddedLen) {
                for (i in 0 until rate / 8) {
                    var lane = 0L
                    for (b in 0 until 8) {
                        lane = lane or ((padded[offset + i * 8 + b].toLong() and 0xFFL) shl (8 * b))
                    }
                    state[i] = state[i] xor lane
                }
                keccakF1600(state)
                offset += rate
            }
            val out = StringBuilder(64)
            for (i in 0 until 4) {
                val lane = state[i]
                for (b in 0 until 8) {
                    val v = ((lane ushr (8 * b)) and 0xFFL).toInt()
                    out.append("0123456789abcdef"[v ushr 4])
                    out.append("0123456789abcdef"[v and 0x0F])
                }
            }
            return out.toString()
        }

        private val KECCAK_RC = longArrayOf(
            0x0000000000000001L, 0x0000000000008082L, -0x7fffffffffff7f76L, -0x7fffffff7fff8000L,
            0x000000000000808bL, 0x0000000080000001L, -0x7fffffff7fff7f7fL, -0x7fffffffffff7ff7L,
            0x000000000000008aL, 0x0000000000000088L, 0x0000000080008009L, 0x000000008000000aL,
            0x000000008000808bL, -0x7fffffffffffff75L, -0x7fffffffffff7f77L, -0x7fffffffffff7ffdL,
            -0x7fffffffffff7ffeL, -0x7fffffffffffff80L, 0x000000000000800aL, -0x7fffffff7ffffff6L,
            -0x7fffffff7fff7f7fL, -0x7fffffffffff7f80L, 0x0000000080000001L, -0x7fffffff7fff7ff8L,
        )
        private val KECCAK_ROTC = intArrayOf(
            1, 3, 6, 10, 15, 21, 28, 36, 45, 55, 2, 14, 27, 41, 56, 8, 25, 43, 62, 18, 39, 61, 20, 44,
        )
        private val KECCAK_PILN = intArrayOf(
            10, 7, 11, 17, 18, 3, 5, 16, 8, 21, 24, 4, 15, 23, 19, 13, 12, 2, 20, 14, 22, 9, 6, 1,
        )

        private fun keccakF1600(st: LongArray) {
            val bc = LongArray(5)
            for (round in 0 until 24) {
                for (i in 0 until 5) bc[i] = st[i] xor st[i + 5] xor st[i + 10] xor st[i + 15] xor st[i + 20]
                for (i in 0 until 5) {
                    val t = bc[(i + 4) % 5] xor java.lang.Long.rotateLeft(bc[(i + 1) % 5], 1)
                    var j = 0
                    while (j < 25) {
                        st[j + i] = st[j + i] xor t
                        j += 5
                    }
                }
                var t = st[1]
                for (i in 0 until 24) {
                    val j = KECCAK_PILN[i]
                    bc[0] = st[j]
                    st[j] = java.lang.Long.rotateLeft(t, KECCAK_ROTC[i])
                    t = bc[0]
                }
                var j = 0
                while (j < 25) {
                    for (i in 0 until 5) bc[i] = st[j + i]
                    for (i in 0 until 5) st[j + i] = st[j + i] xor (bc[(i + 1) % 5].inv() and bc[(i + 2) % 5])
                    j += 5
                }
                st[0] = st[0] xor KECCAK_RC[round]
            }
        }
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

    fun saturatingPlus(other: BaseUSDC): BaseUSDC {
        val sum = BigInteger.valueOf(microUnits).add(BigInteger.valueOf(other.microUnits))
        return if (sum > MAX_ATOMIC) MAX else BaseUSDC(sum.longValueExact())
    }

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

    /**
     * Plain machine-readable decimal string with NO thousands separators (e.g. `"1000.00"`, `"12.505"`),
     * safe for API request bodies and wire payloads (never sends `"1,000.00"`).
     */
    fun toPlainDecimalString(trimTrailingSubCents: Boolean = true): String {
        val whole = microUnits / BaseChain.MICRO_UNITS_PER_DOLLAR
        val frac = microUnits % BaseChain.MICRO_UNITS_PER_DOLLAR
        val fracPadded = String.format(Locale.US, "%06d", frac)
        val fractionalPart = if (trimTrailingSubCents) {
            val trimmed = fracPadded.trimEnd('0')
            if (trimmed.length <= 2) fracPadded.substring(0, 2) else trimmed
        } else {
            fracPadded
        }
        return "$whole.$fractionalPart"
    }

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
        private val US_THOUSANDS_WITH_DOT_REGEX = Regex("^\\d{1,3}(?:,\\d{3})+(?:\\.\\d{0,6})?$")
        private val EU_THOUSANDS_WITH_COMMA_REGEX = Regex("^\\d{1,3}(?:\\.\\d{3})+,\\d{0,6}$")
        private val MULTI_COMMA_THOUSANDS_REGEX = Regex("^\\d{1,3}(?:,\\d{3}){2,}$")
        private val SINGLE_DECIMAL_COMMA_REGEX = Regex("^\\d*,\\d{1,6}$")
        private const val MAX_ATOMIC_INPUT_LENGTH = 64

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
         * Parses user-entered dollar amounts such as "12.50", "12,50" (European decimal comma),
         * "$1,234.567890", "1.234,50", ".25", "5 USDC".
         * Rejects negative values, ambiguous single-comma 3-digit grouping like "1,250" (could mean
         * 1.250 or 1250), and inputs with more than 6 decimal places to prevent silent rounding.
         */
        fun parse(raw: String?): BaseUSDC? {
            val stripped = raw
                ?.trim()
                ?.removePrefix("$")
                ?.removeSuffix("USDC")
                ?.removeSuffix("usdc")
                ?.replace("_", "")
                ?.trim()
                .orEmpty()
            if (stripped.isEmpty() || stripped.length > MAX_ATOMIC_INPUT_LENGTH) return null

            val normalized = normalizeDecimalSeparators(stripped) ?: return null
            if (normalized.isEmpty() || normalized == ".") return null
            if (!HUMAN_DECIMAL_REGEX.matches(normalized)) return null

            return runCatching {
                val decimal = BigDecimal(normalized)
                if (decimal.signum() < 0) return null
                val atomic = decimal.movePointRight(BaseChain.USDC_DECIMALS).toBigIntegerExact()
                fromBigIntegerAtomic(atomic)
            }.getOrNull()
        }

        private fun normalizeDecimalSeparators(input: String): String? {
            val hasComma = input.contains(',')
            val hasDot = input.contains('.')
            if (!hasComma) return input

            if (hasDot) {
                val lastComma = input.lastIndexOf(',')
                val lastDot = input.lastIndexOf('.')
                return when {
                    lastComma < lastDot && US_THOUSANDS_WITH_DOT_REGEX.matches(input) ->
                        input.replace(",", "")
                    lastDot < lastComma && EU_THOUSANDS_WITH_COMMA_REGEX.matches(input) ->
                        input.replace(".", "").replace(',', '.')
                    else -> null
                }
            }

            // Only commas, no dots:
            val commaCount = input.count { it == ',' }
            if (commaCount > 1) {
                // Multi-group thousands like "1,000,000"
                return if (MULTI_COMMA_THOUSANDS_REGEX.matches(input)) input.replace(",", "") else null
            }

            // Single comma with no dot:
            if (!SINGLE_DECIMAL_COMMA_REGEX.matches(input)) return null
            val before = input.substringBefore(',')
            val after = input.substringAfter(',')
            // Treat "12,50", "1,5", "0,25", "0,125", "12,3456" as decimal comma;
            // reject ambiguous "1,250" (non-zero integer + exactly 3 digits after single comma) so we never 1000x a user's send.
            if (after.length == 3 && before.isNotEmpty() && before != "0") return null
            return input.replace(',', '.')
        }

        /**
         * Parses atomic integer or EIP-681 scientific notation uint256 strings (e.g., "1500000", "1.5e6", "2e6").
         * Strictly bounds string length and exponent magnitude BEFORE materializing BigInteger so crafted
         * inputs like `1e20000000` fail immediately in O(1) time without freezing the UI thread.
         */
        fun fromAtomicString(raw: String?): BaseUSDC? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.length > MAX_ATOMIC_INPUT_LENGTH || trimmed.startsWith("-")) return null
            return runCatching {
                val decimal = BigDecimal(trimmed)
                if (decimal.signum() < 0) return null
                // Long.MAX_VALUE has 19 decimal digits; bound scale & integer digits before toBigIntegerExact().
                val scale = decimal.scale()
                val integerDigits = decimal.precision() - scale
                if (scale < -20 || scale > 20 || integerDigits > 20) return null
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
