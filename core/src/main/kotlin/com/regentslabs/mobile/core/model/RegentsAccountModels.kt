package com.regentslabs.mobile.core.model

import com.regentslabs.mobile.core.network.RegentsJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.net.URI
import java.time.Instant
import java.util.Locale

// MARK: - Unified Regents Account Summary (GET /mobile/account)

@Serializable
data class KeyfleetKeyBadge(
    val id: String,
    val label: String,
    val verified: Boolean = false,
    val fingerprint: String? = null,
) {
    val shortFingerprint: String?
        get() = fingerprint?.takeIf { it.isNotEmpty() }?.let { fp ->
            if (fp.length <= 14) fp else "${fp.take(6)}…${fp.takeLast(6)}"
        }
}

@Serializable
data class RegentsLinkedWallet(
    val address: String,
    val label: String = "Wallet",
    val kind: String = "smart_account", // smart_account | embedded | external | agent | hardware
    val chainId: Int? = BaseChain.CHAIN_ID.toInt(),
    val isPrimary: Boolean = false,
    val surface: String? = null, // "android" | "ios" | "web" | "cloak"
) {
    val shortAddress: String
        get() = EvmAddress.parse(address)?.shortened ?: address

    fun isSameAddress(other: String?): Boolean {
        if (other.isNullOrBlank()) return false
        return address.trim().equals(other.trim(), ignoreCase = true)
    }

    fun displayRoleLabel(activeSignerAddress: String? = null): String {
        val trimmedLabel = label.trim()
        val isGeneric = trimmedLabel.isEmpty() ||
            trimmedLabel.equals("Wallet", ignoreCase = true) ||
            trimmedLabel.equals("Linked Vault", ignoreCase = true) ||
            trimmedLabel.equals("Embedded Wallet", ignoreCase = true) ||
            trimmedLabel.equals("Primary Smart Account", ignoreCase = true) ||
            trimmedLabel.equals("Smart Account", ignoreCase = true)
        if (!isGeneric) return trimmedLabel
        return when {
            isSameAddress(activeSignerAddress) || surface.equals("android", ignoreCase = true) ->
                if (kind.equals("embedded", ignoreCase = true)) "Android Embedded Wallet" else "Android Wallet"
            kind.equals("smart_account", ignoreCase = true) ->
                if (surface.equals("ios", ignoreCase = true) || (!activeSignerAddress.isNullOrBlank() && !isSameAddress(activeSignerAddress))) {
                    "iOS Smart Account (CDP)"
                } else {
                    "Smart Account (CDP)"
                }
            kind.equals("embedded", ignoreCase = true) -> "Embedded Wallet"
            kind.equals("external", ignoreCase = true) -> "Web Wallet"
            kind.equals("hardware", ignoreCase = true) -> "Hardware Wallet"
            kind.equals("agent", ignoreCase = true) -> "Agent Wallet"
            else -> trimmedLabel.ifEmpty { "Linked Wallet" }
        }
    }
}

@Serializable
data class RegentsPairedDevice(
    val id: String,
    val name: String,
    val kind: String = "web", // iphone | android | cloak_mac | agent | web
    val lastSeenAt: String? = null,
    val pairedAt: String = "",
)

