package com.regentslabs.mobile.core.model

import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.qr.LanHostValidator
import com.regentslabs.mobile.core.security.CloakRedactionGuard
import com.regentslabs.mobile.core.security.SecretTripwire
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.Locale
import java.util.UUID

// MARK: - Cross-Platform Cloak Desktop Identity & Bonjour / NSD TXT Record

@Serializable
enum class CloakDesktopPlatform(
    val wire: String,
    val label: String,
    val shortLabel: String,
) {
    MACOS("macos", "macOS", "Mac"),
    WINDOWS("windows", "Windows", "Win"),
    LINUX("linux", "Linux", "Linux"),
    UNKNOWN("unknown", "Desktop", "Desktop");

    companion object {
        fun parse(raw: String?): CloakDesktopPlatform? = when (raw?.trim()?.lowercase(Locale.US)) {
            "macos", "darwin", "mac" -> MACOS
            "windows", "win", "win32" -> WINDOWS
            "linux" -> LINUX
            "unknown" -> UNKNOWN
            else -> null
        }
    }
}

@Serializable
data class CloakBonjourTxtRecord(
    val version: Int = 2,
    val protocolName: String = "cloak-handoff",
    val deviceName: String,
    val fingerprint: String,
    val tailscaleOrigin: String? = null,
    val capabilities: Set<String> = emptySet(),
    val platform: CloakDesktopPlatform? = null,
) {
    companion object {
        private val FP_REGEX = Regex("^[0-9a-fA-F]{16}$")

        fun isValidFingerprint(fp: String?): Boolean = fp != null && FP_REGEX.matches(fp.trim())

        fun parse(attributes: Map<String, String>): CloakBonjourTxtRecord? {
            val proto = attributes["proto"]?.trim() ?: return null
            if (proto != "cloak-handoff") return null
            val device = attributes["device"]?.trim().orEmpty()
            val fp = attributes["fp"]?.trim()?.lowercase(Locale.US).orEmpty()
            if (device.isEmpty() || !isValidFingerprint(fp)) return null
            val version = attributes["v"]?.trim()?.toIntOrNull() ?: 2
            val ts = attributes["ts"]?.trim()?.takeIf { LanHostValidator.isTailscaleHttpsUrl(it) }
            val caps = attributes["caps"].orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            val platform = CloakDesktopPlatform.parse(attributes["os"] ?: attributes["platform"])
            return CloakBonjourTxtRecord(version, proto, device, fp, ts, caps, platform)
        }
    }
}

@Serializable
data class CloakPairedDevice(
    val deviceId: String = UUID.randomUUID().toString(),
    val deviceName: String,
    val endpointUrl: String,
    val tailscaleUrl: String? = null,
    val bonjourServiceName: String? = null,
    val platform: String = "unknown",
    val cloakVersion: String? = null,
    val fingerprint: String? = null,
    val confirmed: Boolean = true,
    val capabilities: List<String> = emptyList(),
    val pairedAtEpochMs: Long,
    val lastSeenEpochMs: Long = pairedAtEpochMs,
    val activeTransport: String = "lan",
) {
    val resolvedPlatform: CloakDesktopPlatform
        get() = CloakDesktopPlatform.parse(platform) ?: CloakDesktopPlatform.UNKNOWN
}

// MARK: - Cloak Local Wallets Summary (`GET /v1/wallets/summary`, HMAC-SHA256 Verified)

@Serializable
data class CloakBoundlessWalletSummary(
    val status: String = "not_created",
    val chainID: Int = 4217,
    val network: String = "Tempo",
    val asset: String = "USDC.e",
    val depositAddress: String? = null,
    val walletBalanceMicroUSD: Long = 0L,
    val activeDepositMicroUSD: Long = 0L,
    val totalMicroUSD: Long = 0L,
    val canRefill: Boolean = false,
) {
    val totalUsdc: BaseUSDC get() = BaseUSDC.fromMicroUnits(totalMicroUSD) ?: BaseUSDC.ZERO
}

@Serializable
data class CloakSurplusWalletSummary(
    val status: String = "not_created",
    val billingMode: String = "wallet",
    val chainID: Int = 8453,
    val network: String = "Base",
    val asset: String = "USDC",
    val depositAddress: String? = null,
    val walletBalanceMicroUSD: Long = 0L,
    val apiCreditMicroUSD: Long = 0L,
    val totalMicroUSD: Long = 0L,
    val canRefill: Boolean = false,
) {
    val totalUsdc: BaseUSDC get() = BaseUSDC.fromMicroUnits(totalMicroUSD) ?: BaseUSDC.ZERO
}

@Serializable
data class CloakVeniceWalletSummary(
    val status: String = "not_created",
    val billingMode: String = "wallet",
    val chainID: Int = 8453,
    val network: String = "Base",
    val asset: String = "USDC",
    val depositAddress: String? = null,
    val walletBalanceMicroUSD: Long = 0L,
    val usdCreditMicroUSD: Long = 0L,
    val diemCreditMicroUSD: Long = 0L,
    val totalMicroUSD: Long = 0L,
    val canRefill: Boolean = false,
) {
    val totalUsdc: BaseUSDC get() = BaseUSDC.fromMicroUnits(totalMicroUSD) ?: BaseUSDC.ZERO
}

@Serializable
data class CloakArcWalletSummary(
    val status: String = "not_created",
    val chainID: Int = 5042,
    val network: String = "Arc",
    val asset: String = "USDC",
    val depositAddress: String? = null,
    val erc20BalanceMicroUSD: Long = 0L,
    val gatewayBalanceMicroUSD: Long = 0L,
    val totalMicroUSD: Long = 0L,
    val pendingCCTPBurns: Int = 0,
    val bridgeAvailable: Boolean = true,
    val canRefill: Boolean = true,
) {
    val totalUsdc: BaseUSDC get() = BaseUSDC.fromMicroUnits(totalMicroUSD) ?: BaseUSDC.ZERO
}

@Serializable
data class CloakShieldedWalletSummary(
    val status: String = "not_configured",
    val network: String = "Ethereum",
    val chainID: Int = 1,
    val torPosture: String = "offline",
    val noteCount: Int = 0,
    val shieldedBalanceText: String? = null,
    val isAvailable: Boolean = false,
)

@Serializable
data class CloakRefillTarget(
    val rail: String, // "surplus" | "venice" | "boundless" | "arc"
    val title: String,
    val network: String,
    val asset: String,
    val chainId: Int,
    val depositAddress: EvmAddress,
    val currentBalance: BaseUSDC,
    val deviceName: String,
) {
    val supportsDirectBaseUsdcRefill: Boolean
        get() = chainId == BaseChain.CHAIN_ID.toInt()
}

@Serializable
data class CloakWalletSummaryItem(
    val id: String,
    val label: String,
    val address: String,
    val chain: String = BaseChain.NETWORK_ID,
    val usdcMicroUnits: Long = 0L,
    val balanceFormatted: String? = null,
    val backedUpInVault: Boolean = true,
) {
    val usdc: BaseUSDC
        get() = BaseUSDC.fromMicroUnits(usdcMicroUnits)
            ?: balanceFormatted?.let { BaseUSDC.parse(it) }
            ?: BaseUSDC.ZERO
}

/**
 * Exact wire-compatible Cloak v2 `GET /v1/wallets/summary` payload matching `CloakLocalWalletsSummary`
 * in `CloakCompanionModels.swift` (with all 5 rails + backward compatibility for flat `wallets` arrays).
 */