@Serializable
data class RegentsAccountSummary(
    val handle: String = "",
    val displayName: String? = null,
    val privyUserId: String = "",
    val email: String? = null,
    val phone: String? = null,
    val keyfleetKey: KeyfleetKeyBadge? = null,
    val primarySmartAccount: String? = null,
    val activeSignerAddress: String? = null,
    val linkedWallets: List<RegentsLinkedWallet> = emptyList(),
    val pairedDevices: List<RegentsPairedDevice> = emptyList(),
    val source: String = "local_fallback", // "regents_bridge" | "local_fallback"
) {
    val formattedHandle: String
        get() {
            val bare = handle.trim().removePrefix("@")
            return if (bare.isEmpty()) "@regent" else "@$bare"
        }

    val resolvedTitle: String
        get() = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: formattedHandle

    val hasVerifiedKeyfleetKey: Boolean
        get() = keyfleetKey?.verified == true

    val shortPrimarySmartAccount: String?
        get() = primarySmartAccount?.let { EvmAddress.parse(it)?.shortened ?: it }

    /**
     * Effective Base signing wallet on Android: strictly prefers Android's Privy Embedded EOA
     * ([activeSignerAddress]) so Android never attempts to sign on-chain with iOS's CDP Smart Account.
     */
    val resolvedSigningAddress: String?
        get() = activeSignerAddress?.takeIf { EvmAddress.parse(it) != null }
            ?: primarySmartAccount?.takeIf { EvmAddress.parse(it) != null }
            ?: linkedWallets.firstOrNull { it.kind.equals("embedded", ignoreCase = true) }?.address
            ?: linkedWallets.firstOrNull { it.isPrimary }?.address

    /**
     * Reconciles a unified server `/mobile/account` response with Android's active Privy Embedded EOA:
     * - Preserves Android's Privy Embedded EOA as [activeSignerAddress] (signing wallet on Android).
     * - Preserves cross-surface [primarySmartAccount] (e.g. iOS CDP Smart Account) without clobbering it.
     * - Merges and deduplicates [linkedWallets] across Android, iOS, and Web with clear surface labels.
     */
    fun reconcileWithAndroidSigner(
        androidEmbeddedAddress: String?,
        localFallback: RegentsAccountSummary? = null,
    ): RegentsAccountSummary {
        val validAndroid = EvmAddress.parse(androidEmbeddedAddress)?.value
        val validServerPrimary = EvmAddress.parse(primarySmartAccount)?.value
        val validFallbackPrimary = EvmAddress.parse(localFallback?.primarySmartAccount)?.value
        val effectivePrimary = validServerPrimary ?: validAndroid ?: validFallbackPrimary
        val effectiveSigner = validAndroid
            ?: EvmAddress.parse(activeSignerAddress)?.value
            ?: EvmAddress.parse(localFallback?.activeSignerAddress)?.value
            ?: effectivePrimary

        val mergedByKey = LinkedHashMap<String, RegentsLinkedWallet>()

        fun putOrEnrich(wallet: RegentsLinkedWallet) {
            val parsed = EvmAddress.parse(wallet.address) ?: return
            val key = parsed.canonical
            val isAndroidSigner = validAndroid != null && parsed.equalsIgnoreCase(validAndroid)
            val isDistinctSmartAccount = wallet.kind.equals("smart_account", ignoreCase = true) &&
                validAndroid != null &&
                !parsed.equalsIgnoreCase(validAndroid)
            val enrichedSurface = when {
                !wallet.surface.isNullOrBlank() -> wallet.surface
                isAndroidSigner -> "android"
                isDistinctSmartAccount -> "ios"
                wallet.kind.equals("external", ignoreCase = true) -> "web"
                else -> null
            }
            val normalized = wallet.copy(
                address = parsed.value,
                surface = enrichedSurface,
                label = wallet.copy(surface = enrichedSurface).displayRoleLabel(validAndroid),
                isPrimary = if (effectivePrimary != null) parsed.equalsIgnoreCase(effectivePrimary) else wallet.isPrimary,
            )
            val existing = mergedByKey[key]
            if (existing == null) {
                mergedByKey[key] = normalized
            } else {
                mergedByKey[key] = existing.copy(
                    label = if (isAndroidSigner) "Android Embedded Wallet" else existing.label,
                    kind = if (isAndroidSigner) "embedded" else existing.kind,
                    surface = existing.surface ?: normalized.surface,
                    isPrimary = existing.isPrimary || normalized.isPrimary,
                    chainId = existing.chainId ?: normalized.chainId,
                )
            }
        }

        if (validServerPrimary != null && linkedWallets.none { it.isSameAddress(validServerPrimary) }) {
            putOrEnrich(
                RegentsLinkedWallet(
                    address = validServerPrimary,
                    label = if (validAndroid != null && !validServerPrimary.equals(validAndroid, ignoreCase = true)) {
                        "iOS Smart Account (CDP)"
                    } else {
                        "Smart Account"
                    },
                    kind = "smart_account",
                    chainId = BaseChain.CHAIN_ID.toInt(),
                    isPrimary = true,
                    surface = if (validAndroid != null && !validServerPrimary.equals(validAndroid, ignoreCase = true)) "ios" else null,
                )
            )
        }

        linkedWallets.forEach(::putOrEnrich)

        if (validAndroid != null) {
            val androidIsAlsoPrimary = effectivePrimary == null || validAndroid.equals(effectivePrimary, ignoreCase = true)
            putOrEnrich(
                RegentsLinkedWallet(
                    address = validAndroid,
                    label = "Android Embedded Wallet",
                    kind = "embedded",
                    chainId = BaseChain.CHAIN_ID.toInt(),
                    isPrimary = androidIsAlsoPrimary,
                    surface = "android",
                )
            )
        }

        localFallback?.linkedWallets?.forEach { fallbackWallet ->
            val parsed = EvmAddress.parse(fallbackWallet.address)
            if (parsed != null && !mergedByKey.containsKey(parsed.canonical)) {
                putOrEnrich(fallbackWallet)
            }
        }

        return copy(
            handle = handle.ifBlank { localFallback?.handle.orEmpty() },
            displayName = displayName?.takeIf { it.isNotBlank() } ?: localFallback?.displayName,
            privyUserId = privyUserId.ifBlank { localFallback?.privyUserId.orEmpty() },
            email = email?.takeIf { it.isNotBlank() } ?: localFallback?.email,
            phone = phone?.takeIf { it.isNotBlank() } ?: localFallback?.phone,
            primarySmartAccount = effectivePrimary,
            activeSignerAddress = effectiveSigner,
            linkedWallets = mergedByKey.values.toList(),
        )
    }
}

@Serializable
data class RegentsAccountResponse(
    val account: RegentsAccountSummary,
)

// MARK: - Fail-Closed Spend Guardrails Policy (/mobile/spend-policies)

sealed interface SpendPolicyDecision {
    val wireCode: String
    val allowsAutoApprove: Boolean get() = this is AutoApprove
    val requiresBiometric: Boolean get() = this is RequireBiometric
    val isDenied: Boolean get() = this is Deny

    data class AutoApprove(val remainingDailyUsdc: BaseUSDC) : SpendPolicyDecision {
        override val wireCode: String = "auto_approve"
    }

    data class RequireBiometric(val reason: BiometricReason) : SpendPolicyDecision {
        override val wireCode: String = "require_face_id"
    }

    data class Deny(val reason: DenialReason) : SpendPolicyDecision {
        override val wireCode: String = "deny"
    }

    enum class BiometricReason(val wire: String) {
        MISSING_POLICY("missing_policy"),
        AUTO_APPROVE_DISABLED("auto_approve_disabled"),
        EXCEEDS_BIOMETRIC_THRESHOLD("exceeds_face_id_threshold"),
        EXCEEDS_DAILY_AUTO_APPROVE_LIMIT("exceeds_daily_auto_approve_limit"),
    }

    enum class DenialReason(val wire: String) {
        POLICY_PAUSED("policy_paused"),
        INVALID_AMOUNT("invalid_amount"),
        DAILY_OVERFLOW("daily_overflow"),
    }
}