@Serializable
data class CloakWalletsSummaryResponse(
    val version: Int = 1,
    val generatedAt: String = "",
    val deviceName: String = "Cloak Desktop",
    val securityProfile: String = "localOnly",
    val totalSpendableMicroUSD: Long = 0L,
    val formattedTotalUSD: String = "$0.00",
    val isLowBalance: Boolean = false,
    val boundless: CloakBoundlessWalletSummary? = null,
    val surplus: CloakSurplusWalletSummary? = null,
    val venice: CloakVeniceWalletSummary? = null,
    val arc: CloakArcWalletSummary? = null,
    val shielded: CloakShieldedWalletSummary? = null,
    val aztec: CloakAztecWalletSummary? = null,
    val wallets: List<CloakWalletSummaryItem> = emptyList(),
    val signatureVerified: Boolean = false,
    val fetchedAtEpochMs: Long = 0L,
) {
    val totalSpendableUsdc: BaseUSDC
        get() = if (totalSpendableMicroUSD > 0L) {
            BaseUSDC(totalSpendableMicroUSD)
        } else {
            wallets.fold(BaseUSDC.ZERO) { acc, w -> acc.saturatingPlus(w.usdc) }
        }

    val refillTargets: List<CloakRefillTarget>
        get() = buildList {
            surplus?.takeIf { it.canRefill }?.depositAddress?.let { EvmAddress.parse(it) }?.let { addr ->
                add(CloakRefillTarget("surplus", "Cloak Surplus", surplus.network, surplus.asset, surplus.chainID, addr, surplus.totalUsdc, deviceName))
            }
            venice?.takeIf { it.canRefill }?.depositAddress?.let { EvmAddress.parse(it) }?.let { addr ->
                add(CloakRefillTarget("venice", "Cloak Venice", venice.network, venice.asset, venice.chainID, addr, venice.totalUsdc, deviceName))
            }
            boundless?.takeIf { it.canRefill }?.depositAddress?.let { EvmAddress.parse(it) }?.let { addr ->
                add(CloakRefillTarget("boundless", "Cloak Boundless", boundless.network, boundless.asset, boundless.chainID, addr, boundless.totalUsdc, deviceName))
            }
            arc?.takeIf { it.canRefill }?.depositAddress?.let { EvmAddress.parse(it) }?.let { addr ->
                add(CloakRefillTarget("arc", "Cloak Arc Bridge", arc.network, arc.asset, arc.chainID, addr, arc.totalUsdc, deviceName))
            }
        }

    val primaryBaseRefillTarget: CloakRefillTarget?
        get() = refillTargets.firstOrNull { it.supportsDirectBaseUsdcRefill }

    fun redactionViolations(): List<String> {
        val fields = listOf(
            deviceName,
            formattedTotalUSD,
            boundless?.depositAddress.orEmpty(),
            surplus?.depositAddress.orEmpty(),
            venice?.depositAddress.orEmpty(),
            arc?.depositAddress.orEmpty(),
            shielded?.shieldedBalanceText.orEmpty(),
        ) + wallets.flatMap { listOf(it.label, it.address) }
        return fields.flatMap { CloakRedactionGuard.findViolations(it) } +
            aztec?.redactionViolations().orEmpty()
    }
}

// MARK: - Remote Biometric Approvals (`GET /v1/approvals/pending`, `POST /v1/approvals/:id/decision`)

@Serializable
enum class CloakRemoteApprovalKind(
    val wire: String,
    val label: String,
    val isPrivateMoneyRail: Boolean,
) {
    ARC_BRIDGE("arc_bridge", "Arc Cross-Rail Bridge", false),
    SHIELDED_WITHDRAWAL("shielded_withdrawal", "Shielded Withdrawal", true),
    SPEND_CAP_OVERRIDE("spend_cap_override", "Daily Cap Override", false),
    WALLET_TRANSFER("wallet_transfer", "Local Wallet Transfer", false),
    RAILGUN_SHIELDED("railgun_shielded", "RAILGUN Shielded", true),
    PRIVACY_POOLS_V2("privacy_pools_v2", "Privacy Pools v2", true),
    ZKAPI_CREDENTIAL("zkapi_credential", "zkAPI Anon Credential", true),
    PQ_FRAME_TX("pq_frame_tx", "Post-Quantum Frame", true),
    TASKMARKET_ACTION("taskmarket_action", "Taskmarket Action", false),
    AGENT_HOME_PROPOSAL("agent_home_proposal", "Agent Home Proposal", false),
    ERC7730_CLEAR_SIGN("erc7730_clear_sign", "ERC-7730 Clear-Sign", false),
    SAFE_EXEC_TX("safe_exec_tx", "Safe v1.4.1 Execution", false),
    ALLOWANCE_REVOKE("allowance_revoke", "ERC-20 Allowance Revoke", false),
    ARKHAI_DEAL("arkhai_deal", "Arkhai GPU Deal", false),
    SECRETS_BROKER_LEASE("secrets_broker_lease", "Secrets & SSH Lease", false),
    SECRET_TRIPWIRE("secret_tripwire", "Privacy Shield Tripwire", false),
    AZTEC_ZKTLS_FUND("aztec_zktls_fund", "Aztec zkTLS Funding", true),
    AZTEC_ZKTLS_CLAIM("aztec_zktls_claim", "Aztec zkTLS Claim", true),
    UNKNOWN("unknown", "Unknown Desktop Action", false);

    val isClearSignWalletAction: Boolean
        get() = this == ERC7730_CLEAR_SIGN || this == SAFE_EXEC_TX || this == ALLOWANCE_REVOKE

    val isAztecZkTlsAction: Boolean
        get() = this == AZTEC_ZKTLS_FUND || this == AZTEC_ZKTLS_CLAIM

    companion object {
        fun parse(raw: String?): CloakRemoteApprovalKind =
            entries.firstOrNull { it != UNKNOWN && it.wire.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

@Serializable
data class CloakApprovalClearSignField(
    val label: String,
    val value: String,
)

@Serializable
data class CloakApprovalClearSignMetadata(
    val intentLabel: String = "",
    val protocolName: String? = null,
    val contractAddress: String? = null,
    val chainId: Long? = null,
    val isUnlimitedApproval: Boolean = false,
    val isUpgradeableProxy: Boolean = false,
    val zodiacDailyCapSummary: String? = null,
    val clearSignGuardHash: String? = null,
    val warnings: List<String> = emptyList(),
    val fields: List<CloakApprovalClearSignField> = emptyList(),
) {
    val requiresExplicitRiskAck: Boolean
        get() = isUnlimitedApproval || isUpgradeableProxy || warnings.isNotEmpty()

    val shortGuardHash: String?
        get() = clearSignGuardHash?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            if (raw.length <= 18) raw else "${raw.take(12)}…${raw.takeLast(6)}"
        }

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(intentLabel, protocolName, contractAddress, zodiacDailyCapSummary)
            .forEach { addAll(CloakRedactionGuard.findViolations(it)) }
        warnings.forEach { addAll(CloakRedactionGuard.findViolations(it)) }
        fields.forEach { f ->
            addAll(CloakRedactionGuard.findViolations(f.label))
            addAll(CloakRedactionGuard.findViolations(f.value))
        }
        clearSignGuardHash?.trim()?.takeIf { it.isNotEmpty() }?.let { guardHash ->
            val validPrefixed = CloakApprovalBindingV3.isValidSha256PrefixedDigest(guardHash)
            val validBare = BARE_HEX_64_REGEX.matches(guardHash)
            if (!validPrefixed && !validBare) {
                addAll(CloakRedactionGuard.findViolations(guardHash))
                add("Invalid clearSignGuardHash format.")
            }
        }
    }

    companion object {
        private val BARE_HEX_64_REGEX = Regex("^(0x)?[0-9a-fA-F]{64}$")
    }
}

@Serializable
data class CloakApprovalAgentHomeMetadata(
    val packName: String? = null,
    val proposingAgent: String? = null,
    val targetAgent: String? = null,
    val proposalHash: String? = null,
    val fileCount: Int? = null,
    val excerpt: String? = null,
) {
    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(packName, proposingAgent, targetAgent, excerpt)
            .forEach { addAll(CloakRedactionGuard.findViolations(it)) }
        proposalHash?.trim()?.takeIf { it.isNotEmpty() }?.let { hash ->
            if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(hash) && !HEX_64_REGEX.matches(hash)) {
                addAll(CloakRedactionGuard.findViolations(hash))
                add("Invalid Agent Home proposalHash format.")
            }
        }
    }

    companion object {
        private val HEX_64_REGEX = Regex("^[0-9a-fA-F]{64}$")
    }
}

@Serializable
data class CloakApprovalPrivacyMetadata(
    val protocolBadge: String? = null,
    val aspStatus: String? = null,
    val aspRoot: String? = null,
    val proofCommitment: String? = null,
    val relayerFeeFormatted: String? = null,
    val pqScheme: String? = null,
    val frameNonce: Long? = null,
    val torRouted: Boolean? = null,
    val spendGuardrailCap: String? = null,
    val formalModelRef: String? = null,
) {
    val isAspPending: Boolean
        get() = aspStatus?.trim()?.equals("pending", ignoreCase = true) == true

    val isAspVerified: Boolean
        get() = aspStatus?.trim()?.equals("verified", ignoreCase = true) == true

    val shortAspRoot: String?
        get() = shortenHex(aspRoot)

    val shortProofCommitment: String?
        get() = shortenHex(proofCommitment)

    companion object {
        private fun shortenHex(raw: String?): String? {
            val v = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (v.length <= 16) return v
            return "${v.take(10)}…${v.takeLast(6)}"
        }
    }
}