@Serializable
data class RegentSpendPolicy(
    val subjectId: String = "global",
    val subjectName: String = "Global Default",
    val subjectKind: String = "agent", // "agent" | "cloak_mac"
    @SerialName("dailyAutoApproveLimitMicroUSDC") val dailyAutoApproveLimitMicroUsdc: Long = 25_000_000L,
    @SerialName("faceIdThresholdMicroUSDC") val biometricThresholdMicroUsdc: Long = 10_000_000L,
    @SerialName("spentTodayMicroUSDC") val spentTodayMicroUsdc: Long = 0L,
    val isPaused: Boolean = false,
    val updatedAt: String = "",
    val resetAt: String? = null,
) {
    val dailyAutoApproveLimit: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(dailyAutoApproveLimitMicroUsdc) ?: BaseUSDC.ZERO

    val biometricThreshold: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(biometricThresholdMicroUsdc) ?: BaseUSDC.ZERO

    val spentToday: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(spentTodayMicroUsdc) ?: BaseUSDC.ZERO

    val remainingDailyAutoApprove: BaseUSDC
        get() = dailyAutoApproveLimit.saturatingMinus(spentToday)

    val effectiveBiometricThreshold: BaseUSDC
        get() = minOf(biometricThreshold, dailyAutoApproveLimit)

    val dailyUtilizationFraction: Float
        get() = if (dailyAutoApproveLimitMicroUsdc <= 0L) {
            if (spentTodayMicroUsdc > 0L) 1f else 0f
        } else {
            (spentTodayMicroUsdc.toDouble() / dailyAutoApproveLimitMicroUsdc.toDouble()).toFloat().coerceIn(0f, 1f)
        }

    val humanRuleSummary: String
        get() = when {
            isPaused -> "Paused · All payments blocked until resumed"
            dailyAutoApproveLimit.isZero || biometricThreshold.isZero ->
                "Biometrics required on every payment · Pause anytime"
            else ->
                "Auto-approve up to ${compactDollar(dailyAutoApproveLimit)}/day · Biometrics above ${compactDollar(effectiveBiometricThreshold)} · Pause anytime"
        }

    /**
     * Fail-closed policy evaluator matching `RegentsAccountModels.swift` byte-for-byte.
     */
    fun evaluate(amount: BaseUSDC): SpendPolicyDecision {
        if (isPaused) return SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.POLICY_PAUSED)
        if (!amount.isPositive) return SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.INVALID_AMOUNT)
        if (dailyAutoApproveLimitMicroUsdc <= 0L || biometricThresholdMicroUsdc <= 0L) {
            return SpendPolicyDecision.RequireBiometric(SpendPolicyDecision.BiometricReason.AUTO_APPROVE_DISABLED)
        }
        if (amount.microUnits > biometricThresholdMicroUsdc) {
            return SpendPolicyDecision.RequireBiometric(SpendPolicyDecision.BiometricReason.EXCEEDS_BIOMETRIC_THRESHOLD)
        }
        val projected = try {
            Math.addExact(spentTodayMicroUsdc, amount.microUnits)
        } catch (_: ArithmeticException) {
            return SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.DAILY_OVERFLOW)
        }
        if (projected > dailyAutoApproveLimitMicroUsdc) {
            return SpendPolicyDecision.RequireBiometric(SpendPolicyDecision.BiometricReason.EXCEEDS_DAILY_AUTO_APPROVE_LIMIT)
        }
        return SpendPolicyDecision.AutoApprove(BaseUSDC(dailyAutoApproveLimitMicroUsdc - projected))
    }

    fun evaluateAmountString(raw: String): SpendPolicyDecision {
        if (isPaused) return SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.POLICY_PAUSED)
        val parsed = BaseUSDC.parse(raw)
            ?: return SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.INVALID_AMOUNT)
        return evaluate(parsed)
    }

    data class Preset(
        val id: String,
        val title: String,
        val subtitle: String,
        val dailyLimit: BaseUSDC,
        val biometricThreshold: BaseUSDC,
    )

    companion object {
        fun evaluateOptional(policy: RegentSpendPolicy?, amount: BaseUSDC): SpendPolicyDecision {
            if (!amount.isPositive) return SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.INVALID_AMOUNT)
            if (policy == null) {
                return SpendPolicyDecision.RequireBiometric(SpendPolicyDecision.BiometricReason.MISSING_POLICY)
            }
            return policy.evaluate(amount)
        }

        val allPresets: List<Preset> = listOf(
            Preset("always-ask", "Always Biometrics", "$0 auto-approve", BaseUSDC.ZERO, BaseUSDC.ZERO),
            Preset("cautious-5", "$5 / day", "Biometrics above $5", BaseUSDC(5_000_000L), BaseUSDC(5_000_000L)),
            Preset("everyday-25", "$25 / day", "Biometrics above $10", BaseUSDC(25_000_000L), BaseUSDC(10_000_000L)),
            Preset("active-100", "$100 / day", "Biometrics above $25", BaseUSDC(100_000_000L), BaseUSDC(25_000_000L)),
        )

        private fun compactDollar(amount: BaseUSDC): String =
            if (amount.microUnits % BaseChain.MICRO_UNITS_PER_DOLLAR == 0L) {
                "$${amount.microUnits / BaseChain.MICRO_UNITS_PER_DOLLAR}"
            } else {
                amount.formattedDollars()
            }
    }
}