@Serializable
enum class CloakApprovalStage(val wire: String) {
    CLAIM_OR_FUND("claimOrFund"),
    FINAL_PUBLISH("finalPublish"),
    EXECUTE("execute"),
    CONFIGURE("configure");

    companion object {
        fun parse(raw: String?): CloakApprovalStage? = entries.firstOrNull { it.wire == raw?.trim() }
    }
}

@Serializable
enum class CloakDeviceGrantScope(val wire: String) {
    APPROVALS_SIGN("approvals:sign"),
    CONTROL_LOCKDOWN("control:lockdown"),
    WORK_MONITOR("work:monitor"),
    CHAT_MESH("chat:mesh"),
    GUARDIAN_BACKUP("guardian:backup"),
}

@Serializable
enum class CloakRemoteCommandDeliveryState(val wire: String) {
    QUEUED_LOCALLY("queued_locally"),
    SENT("sent"),
    DELIVERED("delivered"),
    ACKNOWLEDGED("acknowledged"),
    EXECUTED("executed"),
    UNREACHABLE_PENDING_CONNECTIVITY("unreachable_pending_connectivity"),
    EXPIRED("expired"),
    REJECTED_EPOCH_DRIFT("rejected_epoch_drift"),
}

/**
 * Minimal-info push wakeup payload carried over FCM. Structurally omits amounts, destinations,
 * titles, and prompts; Android pulls full signed ApprovalBindingV3 details directly from Desktop.
 */
@Serializable
data class CloakMinimalPushWakeupPayload(
    val type: String = "cloak_proposal_pending",
    val deviceFingerprint: String,
    val proposalId: String,
    val urgency: String = "normal",
)

/**
 * Exact-effect RFC 8785 JCS approval binding matching Rust `approval_contract::ApprovalBindingV3`,
 * Go `handoff/companion.go`, and iOS `CloakApprovalBindingV3` byte-for-byte.
 */
@Serializable
data class CloakApprovalBindingV3(
    val schemaVersion: Int = 3,
    val approvalId: String,
    val operationKind: String,
    val stage: String,
    val destination: String,
    val artifactOrArgsSha256: String,
    val maxCostMicroUsd: Long,
    val currency: String,
    val expiresAtRfc3339: String,
    val policyEpoch: Long,
    val postureHash: String,
    val challengeNonce: String,
    val approvingPrincipalId: String,
    val approvingDeviceId: String,
) {
    fun canonicalJcsString(): String {
        fun esc(s: String): String = buildString {
            append('"')
            for (ch in s) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append("\\u%04x".format(Locale.US, ch.code)) else append(ch)
                }
            }
            append('"')
        }
        return buildString {
            append('{')
            append("\"approvalId\":").append(esc(approvalId.lowercase(Locale.US)))
            append(",\"approvingDeviceId\":").append(esc(approvingDeviceId))
            append(",\"approvingPrincipalId\":").append(esc(approvingPrincipalId))
            append(",\"artifactOrArgsSha256\":").append(esc(artifactOrArgsSha256))
            append(",\"challengeNonce\":").append(esc(challengeNonce))
            append(",\"currency\":").append(esc(currency))
            append(",\"destination\":").append(esc(destination))
            append(",\"expiresAtRfc3339\":").append(esc(expiresAtRfc3339))
            append(",\"maxCostMicroUsd\":").append(maxCostMicroUsd)
            append(",\"operationKind\":").append(esc(operationKind))
            append(",\"policyEpoch\":").append(policyEpoch)
            append(",\"postureHash\":").append(esc(postureHash))
            append(",\"schemaVersion\":").append(schemaVersion)
            append(",\"stage\":").append(esc(stage))
            append('}')
        }
    }

    fun canonicalJcsBytes(): ByteArray = canonicalJcsString().toByteArray(Charsets.UTF_8)

    fun canonicalSha256(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(canonicalJcsBytes())
        return "sha256:" + digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    /**
     * Fail-closed structural validation matching iOS `CloakApprovalBindingV3.validate()` and Rust
     * `approval_contract::ApprovalBindingV3`. Returns `null` when valid or a clear error string.
     */
    fun validate(): String? = when {
        schemaVersion != 3 -> "ApprovalBindingV3 requires schemaVersion 3."
        approvalId.isBlank() -> "ApprovalBindingV3 missing approvalId."
        operationKind.trim().let { it.isEmpty() || it.equals(CloakRemoteApprovalKind.UNKNOWN.wire, ignoreCase = true) } ->
            "ApprovalBindingV3 requires a recognized operationKind."
        CloakApprovalStage.parse(stage) == null ->
            "ApprovalBindingV3 requires a recognized stage (claimOrFund, finalPublish, execute, or configure)."
        !isValidSha256PrefixedDigest(artifactOrArgsSha256) ->
            "ApprovalBindingV3 requires a valid sha256:<64-lowercase-hex> artifactOrArgsSha256 digest."
        !isValidSha256PrefixedDigest(postureHash) ->
            "ApprovalBindingV3 requires a valid sha256:<64-lowercase-hex> postureHash digest."
        maxCostMicroUsd < 0L -> "ApprovalBindingV3 maxCostMicroUsd cannot be negative."
        currency.isBlank() -> "ApprovalBindingV3 missing currency."
        expiresAtRfc3339.trim().let { it.isEmpty() || runCatching { Instant.parse(it) }.isFailure } ->
            "ApprovalBindingV3 requires a valid RFC 3339 expiresAt timestamp."
        policyEpoch < 0L -> "ApprovalBindingV3 policyEpoch cannot be negative."
        challengeNonce.isBlank() -> "ApprovalBindingV3 missing challengeNonce."
        approvingDeviceId.isBlank() -> "ApprovalBindingV3 missing approvingDeviceId."
        else -> null
    }

    companion object {
        private val SHA256_LOWER_HEX_REGEX = Regex("^sha256:[0-9a-f]{64}$")

        fun isValidSha256PrefixedDigest(value: String): Boolean = SHA256_LOWER_HEX_REGEX.matches(value)
    }
}