@Serializable
data class SpendPoliciesListResponse(
    val policies: List<RegentSpendPolicy> = emptyList(),
)

@Serializable
data class SpendPolicySingleResponse(
    val policy: RegentSpendPolicy,
)

@Serializable
data class UpdateSpendPolicyRequest(
    val subjectId: String,
    val subjectName: String,
    val subjectKind: String,
    @SerialName("dailyAutoApproveLimitMicroUSDC") val dailyAutoApproveLimitMicroUsdc: Long,
    @SerialName("faceIdThresholdMicroUSDC") val biometricThresholdMicroUsdc: Long,
    val isPaused: Boolean,
) {
    companion object {
        fun from(policy: RegentSpendPolicy) = UpdateSpendPolicyRequest(
            subjectId = policy.subjectId,
            subjectName = policy.subjectName,
            subjectKind = policy.subjectKind,
            dailyAutoApproveLimitMicroUsdc = policy.dailyAutoApproveLimitMicroUsdc,
            biometricThresholdMicroUsdc = policy.biometricThresholdMicroUsdc,
            isPaused = policy.isPaused,
        )
    }
}

// MARK: - Unified Activity Ledger (/mobile/activity) & OWASP-Safe CSV/JSON Export

@Serializable
data class UnifiedActivityItem(
    val id: String,
    val kind: String = "payment_request", // "onramp" | "offramp" | "payment_request" | "refill"
    val title: String,
    val subtitle: String? = null,
    val status: String = "pending", // "pending" | "complete" | "failed" | "declined" | "expired"
    val direction: String = "out", // "in" | "out"
    val amountUSDC: String = "0.00",
    val amountMicroUSDC: Long? = null,
    val counterparty: String? = null,
    val txHash: String? = null,
    val baseScanUrl: String? = null,
    val timestamp: String = "",
) {
    val parsedAmount: BaseUSDC?
        get() = amountMicroUSDC?.let { BaseUSDC.fromMicroUnits(it) } ?: BaseUSDC.parse(amountUSDC)

    val isInbound: Boolean
        get() = direction.equals("in", ignoreCase = true) || direction.equals("inbound", ignoreCase = true)

    val formattedSignedAmount: String
        get() {
            val amt = parsedAmount?.formattedDollars() ?: "$$amountUSDC"
            return if (isInbound) "+$amt" else "−$amt"
        }

    val verifiedBaseScanUrl: String?
        get() = baseScanUrl?.let { validatedBaseScanUrl(it) }
            ?: txHash?.takeIf { isValidTxHash(it) }?.let { "https://basescan.org/tx/$it" }

    companion object {
        fun isValidTxHash(hash: String): Boolean {
            if (hash.length != 66 || (!hash.startsWith("0x") && !hash.startsWith("0X"))) return false
            return hash.substring(2).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }

        fun validatedBaseScanUrl(raw: String): String? {
            val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase(Locale.US) ?: return null
            if (host != "basescan.org" && host != "www.basescan.org") return null
            if (uri.userInfo != null || (uri.port != -1 && uri.port != 443)) return null
            val parts = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
            if (parts.size != 2 || parts[0] != "tx" || !isValidTxHash(parts[1])) return null
            return uri.toString()
        }

        fun mergeLocal(
            ramps: List<RampTransaction>,
            requests: List<PaymentRequestRecord>,
        ): List<UnifiedActivityItem> {
            val merged = mutableListOf<UnifiedActivityItem>()
            for (ramp in ramps) {
                val status = when (ramp.status) {
                    "complete" -> "complete"
                    "failed" -> "failed"
                    "expired" -> "expired"
                    else -> "pending"
                }
                val isBuy = ramp.direction == RampDirection.BUY
                merged += UnifiedActivityItem(
                    id = "ramp:${ramp.id.lowercase(Locale.US)}",
                    kind = if (isBuy) "onramp" else "offramp",
                    title = if (isBuy) "Coinbase Deposit" else "Coinbase Cash Out",
                    subtitle = "Coinbase · Base",
                    status = status,
                    direction = if (isBuy) "in" else "out",
                    amountUSDC = ramp.settlement?.cryptoAmount ?: ramp.quote?.cryptoAmount ?: ramp.amount,
                    amountMicroUSDC = ramp.parsedAmount.microUnits,
                    counterparty = EvmAddress.parse(ramp.walletAddress)?.shortened ?: ramp.walletAddress,
                    txHash = ramp.transactionHash,
                    baseScanUrl = ramp.explorerUrl,
                    timestamp = ramp.createdAt,
                )
            }
            for (req in requests) {
                val status = when {
                    req.status.equals("paid", true) -> "complete"
                    req.status.equals("declined", true) -> "declined"
                    else -> "pending"
                }
                merged += UnifiedActivityItem(
                    id = "req:${req.id}",
                    kind = "payment_request",
                    title = req.agentName,
                    subtitle = req.effectiveNote.ifBlank { "Agent Base USDC request" },
                    status = status,
                    direction = "out",
                    amountUSDC = req.parsedAmount.formattedDollars(includeSymbol = false),
                    amountMicroUSDC = req.parsedAmount.microUnits,
                    counterparty = req.recipientAddress?.shortened ?: req.effectiveRecipient,
                    txHash = req.txHash,
                    baseScanUrl = req.txHash?.takeIf { isValidTxHash(it) }?.let { "https://basescan.org/tx/$it" },
                    timestamp = req.createdAt,
                )
            }
            return merged.sortedWith(
                compareByDescending<UnifiedActivityItem> {
                    runCatching { Instant.parse(it.timestamp).toEpochMilli() }.getOrDefault(Long.MIN_VALUE)
                }.thenBy { it.id }
            )
        }
    }
}