@Serializable
data class CloakPendingApproval(
    val id: String,
    val kind: String = "wallet_transfer",
    val title: String,
    val summary: String = "",
    val detail: String = "",
    val amountMicroUSD: Long = 0L,
    val formattedAmount: String? = null,
    val sourceRail: String = "",
    val destinationRail: String? = null,
    val destinationAddress: String? = null,
    val reason: String = "",
    val deviceName: String = "Cloak Desktop",
    val status: String = "pending",
    val createdAt: String? = null,
    val expiresAt: String? = null,
    val challengeNonce: String = "",
    val privacyMetadata: CloakApprovalPrivacyMetadata? = null,
    val clearSignMetadata: CloakApprovalClearSignMetadata? = null,
    val agentHomeMetadata: CloakApprovalAgentHomeMetadata? = null,
    val aztecZkTlsMetadata: CloakApprovalAztecZkTlsMetadata? = null,
    val schemaVersion: Int? = null,
    val stage: String? = null,
    val artifactOrArgsSha256: String? = null,
    val currency: String? = null,
    val policyEpoch: Long? = null,
    val postureHash: String? = null,
    val approvingPrincipalId: String? = null,
) {
    val resolvedKind: CloakRemoteApprovalKind
        get() = CloakRemoteApprovalKind.parse(kind)

    val isPrivateMoneyRail: Boolean
        get() = resolvedKind.isPrivateMoneyRail

    val isClearSignWalletAction: Boolean
        get() = resolvedKind.isClearSignWalletAction

    val isAztecZkTlsAction: Boolean
        get() = resolvedKind.isAztecZkTlsAction

    val requiresExplicitRiskAck: Boolean
        get() = isAztecZkTlsAction || clearSignMetadata?.requiresExplicitRiskAck == true

    val isBindingV3: Boolean
        get() = schemaVersion == 3

    val shortArtifactSha256: String?
        get() = artifactOrArgsSha256?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            if (raw.length <= 22) raw else "${raw.take(15)}…${raw.takeLast(6)}"
        }

    val shortPostureHash: String?
        get() = postureHash?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            if (raw.length <= 22) raw else "${raw.take(15)}…${raw.takeLast(6)}"
        }

    /**
     * Pre-biometric fail-closed check for ApprovalBindingV3 requests. Returns `null` when
     * the approval is not v3 or when every mandatory v3 binding field is valid.
     */
    val bindingV3ValidationError: String?
        get() {
            if (schemaVersion != 3) return null
            if (id.isBlank()) return "ApprovalBindingV3 missing approvalId."
            if (resolvedKind == CloakRemoteApprovalKind.UNKNOWN) return "ApprovalBindingV3 requires a recognized operationKind."
            val trimmedStage = stage?.trim().orEmpty()
            if (CloakApprovalStage.parse(trimmedStage) == null) {
                return "ApprovalBindingV3 missing or invalid stage."
            }
            val epoch = policyEpoch
            if (epoch == null || epoch < 0L) {
                return "ApprovalBindingV3 missing valid policyEpoch."
            }
            val trimmedArtifactSha = artifactOrArgsSha256?.trim().orEmpty()
            if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(trimmedArtifactSha)) {
                return "ApprovalBindingV3 requires a valid sha256:<64-lowercase-hex> artifactOrArgsSha256 digest."
            }
            val trimmedPostureHash = postureHash?.trim().orEmpty()
            if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(trimmedPostureHash)) {
                return "ApprovalBindingV3 requires a valid sha256:<64-lowercase-hex> postureHash digest."
            }
            val trimmedExpiresAt = expiresAt?.trim().orEmpty()
            if (trimmedExpiresAt.isEmpty() || runCatching { Instant.parse(trimmedExpiresAt) }.isFailure) {
                return "ApprovalBindingV3 requires a valid RFC 3339 expiresAt timestamp."
            }
            if (challengeNonce.isBlank()) {
                return "ApprovalBindingV3 missing challengeNonce."
            }
            if (amountMicroUSD < 0L) {
                return "ApprovalBindingV3 maxCostMicroUsd cannot be negative."
            }
            return null
        }

    /**
     * Constructs the exact RFC 8785 JCS [CloakApprovalBindingV3] matching Cloak Desktop
     * `handoff/companion.go` (`serveApprovals` -> `approvalBindingV3`).
     * Returns `null` fail-closed if any mandatory v3 binding field is missing or malformed.
     */
    fun toApprovalBindingV3(approvingDeviceId: String): CloakApprovalBindingV3? {
        if (bindingV3ValidationError != null) return null
        val trimmedId = id.trim()
        val trimmedKind = kind.trim()
        val trimmedStage = stage?.trim().orEmpty()
        val trimmedArtifactSha = artifactOrArgsSha256?.trim().orEmpty()
        val trimmedExpiresAt = expiresAt?.trim().orEmpty()
        val epoch = policyEpoch ?: return null
        val trimmedPostureHash = postureHash?.trim().orEmpty()
        val trimmedNonce = challengeNonce.trim()
        val trimmedPrincipal = approvingPrincipalId?.trim().orEmpty()
        val trimmedDeviceId = approvingDeviceId.trim()
        if (trimmedDeviceId.isEmpty()) return null
        val rawRail = destinationRail.orEmpty()
        val rawAddr = destinationAddress?.trim().orEmpty()
        val resolvedDestination = if (rawAddr.isNotEmpty()) "$rawRail:$rawAddr" else rawRail
        val resolvedCurrency = currency?.trim()?.takeIf { it.isNotEmpty() } ?: "USD"
        val binding = CloakApprovalBindingV3(
            schemaVersion = 3,
            approvalId = trimmedId,
            operationKind = trimmedKind,
            stage = trimmedStage,
            destination = resolvedDestination,
            artifactOrArgsSha256 = trimmedArtifactSha,
            maxCostMicroUsd = amountMicroUSD,
            currency = resolvedCurrency,
            expiresAtRfc3339 = trimmedExpiresAt,
            policyEpoch = epoch,
            postureHash = trimmedPostureHash,
            challengeNonce = trimmedNonce,
            approvingPrincipalId = trimmedPrincipal,
            approvingDeviceId = trimmedDeviceId,
        )
        return binding.takeIf { it.validate() == null }
    }

    fun redactionViolations(): List<String> = buildList {
        clearSignMetadata?.let { addAll(it.redactionViolations()) }
        agentHomeMetadata?.let { addAll(it.redactionViolations()) }
        aztecZkTlsMetadata?.let { addAll(it.redactionViolations()) }
    }

    val effectiveDetail: String
        get() = summary.ifBlank { detail.ifBlank { reason } }

    val amount: BaseUSDC?
        get() = if (amountMicroUSD > 0L) BaseUSDC(amountMicroUSD) else formattedAmount?.let { BaseUSDC.parse(it) }

    fun isExpired(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (status.equals("expired", ignoreCase = true) || status.equals("cancelled", ignoreCase = true)) return true
        val exp = expiresAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return false
        return exp <= nowEpochMs
    }

    /**
     * Canonical formatted amount derived from `amountMicroUSD` whenever present (never trusting free-text
     * `formattedAmount` alone if both exist and disagree). Preserves fiat currency symbol for EUR/GBP.
     */
    val displayAmountText: String?
        get() {
            if (amountMicroUSD <= 0L) return formattedAmount
            val numeric = BaseUSDC(amountMicroUSD).formattedDollars().removePrefix("$")
            return when (currency?.trim()?.uppercase(Locale.US)) {
                "EUR" -> "€$numeric EUR"
                "GBP" -> "£$numeric GBP"
                else -> "$$numeric"
            }
        }

    val hasAmountMismatch: Boolean
        get() {
            if (amountMicroUSD <= 0L || formattedAmount.isNullOrBlank()) return false
            val expectedSymbol = when (currency?.trim()?.uppercase(Locale.US)) {
                "EUR" -> "€"
                "GBP" -> "£"
                else -> "$"
            }
            val trimmed = formattedAmount.trim()
            val leadingSymbol = when {
                trimmed.startsWith("$") -> "$"
                trimmed.startsWith("€") -> "€"
                trimmed.startsWith("£") -> "£"
                else -> null
            }
            if (leadingSymbol != null && leadingSymbol != expectedSymbol) return true
            // Strip matching fiat symbol & optional trailing ticker (e.g. "€100.00 EUR", "£50.00 GBP", "$5.00 USDC")
            val numericToken = trimmed
                .removePrefix(expectedSymbol)
                .trim()
                .substringBefore(' ')
            val parsed = BaseUSDC.parse(numericToken) ?: return true
            return parsed.microUnits != amountMicroUSD
        }

    /**
     * Fail-closed Pillar 3 mobile guardrails:
     * - Blocks unknown approval kinds instead of disguising them as wallet transfers.
     * - Blocks mismatched `formattedAmount` vs `amountMicroUSD` (prevents $5,000 shown as $5).
     * - Blocks malformed ApprovalBindingV3 requests BEFORE biometrics or slider enablement.
     * - Blocks Privacy Pools v2 unless Association Set (ASP) root is explicitly `"verified"`.
     * - Blocks Post-Quantum Frame transactions unless `torRouted == true`.
     */
    val safetyBlockReason: String?
        get() = when {
            resolvedKind == CloakRemoteApprovalKind.UNKNOWN ->
                "Blocked: Unrecognized Cloak Desktop approval type ('$kind'). Update Regents Mobile before approving."
            hasAmountMismatch ->
                "Blocked: Approval display amount ('$formattedAmount') does not match canonical amount (${displayAmountText ?: BaseUSDC(amountMicroUSD).formattedDollars()})."
            bindingV3ValidationError != null ->
                "Blocked: $bindingV3ValidationError Refresh from Cloak Desktop before approving."
            resolvedKind == CloakRemoteApprovalKind.PRIVACY_POOLS_V2 && privacyMetadata?.isAspVerified != true ->
                "Blocked: Privacy Pools v2 Association Set (ASP) root is not verified (status: ${privacyMetadata?.aspStatus ?: "missing"})."
            resolvedKind == CloakRemoteApprovalKind.PQ_FRAME_TX && privacyMetadata?.torRouted != true ->
                "Blocked: Post-quantum Frame transactions require confirmed Tor routing."
            isAztecZkTlsAction && aztecZkTlsMetadata == null ->
                "Blocked: Aztec zkTLS approval is missing required verification metadata."
            isAztecZkTlsAction && aztecZkTlsMetadata?.isPreviewSafeNetwork != true ->
                "Blocked: Aztec Mainnet is locked until audited — only Aztec Sandbox and Aztec Testnet preview approvals are allowed."
            isAztecZkTlsAction && aztecZkTlsMetadata?.resolvedNetwork?.requiresTor == true && aztecZkTlsMetadata.torRouted != true ->
                "Blocked: Aztec Testnet zkTLS approvals require confirmed Tor routing."
            isAztecZkTlsAction && aztecZkTlsMetadata?.localProofVerified != true ->
                "Blocked: Verify the local Revolut zkTLS payment proof on this device before approving."
            aztecZkTlsMetadata?.redactionViolations()?.isNotEmpty() == true ->
                "Blocked: Sensitive banking or secret material detected in Aztec zkTLS approval metadata."
            else -> null
        }
}

@Serializable
data class CloakPendingApprovalsResponse(
    val approvals: List<CloakPendingApproval> = emptyList(),
)

@Serializable
data class CloakRemoteApprovalDecisionRequest(
    val decision: String, // "approved" | "rejected"
    val challengeNonce: String,
    val biometricVerified: Boolean,
    val decidedByDevice: String,
    val signature: String? = null,
    val signaturePayloadVersion: Int = 2,
    val approvingDeviceId: String? = null,
    val expectedPolicyEpoch: Long? = null,
    val note: String? = null,
) {
    init {
        require(!(decision == "approved" && !biometricVerified)) {
            "Biometric verification is required before approving a Cloak Desktop action."
        }
        require(challengeNonce.isNotBlank()) { "Missing approval challenge nonce." }
    }

    companion object {
        const val APPROVAL_SIGNATURE_PREFIX = "p256-der-base64:"

        fun canonicalSigningPayloadV3(
            binding: CloakApprovalBindingV3,
            decision: String,
        ): ByteArray = ("v3|${decision.trim().lowercase(Locale.US)}|${binding.canonicalJcsString()}")
            .toByteArray(Charsets.UTF_8)

        fun verifyEcdsaP256BindingV3Signature(
            signatureHeader: String?,
            binding: CloakApprovalBindingV3,
            decision: String,
            publicKey: java.security.PublicKey,
        ): Boolean = verifyEcdsaP256Payload(
            signatureHeader = signatureHeader,
            payload = canonicalSigningPayloadV3(binding, decision),
            publicKey = publicKey,
        )

        fun canonicalSigningPayload(
            approvalId: String,
            challengeNonce: String,
            decision: String,
        ): ByteArray = "${approvalId.trim().lowercase(Locale.US)}|${challengeNonce.trim()}|${decision.trim().lowercase(Locale.US)}"
            .toByteArray(Charsets.UTF_8)

        /**
         * v2 canonical approval payload binding the cryptographic signature directly to the exact
         * action kind, canonical micro-USD amount, destination rail/address, title, and summary shown to the user.
         */
        fun canonicalSigningPayload(
            approval: CloakPendingApproval,
            decision: String,
        ): ByteArray = listOf(
            "v2",
            approval.id.trim().lowercase(Locale.US),
            approval.challengeNonce.trim(),
            decision.trim().lowercase(Locale.US),
            approval.kind.trim().lowercase(Locale.US),
            approval.amountMicroUSD.toString(),
            approval.sourceRail.trim().lowercase(Locale.US),
            approval.destinationRail?.trim()?.lowercase(Locale.US).orEmpty(),
            approval.destinationAddress?.trim()?.lowercase(Locale.US).orEmpty(),
            approval.title.trim(),
            approval.effectiveDetail.trim(),
        ).joinToString("|").toByteArray(Charsets.UTF_8)

        fun verifyEcdsaP256Signature(
            signatureHeader: String?,
            approvalId: String,
            challengeNonce: String,
            decision: String,
            publicKey: java.security.PublicKey,
        ): Boolean = verifyEcdsaP256Payload(
            signatureHeader = signatureHeader,
            payload = canonicalSigningPayload(approvalId, challengeNonce, decision),
            publicKey = publicKey,
        )

        fun verifyEcdsaP256ApprovalSignature(
            signatureHeader: String?,
            approval: CloakPendingApproval,
            decision: String,
            publicKey: java.security.PublicKey,
        ): Boolean = verifyEcdsaP256Payload(
            signatureHeader = signatureHeader,
            payload = canonicalSigningPayload(approval, decision),
            publicKey = publicKey,
        )

        private fun verifyEcdsaP256Payload(
            signatureHeader: String?,
            payload: ByteArray,
            publicKey: java.security.PublicKey,
        ): Boolean {
            val raw = signatureHeader?.trim() ?: return false
            if (!raw.startsWith(APPROVAL_SIGNATURE_PREFIX)) return false
            val derBytes = runCatching {
                Base64.getDecoder().decode(raw.removePrefix(APPROVAL_SIGNATURE_PREFIX))
            }.getOrNull() ?: return false
            return runCatching {
                val verifier = java.security.Signature.getInstance("SHA256withECDSA")
                verifier.initVerify(publicKey)
                verifier.update(payload)
                verifier.verify(derBytes)
            }.getOrDefault(false)
        }
    }
}

@Serializable
data class CloakRemoteApprovalDecisionResponse(
    val id: String,
    val status: String,
    val decidedAt: String = "",
    val biometricVerified: Boolean = false,
    val deliveryState: String? = null,
    val policyEpoch: Long? = null,
    val message: String? = null,
)

// MARK: - `.cloakvault` Recovery Guardian (`GET /v1/vault/guardian-bundle`)

@Serializable
data class CloakVaultGuardianEnvelope(
    val format: String = CloakVaultGuardianBundle.EXPECTED_FORMAT,
    val version: Int = 1,
    val kdf: String = "pbkdf2-hmac-sha512",
    val rounds: Int = 600_000,
    val saltBase64: String,
    val ciphertextBase64: String,
) {
    fun canonicalChecksumInput(): String =
        "$format|$version|$kdf|$rounds|$saltBase64|$ciphertextBase64"

    fun computeCanonicalSha256(): String =
        MessageDigest.getInstance("SHA-256")
            .digest(canonicalChecksumInput().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.US, it) }

    fun validate(expectedSha256: String): CloakVaultGuardianBundle.VerificationResult {
        if (format != CloakVaultGuardianBundle.EXPECTED_FORMAT) {
            return CloakVaultGuardianBundle.VerificationResult.Invalid("Unsupported vault format '$format'.")
        }
        if (version < 1) {
            return CloakVaultGuardianBundle.VerificationResult.Invalid("Unsupported vault version $version.")
        }
        if (kdf != CloakVaultGuardianBundle.EXPECTED_KDF ||
            rounds < CloakVaultGuardianBundle.MIN_KDF_ROUNDS ||
            rounds > CloakVaultGuardianBundle.MAX_KDF_ROUNDS
        ) {
            return CloakVaultGuardianBundle.VerificationResult.Invalid("Weak or invalid KDF parameters (kdf=$kdf, rounds=$rounds).")
        }
        val salt = runCatching { Base64.getDecoder().decode(saltBase64) }.getOrNull()
            ?: return CloakVaultGuardianBundle.VerificationResult.Invalid("Invalid Base64 KDF salt.")
        if (salt.size != CloakVaultGuardianBundle.REQUIRED_SALT_BYTES) {
            return CloakVaultGuardianBundle.VerificationResult.Invalid(
                "Invalid KDF salt length (${salt.size} bytes; expected ${CloakVaultGuardianBundle.REQUIRED_SALT_BYTES})."
            )
        }
        val cipher = runCatching { Base64.getDecoder().decode(ciphertextBase64) }.getOrNull()
            ?: return CloakVaultGuardianBundle.VerificationResult.Invalid("Invalid Base64 ciphertext.")
        if (cipher.size < CloakVaultGuardianBundle.MIN_CIPHERTEXT_BYTES) {
            return CloakVaultGuardianBundle.VerificationResult.Invalid("Ciphertext shorter than 28 bytes.")
        }
        val asUtf8 = runCatching { cipher.toString(Charsets.UTF_8) }.getOrNull()
        if (asUtf8 != null && SecretTripwire.hasSecrets(asUtf8)) {
            return CloakVaultGuardianBundle.VerificationResult.Invalid("Plaintext secret material detected inside ciphertext.")
        }
        val expected = computeCanonicalSha256()
        if (!CloakVaultGuardianBundle.constantTimeEquals(expected, expectedSha256.trim().lowercase(Locale.US))) {
            return CloakVaultGuardianBundle.VerificationResult.Invalid("Canonical SHA-256 checksum mismatch.")
        }
        return CloakVaultGuardianBundle.VerificationResult.Valid
    }
}

/**
 * Exact `.cloakvault` Recovery Guardian payload matching `CloakVaultGuardianBundle` in `CloakCompanionModels.swift`.
 * Supports offline QR restore export (`qrRestorePayloadString()`) and 90-day staleness health check.
 */