@Serializable
data class UnifiedActivityPage(
    val items: List<UnifiedActivityItem> = emptyList(),
    val nextCursor: String? = null,
)

/**
 * Exact 12-column RFC 4180 CRLF CSV exporter with OWASP formula-injection neutralization,
 * matching `/mobile/activity?format=csv` and `UnifiedActivityExporter` in `RegentsAccountModels.swift`.
 */
object UnifiedActivityExporter {
    val csvColumns: List<String> = listOf(
        "id",
        "timestamp",
        "kind",
        "direction",
        "status",
        "title",
        "subtitle",
        "amountUSDC",
        "amountMicroUSDC",
        "counterparty",
        "txHash",
        "baseScanUrl",
    )

    private val FORMULA_TRIGGERS = setOf('=', '+', '-', '@', '\t', '\r')
    private val prettyJson = RegentsJson.pretty

    fun exportCsv(items: List<UnifiedActivityItem>): String {
        val rows = ArrayList<String>(items.size + 1)
        rows += csvColumns.joinToString(",")
        for (item in items) {
            val fields = listOf(
                item.id,
                item.timestamp,
                item.kind,
                item.direction,
                item.status,
                item.title,
                item.subtitle.orEmpty(),
                item.amountUSDC,
                item.amountMicroUSDC?.toString().orEmpty(),
                item.counterparty.orEmpty(),
                item.txHash.orEmpty(),
                item.verifiedBaseScanUrl.orEmpty(),
            )
            rows += fields.joinToString(",") { sanitizeCsvField(it) }
        }
        return rows.joinToString("\r\n") + "\r\n"
    }