@Serializable
data class CloakVaultGuardianBundle(
    val schemaVersion: Int = 1,
    val bundleID: String = UUID.randomUUID().toString(),
    val deviceName: String = "Cloak Desktop",
    val createdAt: String = "",
    val walletKinds: List<String> = emptyList(),
    val walletAddresses: Map<String, String> = emptyMap(),
    val envelopeSHA256: String,
    val envelope: CloakVaultGuardianEnvelope,
    val signatureVerified: Boolean = false,
) {
    sealed interface VerificationResult {
        data object Valid : VerificationResult
        data class Invalid(val reason: String) : VerificationResult
    }

    val walletCount: Int
        get() = maxOf(walletKinds.size, walletAddresses.size)

    val shortChecksum: String
        get() = envelopeSHA256.lowercase(Locale.US).let { h ->
            if (h.length < 16) h else "${h.take(8)}…${h.takeLast(8)}"
        }

    fun verify(): VerificationResult {
        if (schemaVersion < 1) {
            return VerificationResult.Invalid("Unsupported guardian schema version $schemaVersion.")
        }
        val metaViolations = CloakRedactionGuard.findViolations("$deviceName $createdAt")
        if (metaViolations.isNotEmpty()) {
            return VerificationResult.Invalid(metaViolations.first())
        }
        return envelope.validate(envelopeSHA256)
    }

    fun healthLabel(nowEpochMs: Long = System.currentTimeMillis(), staleAfterDays: Int = 90): String {
        val check = verify()
        if (check is VerificationResult.Invalid) return "Integrity check failed: ${check.reason}"
        val createdMs = runCatching { Instant.parse(createdAt).toEpochMilli() }.getOrNull() ?: return "Verified today"
        val days = ((nowEpochMs - createdMs) / 86_400_000L).coerceAtLeast(0L).toInt()
        return when {
            days > staleAfterDays -> "Refresh recommended (${days}d old)"
            days == 0 -> "Verified today"
            else -> "Verified · ${days}d ago"
        }
    }

    fun qrRestorePayloadString(): String {
        val check = verify()
        require(check is VerificationResult.Valid) { "Cannot export unverified Guardian bundle." }
        return compactJson.encodeToString(this.copy(signatureVerified = false))
    }

    companion object {
        const val EXPECTED_FORMAT = "regents-cloak-wallet-vault"
        const val EXPECTED_KDF = "pbkdf2-hmac-sha512"
        const val MIN_KDF_ROUNDS = 100_000
        const val MAX_KDF_ROUNDS = 5_000_000
        const val REQUIRED_SALT_BYTES = 32
        const val MIN_CIPHERTEXT_BYTES = 28

        private val compactJson = RegentsJson.default

        fun constantTimeEquals(a: String, b: String): Boolean {
            if (a.length != b.length) return false
            var diff = 0
            for (i in a.indices) {
                diff = diff or (a[i].code xor b[i].code)
            }
            return diff == 0
        }
    }
}

// MARK: - Cloak Transcript Handoff (`GET/POST/DELETE /v1/transfers`) & Chat Turn (`POST /v1/chat/turn`)

@Serializable
data class CloakTranscript(
    val id: String = UUID.randomUUID().toString(),
    val threadID: String,
    val title: String,
    val messages: List<Message>,
) {
    @Serializable
    data class Message(
        val id: String,
        val parentID: String? = null,
        val role: String, // "user" | "assistant"
        val text: String,
        val model: String? = null,
    )

    fun validate(): Boolean {
        if (messages.isEmpty() || messages.size > 512) return false
        if (title.isBlank() || title.toByteArray(Charsets.UTF_8).size > 512) return false
        if (messages.map { it.id }.toSet().size != messages.size) return false
        val encoded = RegentsJson.default.encodeToString(this)
        if (encoded.toByteArray(Charsets.UTF_8).size > 1_048_576) return false
        messages.forEachIndexed { idx, msg ->
            val expectedParent = if (idx == 0) null else messages[idx - 1].id
            if (msg.parentID != expectedParent || msg.text.isBlank()) return false
            if (msg.role != "user" && msg.role != "assistant") return false
        }
        return true
    }

    fun toLocalChatThread(): ChatThread {
        val now = System.currentTimeMillis()
        return ChatThread(
            id = "cloak_$threadID",
            cloakThreadId = threadID,
            title = title,
            route = InferenceRoute.CLOAK_DESKTOP,
            modelId = DefaultModels.CLOAK_DESKTOP_DEFAULT_ID,
            messages = messages.mapIndexed { idx, m ->
                ChatMessage(
                    id = m.id,
                    role = if (m.role == "user") ChatRole.USER else ChatRole.ASSISTANT,
                    content = m.text,
                    route = InferenceRoute.CLOAK_DESKTOP,
                    modelId = m.model,
                    createdAtEpochMs = now + idx,
                )
            },
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
    }

    companion object {
        fun fromChatThread(thread: ChatThread): CloakTranscript {
            val clean = mutableListOf<Message>()
            for (m in thread.messages) {
                if (m.wasStopped || m.isStreaming || m.content.isBlank()) continue
                val roleStr = when (m.role) {
                    ChatRole.USER -> "user"
                    ChatRole.ASSISTANT -> "assistant"
                    ChatRole.SYSTEM -> continue
                }
                clean += Message(
                    id = m.id,
                    parentID = clean.lastOrNull()?.id,
                    role = roleStr,
                    text = m.content.trim(),
                    model = if (roleStr == "assistant") m.modelId else null,
                )
            }
            return CloakTranscript(
                id = UUID.randomUUID().toString(),
                threadID = thread.cloakThreadId ?: UUID.randomUUID().toString(),
                title = thread.title.ifBlank { "Cloak Handoff" }.take(200),
                messages = clean,
            )
        }
    }
}

@Serializable
data class CloakChatHistoryEntry(
    val role: String, // "user" | "assistant"
    val text: String,
)

@Serializable
data class CloakChatTurnRequest(
    val turnID: String = UUID.randomUUID().toString(),
    val threadID: String? = null,
    val prompt: String,
    val history: List<CloakChatHistoryEntry> = emptyList(),
    val model: String? = null,
    val sharedFolderIDs: List<String> = emptyList(),
    val maxTokens: Int = 1024,
)

@Serializable
data class CloakChatTurnResponse(
    val turnID: String = "",
    val threadID: String = "",
    val answer: String,
    val model: String = "cloak-desktop",
    val route: String = "cloak_mac_local",
    val securityProfile: String = "localOnly",
    val groundedFolderNames: List<String> = emptyList(),
    val latencyMs: Long = 0L,
    val completedAt: String = "",
)

// MARK: - Cloak Mesh Remote Models (`GET /v1/models`) & SSE Streaming (`POST /v1/chat/stream`)

/**
 * Desktop-verified provenance for OpenFace v0.3.7 / ModelTorrent / HF models.
 * Always computed locally by paired Cloak Desktop; never trusted from an unverified mirror.
 */
@Serializable
data class CloakOpenFaceProvenance(
    val mirrorHost: String = "",
    val repoId: String = "",
    val revision: String = "",
    val trustState: String = "unsigned",
    val verifiedWitnessCount: Int = 0,
    val validSignatureCount: Int = 0,
    val signatureVersion: String = "v1",
    val transport: String = "https",
    val swarmHealth: String? = null,
    val seedCount: Int? = null,
    val securityAuditStatus: String? = null,
    val licenseSpdx: String? = null,
    val sharingState: String? = null,
    val artifactId: String? = null,
    val infohashV2: String? = null,
) {
    val sanitizedVerifiedWitnessCount: Int get() = verifiedWitnessCount.coerceAtLeast(0)
    val sanitizedValidSignatureCount: Int get() = validSignatureCount.coerceAtLeast(0)
    val sanitizedSeedCount: Int? get() = seedCount?.takeIf { it >= 0 }

    val normalizedTrustState: String
        get() = when (trustState.trim().lowercase(Locale.US)) {
            "verified_witness" -> "verified_witness"
            "publisher_signed" -> "publisher_signed"
            "regents_curated" -> "regents_curated"
            "valid_unapproved_signer" -> "valid_unapproved_signer"
            "custom_mirror" -> "custom_mirror"
            "unsigned" -> "unsigned"
            else -> "unknown"
        }

    val normalizedSecurityAuditStatus: String?
        get() = when (securityAuditStatus?.trim()?.lowercase(Locale.US)) {
            null, "" -> null
            "safe" -> "safe"
            "caution_pickle" -> "caution_pickle"
            "caution_python_code" -> "caution_python_code"
            "caution_pickle_and_code" -> "caution_pickle_and_code"
            else -> "unknown"
        }

    val hasSecurityCaution: Boolean
        get() = normalizedSecurityAuditStatus in setOf(
            "caution_pickle",
            "caution_python_code",
            "caution_pickle_and_code",
        )

    val securityCautionLabel: String?
        get() = when (normalizedSecurityAuditStatus) {
            "caution_pickle" -> "Caution: Pickle"
            "caution_python_code" -> "Caution: Python"
            "caution_pickle_and_code" -> "Caution: Pickle + Python"
            else -> null
        }

    val isEndangeredSwarm: Boolean
        get() = swarmHealth?.trim()?.equals("endangered", ignoreCase = true) == true

    val isActivelySeeding: Boolean
        get() = sharingState?.trim()?.equals("active", ignoreCase = true) == true

    fun redactionViolations(): List<String> = buildList {
        val rawStrings = listOfNotNull(
            mirrorHost,
            repoId,
            revision,
            trustState,
            signatureVersion,
            transport,
            swarmHealth,
            securityAuditStatus,
            licenseSpdx,
            sharingState,
        )
        rawStrings.forEach { value ->
            addAll(CloakRedactionGuard.findViolations(value))
            if (value.contains("..")) {
                add("Path traversal sequence rejected in OpenFace provenance metadata.")
            }
        }
        val trimmedHost = mirrorHost.trim()
        if (trimmedHost.isNotEmpty() &&
            (trimmedHost.contains("://") || trimmedHost.contains('/') || trimmedHost.contains('\\') ||
                trimmedHost.contains('@') || trimmedHost.contains('?') || trimmedHost.contains('#') ||
                trimmedHost.any { it.isWhitespace() })
        ) {
            add("Invalid OpenFace mirrorHost format: must be a bare host without scheme, credentials, or path.")
        }
        val trimmedRev = revision.trim()
        if (trimmedRev.isNotEmpty() && !HEX_40_REGEX.matches(trimmedRev)) {
            add("Invalid OpenFace revision: expected 40-character hex commit SHA.")
        }
        artifactId?.trim()?.takeIf { it.isNotEmpty() }?.let { art ->
            if (!SHA256_ARTIFACT_ID_REGEX.matches(art)) {
                addAll(CloakRedactionGuard.findViolations(art))
                add("Invalid OpenFace artifactId format: expected sha256:<64-hex>.")
            }
        }
        infohashV2?.trim()?.takeIf { it.isNotEmpty() }?.let { hash ->
            if (!HEX_64_REGEX.matches(hash)) {
                addAll(CloakRedactionGuard.findViolations(hash))
                add("Invalid OpenFace infohashV2 format: expected 64-character hex digest.")
            }
        }
    }

    companion object {
        private val HEX_40_REGEX = Regex("^[0-9a-fA-F]{40}$")
        private val HEX_64_REGEX = Regex("^[0-9a-fA-F]{64}$")
        private val SHA256_ARTIFACT_ID_REGEX = Regex("^sha256:[0-9a-fA-F]{64}$", RegexOption.IGNORE_CASE)
    }
}

/**
 * Hardware-fit assessment scoped strictly to the PAIRED DESKTOP's RAM/VRAM (never phone RAM).
 */
@Serializable
data class CloakDesktopHardwareFit(
    val status: String = "unknown",
    val recommendedQuant: String? = null,
    val estimatedMemoryBytes: Long? = null,
    val desktopHardwareLabel: String? = null,
    val selectiveQuantInclude: String? = null,
) {
    val normalizedStatus: String
        get() = when (status.trim().lowercase(Locale.US)) {
            "optimal" -> "optimal"
            "fits" -> "fits"
            "tight" -> "tight"
            "too_large" -> "too_large"
            else -> "unknown"
        }

    val sanitizedEstimatedMemoryBytes: Long? get() = estimatedMemoryBytes?.takeIf { it >= 0L }

    fun compactFitLabel(desktopShortLabel: String = "Desktop"): String? {
        val target = desktopHardwareLabel?.trim()?.takeIf { it.isNotEmpty() } ?: desktopShortLabel
        return when (normalizedStatus) {
            "optimal" -> "Optimal on $target"
            "fits" -> "Fits $target"
            "tight" -> "Tight on $target"
            "too_large" -> "Too large for $target"
            else -> null
        }
    }

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(status, recommendedQuant, desktopHardwareLabel, selectiveQuantInclude).forEach { value ->
            addAll(CloakRedactionGuard.findViolations(value))
        }
        selectiveQuantInclude?.trim()?.takeIf { it.isNotEmpty() }?.let { pattern ->
            val hasWindowsDrivePrefix = pattern.length >= 2 && pattern[0].isLetter() && pattern[1] == ':'
            if (pattern.contains("..") || pattern.startsWith("/") || pattern.startsWith("\\") || hasWindowsDrivePrefix) {
                add("Unsafe selectiveQuantInclude pattern: relative globs only.")
            }
        }
    }
}

@Serializable
data class CloakMeshModel(
    val id: String,
    val name: String,
    val family: String = "",
    val sizeBytes: Long = 0L,
    val loaded: Boolean = false,
    val pinned: Boolean = false,
    val capabilities: List<String> = emptyList(),
    val quant: String = "",
    val contextWindow: Int? = null,
    val commitSha: String? = null,
    val verifiedChecks: List<String> = emptyList(),
    val measuredTokPerSec: Double? = null,
    val sourceKind: String? = null,
    val openface: CloakOpenFaceProvenance? = null,
    val hardwareFit: CloakDesktopHardwareFit? = null,
) {
    val sanitizedContextWindow: Int? get() = contextWindow?.takeIf { it > 0 }
    val sanitizedTokPerSec: Double? get() = measuredTokPerSec?.takeIf { it.isFinite() && it > 0.0 }

    fun toModelDescriptor(): ModelDescriptor = ModelDescriptor(
        id = id,
        displayName = name.ifBlank { id },
        route = InferenceRoute.CLOAK_DESKTOP,
        contextWindow = sanitizedContextWindow ?: 65_536,
        supportsTools = true,
        supportsVision = capabilities.any { it.equals("vision", ignoreCase = true) },
        supportsThinking = capabilities.any {
            it.equals("thinking", ignoreCase = true) || it.equals("reasoning", ignoreCase = true)
        },
        privacyTier = "local",
        sizeBytes = sizeBytes.takeIf { it > 0L },
        description = buildList {
            if (family.isNotBlank()) add(family)
            if (quant.isNotBlank()) add(quant)
            if (loaded) add("Loaded")
            if (pinned) add("Pinned")
            capabilities.filter { it.isNotBlank() }.forEach { add(it) }
        }.joinToString(" · ").ifBlank { "Paired Cloak Desktop / GPU Rig model" },
    )

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(id, name, family, quant, commitSha, sourceKind)
            .forEach { addAll(CloakRedactionGuard.findViolations(it)) }
        capabilities.forEach { addAll(CloakRedactionGuard.findViolations(it)) }
        verifiedChecks.forEach { addAll(CloakRedactionGuard.findViolations(it)) }
        openface?.let { addAll(it.redactionViolations()) }
        hardwareFit?.let { addAll(it.redactionViolations()) }
    }
}

@Serializable
data class CloakMeshModelsResponse(
    val models: List<CloakMeshModel> = emptyList(),
    val data: List<CloakMeshModel> = emptyList(),
    val activeModel: String? = null,
) {
    val resolvedModels: List<CloakMeshModel>
        get() = models.ifEmpty { data }
}

// MARK: - OpenFace Desktop-Proxied Model Discovery & Review-First Staging (Phase 2C)

@Serializable
data class OpenFaceDiscoverQuantOption(
    val quant: String,
    val includePattern: String? = null,
    val sizeBytes: Long = 0L,
    val hardwareFit: CloakDesktopHardwareFit? = null,
) {
    val optionKey: String get() = "$quant:${includePattern.orEmpty()}"
    val sanitizedSizeBytes: Long get() = sizeBytes.coerceAtLeast(0L)

    fun redactionViolations(): List<String> = buildList {
        addAll(CloakRedactionGuard.findViolations(quant))
        includePattern?.trim()?.takeIf { it.isNotEmpty() }?.let { pattern ->
            addAll(CloakRedactionGuard.findViolations(pattern))
            val hasWindowsDrivePrefix = pattern.length >= 2 && pattern[0].isLetter() && pattern[1] == ':'
            if (pattern.contains("..") || pattern.startsWith("/") || pattern.startsWith("\\") || hasWindowsDrivePrefix) {
                add("Unsafe OpenFace includePattern: relative globs only.")
            }
        }
        hardwareFit?.let { addAll(it.redactionViolations()) }
    }
}