    fun sanitizeCsvField(raw: String): String {
        val normalized = raw.replace("\r\n", "\n")
        val needsNeutralize = normalized.isNotEmpty() && (
            normalized.first() in FORMULA_TRIGGERS ||
                normalized.dropWhile { it == ' ' || it == '\n' }.firstOrNull() in FORMULA_TRIGGERS
            )
        val safe = if (needsNeutralize) "'$normalized" else normalized
        val needsQuotes = safe.contains(',') ||
            safe.contains('"') ||
            safe.contains('\n') ||
            safe.contains('\r') ||
            normalized.startsWith(" ") ||
            normalized.endsWith(" ")
        return if (needsQuotes) {
            "\"${safe.replace("\"", "\"\"")}\""
        } else {
            safe
        }
    }

    fun exportJson(items: List<UnifiedActivityItem>): String {
        @Serializable
        data class ExportEnvelope(
            val exportedAt: String,
            val count: Int,
            val items: List<UnifiedActivityItem>,
        )
        return prettyJson.encodeToString(
            ExportEnvelope(
                exportedAt = Instant.now().toString(),
                count = items.size,
                items = items,
            )
        )
    }
}

// MARK: - QR Sign-In & Device-Link Approval (/mobile/qr-auth/*)

@Serializable
data class RegentQrSignInChallenge(
    val challengeId: String,
    val target: String = "regents_web", // "regents_web" | "cloak_mac"
    val origin: String = "https://regents.sh",
    val deviceName: String? = null,
    val locationHint: String? = null,
    val expiresAt: String = "",
    val status: String = "pending", // "pending" | "approved" | "denied" | "expired"
    val approvedAt: String? = null,
) {
    val isCloakTarget: Boolean
        get() = target.equals("cloak_mac", ignoreCase = true)

    val displayTitle: String
        get() = if (isCloakTarget) "Cloak Desktop Sign-In" else "regents.sh Web Sign-In"

    fun isExpired(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (status.equals("expired", ignoreCase = true)) return true
        val expMs = runCatching { Instant.parse(expiresAt).toEpochMilli() }.getOrNull() ?: return false
        return nowEpochMs >= expMs
    }

    fun canRespond(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        status.equals("pending", ignoreCase = true) && !isExpired(nowEpochMs)
}

@Serializable
data class QrAuthChallengeResponse(
    val challenge: RegentQrSignInChallenge,
)

@Serializable
data class QrAuthApproveRequest(
    val challengeId: String,
    val decision: String = "approve", // "approve" | "deny"
    val deviceName: String? = null,
    val biometricVerified: Boolean = true,
)

@Serializable
data class QrAuthApproveResponse(
    val challenge: RegentQrSignInChallenge,
    val linkedDevice: RegentsPairedDevice? = null,
)

// MARK: - Universal Privacy Mode 4-Subsystem State Machine (1:1 with iOS)

@Serializable
enum class RegentPrivacySubsystem(
    val title: String,
    val subtitle: String,
) {
    BALANCE_SHIELD(
        title = "Balance Privacy Shield",
        subtitle = "Hide Base USDC, agent balances, and Venice credits on screen.",
    ),
    APP_SWITCHER_CURTAIN(
        title = "App Switcher Curtain",
        subtitle = "Enable FLAG_SECURE screenshot protection and require biometric lock.",
    ),
    WIDGET_MASKING(
        title = "Mask Home Screen Widgets",
        subtitle = "Replace widget figures with •••• on your Android home screen.",
    ),
    CLOAK_LOCAL_ONLY(
        title = "Local-Only AI Routing",
        subtitle = "Keep chats on-device or paired Cloak Desktop; block remote cloud AI.",
    ),
}

/**
 * Pure, serializable state machine matching `RegentUniversalPrivacyState` in `RegentsAccountModels.swift`:
 * Turning Master ON snapshots individual preferences and activates all 4 shields;
 * turning Master OFF restores the baseline while keeping any manually overridden subsystems intact.
 */
@Serializable
data class RegentUniversalPrivacyState(
    val isMasterEnabled: Boolean = false,
    val hideBalances: Boolean = false,
    val appSwitcherCurtain: Boolean = false,
    val maskWidgets: Boolean = false,
    val cloakLocalOnly: Boolean = false,
    val savedBaseline: Baseline? = null,
    val overriddenSubsystems: Set<RegentPrivacySubsystem> = emptySet(),
) {
    @Serializable
    data class Baseline(
        val hideBalances: Boolean,
        val appSwitcherCurtain: Boolean,
        val maskWidgets: Boolean,
        val cloakLocalOnly: Boolean,
    )

    fun isEnabled(subsystem: RegentPrivacySubsystem): Boolean = when (subsystem) {
        RegentPrivacySubsystem.BALANCE_SHIELD -> hideBalances
        RegentPrivacySubsystem.APP_SWITCHER_CURTAIN -> appSwitcherCurtain
        RegentPrivacySubsystem.WIDGET_MASKING -> maskWidgets
        RegentPrivacySubsystem.CLOAK_LOCAL_ONLY -> cloakLocalOnly
    }

    val activeCount: Int
        get() = RegentPrivacySubsystem.entries.count { isEnabled(it) }

    val hasCustomOverrides: Boolean
        get() = isMasterEnabled && overriddenSubsystems.isNotEmpty()

    val allowedConnectionsPolicy: AllowedConnectionsPolicy
        get() = if (cloakLocalOnly) AllowedConnectionsPolicy.LOCAL_ONLY else AllowedConnectionsPolicy.CLOUD_ALLOWED

    val statusSummary: String
        get() = when {
            isMasterEnabled && overriddenSubsystems.isEmpty() && activeCount == 4 -> "All 4 shields active"
            isMasterEnabled -> "$activeCount of 4 shields active · Custom override"
            activeCount == 0 -> "Standard posture"
            else -> "$activeCount of 4 shields active"
        }

    fun withMasterEnabled(enabled: Boolean): RegentUniversalPrivacyState {
        if (enabled == isMasterEnabled) return this
        return if (enabled) {
            RegentUniversalPrivacyState(
                isMasterEnabled = true,
                hideBalances = true,
                appSwitcherCurtain = true,
                maskWidgets = true,
                cloakLocalOnly = true,
                savedBaseline = Baseline(
                    hideBalances = hideBalances,
                    appSwitcherCurtain = appSwitcherCurtain,
                    maskWidgets = maskWidgets,
                    cloakLocalOnly = cloakLocalOnly,
                ),
                overriddenSubsystems = emptySet(),
            )
        } else {
            val base = savedBaseline
            RegentUniversalPrivacyState(
                isMasterEnabled = false,
                hideBalances = if (base == null) false else if (RegentPrivacySubsystem.BALANCE_SHIELD in overriddenSubsystems) hideBalances else base.hideBalances,
                appSwitcherCurtain = if (base == null) false else if (RegentPrivacySubsystem.APP_SWITCHER_CURTAIN in overriddenSubsystems) appSwitcherCurtain else base.appSwitcherCurtain,
                maskWidgets = if (base == null) false else if (RegentPrivacySubsystem.WIDGET_MASKING in overriddenSubsystems) maskWidgets else base.maskWidgets,
                cloakLocalOnly = if (base == null) false else if (RegentPrivacySubsystem.CLOAK_LOCAL_ONLY in overriddenSubsystems) cloakLocalOnly else base.cloakLocalOnly,
                savedBaseline = null,
                overriddenSubsystems = emptySet(),
            )
        }
    }

    fun withSubsystem(subsystem: RegentPrivacySubsystem, enabled: Boolean): RegentUniversalPrivacyState {
        val next = when (subsystem) {
            RegentPrivacySubsystem.BALANCE_SHIELD -> copy(hideBalances = enabled)
            RegentPrivacySubsystem.APP_SWITCHER_CURTAIN -> copy(appSwitcherCurtain = enabled)
            RegentPrivacySubsystem.WIDGET_MASKING -> copy(maskWidgets = enabled)
            RegentPrivacySubsystem.CLOAK_LOCAL_ONLY -> copy(cloakLocalOnly = enabled)
        }
        return if (next.isMasterEnabled) {
            val updatedOverrides = if (!enabled) next.overriddenSubsystems + subsystem else next.overriddenSubsystems - subsystem
            if (next.activeCount == 0) {
                next.copy(isMasterEnabled = false, savedBaseline = null, overriddenSubsystems = emptySet())
            } else {
                next.copy(overriddenSubsystems = updatedOverrides)
            }
        } else if (next.activeCount == RegentPrivacySubsystem.entries.size) {
            next.copy(isMasterEnabled = true, overriddenSubsystems = emptySet())
        } else {
            next
        }
    }
}