@Serializable
data class OpenFaceDiscoverModel(
    val id: String,
    val name: String,
    val repoId: String,
    val revision: String,
    val manifestDigest: String? = null,
    val installedOnDesktop: Boolean = false,
    val recommendedQuant: String? = null,
    val availableQuants: List<OpenFaceDiscoverQuantOption> = emptyList(),
    val openface: CloakOpenFaceProvenance = CloakOpenFaceProvenance(),
) {
    val shortRevision: String
        get() = revision.trim().let { if (it.length <= 12) it else it.take(12) }

    val shortManifestDigest: String?
        get() = manifestDigest?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            if (raw.length <= 16) raw else "${raw.take(10)}…${raw.takeLast(6)}"
        }

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(id, name, recommendedQuant).forEach { value ->
            addAll(CloakRedactionGuard.findViolations(value))
        }
        val trimmedRepo = repoId.trim()
        addAll(CloakRedactionGuard.findViolations(trimmedRepo))
        val repoHasWindowsDrive = trimmedRepo.length >= 2 && trimmedRepo[0].isLetter() && trimmedRepo[1] == ':'
        if (trimmedRepo.isEmpty() ||
            trimmedRepo.contains("..") ||
            trimmedRepo.startsWith("/") ||
            trimmedRepo.startsWith("\\") ||
            trimmedRepo.contains("://") ||
            repoHasWindowsDrive
        ) {
            add("Invalid OpenFace repoId: expected relative repository identifier.")
        }
        val trimmedRev = revision.trim()
        if (!HEX_40_REGEX.matches(trimmedRev)) {
            addAll(CloakRedactionGuard.findViolations(trimmedRev))
            add("Invalid OpenFace revision: expected 40-character hex commit SHA.")
        }
        manifestDigest?.trim()?.takeIf { it.isNotEmpty() }?.let { digest ->
            if (!LOWER_HEX_64_REGEX.matches(digest)) {
                addAll(CloakRedactionGuard.findViolations(digest))
                add("Invalid OpenFace manifestDigest: expected 64-character lowercase hex SHA-256.")
            }
        }
        availableQuants.forEach { addAll(it.redactionViolations()) }
        addAll(openface.redactionViolations())
    }

    companion object {
        private val HEX_40_REGEX = Regex("^[0-9a-fA-F]{40}$")
        private val LOWER_HEX_64_REGEX = Regex("^[0-9a-f]{64}$")
    }
}

@Serializable
data class OpenFaceDiscoverResponse(
    val mirrorHost: String = "openface.co",
    val verifiedOnly: Boolean = true,
    val desktopHardwareLabel: String? = null,
    val desktopTorActive: Boolean = false,
    val models: List<OpenFaceDiscoverModel> = emptyList(),
) {
    fun redactionViolations(): List<String> = buildList {
        val trimmedHost = mirrorHost.trim()
        addAll(CloakRedactionGuard.findViolations(trimmedHost))
        if (trimmedHost.isEmpty() ||
            trimmedHost.contains("://") ||
            trimmedHost.contains('/') ||
            trimmedHost.contains('\\') ||
            trimmedHost.contains('@') ||
            trimmedHost.contains('?') ||
            trimmedHost.contains('#') ||
            trimmedHost.any { it.isWhitespace() }
        ) {
            add("Invalid OpenFace mirrorHost format: must be a bare host without scheme, credentials, or path.")
        }
        desktopHardwareLabel?.let { addAll(CloakRedactionGuard.findViolations(it)) }
        models.forEach { addAll(it.redactionViolations()) }
    }
}

@Serializable
data class OpenFaceStageRequest(
    val sourceHost: String,
    val repoId: String,
    val revision: String,
    val manifestDigest: String? = null,
    val quant: String? = null,
    val includePattern: String? = null,
    val preferTransport: String? = null,
)

@Serializable
data class OpenFaceStageResponse(
    val status: String,
    val handoffId: String? = null,
    val message: String? = null,
) {
    val normalizedStatus: String get() = status.trim().lowercase(Locale.US)

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(status, handoffId, message).forEach { addAll(CloakRedactionGuard.findViolations(it)) }
    }
}

@Serializable
sealed interface CloakStreamEvent {
    @Serializable
    data class Meta(
        val route: String = "",
        val model: String = "",
        val darkbloomYielded: Boolean = false,
    ) : CloakStreamEvent

    @Serializable
    data class Delta(
        val text: String = "",
    ) : CloakStreamEvent

    @Serializable
    data class Done(
        val reply: String = "",
        val route: String = "",
        val model: String = "",
        val usedFolderIDs: List<String> = emptyList(),
        val latencyMs: Long = 0L,
        val signature: String? = null,
    ) : CloakStreamEvent

    @Serializable
    data class Error(
        val message: String,
        val code: String? = null,
    ) : CloakStreamEvent
}

// MARK: - Screenshot Search (`GET /v1/screenshots/folders`, `POST /v1/screenshots/search`)

@Serializable
data class CloakScreenshotFolder(
    val id: String,
    val label: String,
    val itemCount: Int = 0,
    val lastIndexedAt: String? = null,
)

@Serializable
data class CloakScreenshotFoldersResponse(
    val folders: List<CloakScreenshotFolder> = emptyList(),
)

@Serializable
data class CloakScreenshotResult(
    val id: String,
    val folderLabel: String = "",
    val caption: String = "",
    val capturedAt: String? = null,
    val score: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
)

@Serializable
data class CloakScreenshotSearchSession(
    val id: String,
    val query: String,
    val status: String = "completed",
    val results: List<CloakScreenshotResult> = emptyList(),
)

// MARK: - Cloak Companion v3: Remote Desktop Controls & Idle Earn (Cloak Incognito, Darkbloom/Antseed, Emergency Lock)

@Serializable
data class CloakEarnProviderStatus(
    val id: String,
    val name: String,
    val status: String,
    val canControl: Boolean = false,
    val activeModel: String? = null,
    val pausedByQoS: Boolean = false,
    val requestsServed: Int = 0,
    val formattedEarnedUSD: String? = null,
    val settlement: String = "",
    val detail: String = "",
) {
    val isServing: Boolean
        get() = status == "serving" || status == "starting"

    val statusLabel: String
        get() = when (status) {
            "serving" -> "Serving"
            "starting" -> "Starting"
            "stopping" -> "Stopping"
            "stopped" -> "Stopped"
            "paused_qos" -> "QoS Paused"
            "not_set_up" -> "Setup Needed"
            "coming_soon" -> "Coming Soon"
            "unavailable" -> "Unavailable"
            "error" -> "Attention"
            else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
}

@Serializable
data class CloakEarnStatus(
    val providers: List<CloakEarnProviderStatus> = emptyList(),
)

@Serializable
data class CloakRemoteControlStatus(
    val version: Int = 1,
    val platform: String = "unknown",
    val deviceName: String = "Cloak Desktop",
    val securityProfile: String = "localOnly",
    val appsPaused: Boolean = false,
    val connectedAppCount: Int = 0,
    val earn: CloakEarnStatus = CloakEarnStatus(),
    val capabilities: List<String> = emptyList(),
    val policyEpoch: Long? = null,
    val postureHash: String? = null,
    val strictOfflineSession: Boolean? = null,
    val updatedAt: String = "",
) {
    val resolvedPlatform: CloakDesktopPlatform
        get() = CloakDesktopPlatform.parse(platform) ?: CloakDesktopPlatform.UNKNOWN

    val isLocalOnly: Boolean
        get() = securityProfile.equals("localOnly", ignoreCase = true)

    val securityProfileLabel: String
        get() = when (securityProfile) {
            "localOnly" -> "Local Only"
            "privateCloud" -> "Private Cloud"
            "maxCapability" -> "Max Capability"
            else -> securityProfile
        }

    fun redactionViolations(): List<String> = buildList {
        val fields = buildList {
            add(deviceName)
            capabilities.forEach { add(it) }
            earn.providers.forEach { p ->
                add(p.name)
                p.activeModel?.let { add(it) }
                p.formattedEarnedUSD?.let { add(it) }
                add(p.settlement)
                add(p.detail)
            }
        }
        addAll(fields.flatMap { CloakRedactionGuard.findViolations(it) })
        postureHash?.trim()?.takeIf { it.isNotEmpty() }?.let { hash ->
            if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(hash)) {
                addAll(CloakRedactionGuard.findViolations(hash))
                add("Malformed postureHash in Cloak control status.")
            }
        }
    }
}

@Serializable
data class CloakControlAppsRequest(
    val paused: Boolean,
)

@Serializable
data class CloakControlEarnRequest(
    val provider: String,
    val action: String, // "start" | "stop"
)

@Serializable
data class CloakControlSecurityProfileRequest(
    val securityProfile: String,
)
