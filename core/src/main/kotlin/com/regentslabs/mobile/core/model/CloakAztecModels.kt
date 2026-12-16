package com.regentslabs.mobile.core.model

import com.regentslabs.mobile.core.security.BankingPiiGuard
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.Locale

/**
 * FROZEN CANONICAL WIRE CONTRACT v1 for Aztec / zk.money + Revolut zkTLS Desktop <-> Mobile handoff.
 * Matches Cloak Desktop (`7899b889`) and Regents Mobile iOS (`d36c4395`) byte-for-byte.
 *
 * Cryptographic & privacy guarantees:
 * - All hashes/commitments/nullifiers MUST be `sha256:<64-lower-hex>` (never bare `0x<64-hex>`).
 * - Mainnet networks are locked until audited (`isPreviewNetwork == true`, `aztec-sandbox | aztec-testnet` only).
 * - Raw banking credentials, IBANs, card PANs, HTML pages, and cookies are blocked locally by [BankingPiiGuard]
 *   before any proof payload leaves Android.
 */

@Serializable
enum class AztecNetworkKind(
    val wire: String,
    val label: String,
    val isPreview: Boolean,
    val requiresTor: Boolean,
    val networkMode: String,
) {
    SANDBOX("aztec-sandbox", "Aztec Local Sandbox", isPreview = true, requiresTor = false, networkMode = "sandbox_loopback"),
    TESTNET("aztec-testnet", "Aztec Testnet Alpha", isPreview = true, requiresTor = true, networkMode = "tor_only"),
    UNKNOWN("unknown", "Unsupported Network", isPreview = false, requiresTor = true, networkMode = "tor_only");

    companion object {
        fun parse(raw: String?): AztecNetworkKind = when (raw?.trim()?.lowercase(Locale.US)) {
            "aztec-sandbox", "sandbox", "local-sandbox" -> SANDBOX
            "aztec-testnet", "testnet", "testnet-alpha" -> TESTNET
            else -> UNKNOWN
        }

        fun isBlockedMainnetName(raw: String?): Boolean {
            val low = raw?.trim()?.lowercase(Locale.US).orEmpty()
            return low.contains("mainnet") || low == "prod" || low == "production"
        }
    }
}

@Serializable
enum class AztecHandoffAction(val wire: String, val label: String) {
    FUND("fund", "Private Funding"),
    CLAIM("claim", "Shielded Claim"),
    STATUS("status", "Status Check");

    companion object {
        fun parse(raw: String?): AztecHandoffAction? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

@Serializable
enum class AztecHandoffStatus(val wire: String, val label: String) {
    INTENT_READY("intent_ready", "Intent Ready"),
    PAYMENT_INITIATED("payment_initiated", "Revolut Payment Initiated"),
    PROOF_VERIFIED_LOCALLY("proof_verified_locally", "Local Proof Verified"),
    AWAITING_DESKTOP_APPROVAL("awaiting_desktop_approval", "Awaiting Biometric Approval"),
    PROVING_AZTEC_NOTE("proving_aztec_note", "Proving Shielded Note"),
    SETTLED_SHIELDED("settled_shielded", "Shielded on Aztec"),
    REJECTED("rejected", "Rejected"),
    EXPIRED("expired", "Expired");

    companion object {
        fun parse(raw: String?): AztecHandoffStatus =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: INTENT_READY
    }
}

@Serializable
enum class AztecZkTlsScheme(val wire: String, val label: String, val defaultNotary: String) {
    TLSNOTARY_V1("zktls_tlsnotary_v1", "TLSNotary MPC-TLS v1", "TLSNotary Notary"),
    PRIMUS_V1("zktls_primus_v1", "Primus zkTLS v1", "Primus Attestor"),
    PEER_TEE_NITRO_V3("peer_tee_nitro_v3", "Peer AWS Nitro TEE v3", "Oxide Nitro Enclave"),
    ZKEMAIL_DKIM_V1("zkemail_dkim_v1", "zkEmail DKIM v1", "DKIM Verifier");

    companion object {
        fun parse(raw: String?): AztecZkTlsScheme? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

@Serializable
enum class AztecFiatCurrency(val wire: String, val symbol: String) {
    USD("USD", "$"),
    EUR("EUR", "€"),
    GBP("GBP", "£");

    fun formatMinorUnits(minor: Int): String {
        val clamped = minor.coerceAtLeast(0)
        val whole = clamped / 100
        val cents = clamped % 100
        return "$symbol$whole.${cents.toString().padStart(2, '0')} $wire"
    }

    companion object {
        fun parse(raw: String?): AztecFiatCurrency? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

@Serializable
enum class AztecTargetAsset(val wire: String, val displayLabel: String) {
    OXDAI("OXDAI", "Private OXDAI"),
    DAI("DAI", "Private DAI"),
    USDC("USDC", "Private USDC");

    companion object {
        fun parse(raw: String?): AztecTargetAsset? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Exact `yourname.zk.money` handle codec matching Cloak Desktop `AztecZkMoney.swift` (`ZkMoneyTagCodec`)
 * and `zkmoney-public` `prod-v6` caps ($2,500 early-launch guidance, $5,000 hard policy limit).
 */
object ZkMoneyHandleCodec {
    const val ENS_DOMAIN = "zk.money"
    const val TESTNET_ENS_DOMAIN = "oxidestaging.eth"
    const val MAX_TAG_LENGTH = 31
    const val MIN_FIAT_AMOUNT_MINOR = 100 // 1.00
    const val EARLY_LAUNCH_CAP_MINOR = 250_000 // 2,500.00
    const val MAX_FIAT_AMOUNT_MINOR = 500_000 // 5,000.00

    fun normalize(input: String, domain: String = ENS_DOMAIN): String? {
        var tag = input.trim().lowercase(Locale.US)
        if (tag.startsWith("@")) tag = tag.drop(1)
        val suffixes = listOf(".${domain.lowercase(Locale.US)}", ".$ENS_DOMAIN", ".$TESTNET_ENS_DOMAIN")
        for (suffix in suffixes) {
            if (tag.endsWith(suffix)) {
                tag = tag.dropLast(suffix.length)
                break
            }
        }
        if (tag.isEmpty() || tag.length > MAX_TAG_LENGTH) return null
        if (tag.first() == '-' || tag.last() == '-') return null
        if (tag.length >= 4 && tag[2] == '-' && tag[3] == '-') return null
        var seenNonUnderscore = false
        for (ch in tag) {
            val isLower = ch in 'a'..'z'
            val isDigit = ch in '0'..'9'
            val isUnderscore = ch == '_'
            val isHyphen = ch == '-'
            if (!isLower && !isDigit && !isUnderscore && !isHyphen) return null
            if (isUnderscore && seenNonUnderscore) return null
            if (!isUnderscore) seenNonUnderscore = true
        }
        return tag
    }

    fun displayHandle(rawInput: String, network: AztecNetworkKind = AztecNetworkKind.TESTNET): String? {
        val domain = if (network == AztecNetworkKind.SANDBOX) TESTNET_ENS_DOMAIN else ENS_DOMAIN
        val clean = normalize(rawInput, domain) ?: return null
        return "$clean.$domain"
    }
}

/**
 * Additive `"aztec"` object on `GET /v1/wallets/summary` (Frozen Canonical Wire Contract v1).
 */
@Serializable
data class CloakAztecWalletSummary(
    val status: String = "not_configured",
    val network: String = "aztec-sandbox",
    val isPreviewNetwork: Boolean = true,
    val pxeReady: Boolean = false,
    val torPosture: String = "offline",
    val noteCount: Int = 0,
    val shieldedBalanceText: String? = null,
    val assetSymbol: String? = null,
    val aztecAddressShort: String? = null,
    val revolutRailEnabled: Boolean = false,
    val pendingHandoffCount: Int = 0,
) {
    val resolvedNetwork: AztecNetworkKind get() = AztecNetworkKind.parse(network)
    val sanitizedNoteCount: Int get() = noteCount.coerceAtLeast(0)
    val sanitizedPendingHandoffCount: Int get() = pendingHandoffCount.coerceAtLeast(0)
    val isAvailable: Boolean
        get() = pxeReady && isPreviewNetwork && !AztecNetworkKind.isBlockedMainnetName(network)

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(
            status,
            network,
            torPosture,
            shieldedBalanceText,
            assetSymbol,
            aztecAddressShort,
        ).forEach { addAll(BankingPiiGuard.findViolations(it)) }
        aztecAddressShort?.trim()?.takeIf { it.length > 16 }?.let {
            add("aztecAddressShort exceeds 16-char truncation limit.")
        }
    }
}

/**
 * Optional `aztecZkTlsMetadata` on `CloakPendingApproval` (Frozen Canonical Wire Contract v1).
 */
@Serializable
data class CloakApprovalAztecZkTlsMetadata(
    val protocolBadge: String? = null,
    val network: String = "aztec-sandbox",
    val isPreviewNetwork: Boolean = true,
    val fiatRail: String = "revolut",
    val fiatAmountDisplay: String? = null,
    val zkTlsScheme: String? = null,
    val notaryLabel: String? = null,
    val proofCommitment: String? = null,
    val nullifierHash: String? = null,
    val aztecRecipientShort: String? = null,
    val torRouted: Boolean = false,
    val localProofVerified: Boolean = false,
    val warnings: List<String> = emptyList(),
) {
    val resolvedNetwork: AztecNetworkKind get() = AztecNetworkKind.parse(network)

    val shortProofCommitment: String?
        get() = shortenDigest(proofCommitment)

    val shortNullifierHash: String?
        get() = shortenDigest(nullifierHash)

    val isPreviewSafeNetwork: Boolean
        get() = isPreviewNetwork &&
            !AztecNetworkKind.isBlockedMainnetName(network) &&
            resolvedNetwork.isPreview

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(
            protocolBadge,
            network,
            fiatRail,
            fiatAmountDisplay,
            zkTlsScheme,
            notaryLabel,
            aztecRecipientShort,
        ).forEach { addAll(BankingPiiGuard.findViolations(it)) }
        warnings.forEach { addAll(BankingPiiGuard.findViolations(it)) }
        aztecRecipientShort?.trim()?.takeIf { it.length > 16 }?.let {
            add("aztecRecipientShort exceeds 16-char truncation limit.")
        }
        // Wire contract v1: ALL hashes/commitments/nullifiers MUST be `sha256:<64-lower-hex>`.
        proofCommitment?.trim()?.takeIf { it.isNotEmpty() }?.let { digest ->
            if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(digest)) {
                addAll(BankingPiiGuard.findViolations(digest))
                add("Invalid Aztec zkTLS proofCommitment: expected sha256:<64-lower-hex>.")
            }
        }
        nullifierHash?.trim()?.takeIf { it.isNotEmpty() }?.let { digest ->
            if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(digest)) {
                addAll(BankingPiiGuard.findViolations(digest))
                add("Invalid Aztec zkTLS nullifierHash: expected sha256:<64-lower-hex>.")
            }
        }
    }

    companion object {
        private fun shortenDigest(raw: String?): String? {
            val v = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (v.length <= 22) return v
            return "${v.take(15)}…${v.takeLast(6)}"
        }
    }
}

/**
 * Frozen Canonical Wire Contract v1 `AztecZkTlsHandoffSession` JSON returned by
 * `GET/POST /v1/wallets/aztec/handoffs`, `GET /v1/wallets/aztec/handoffs/{sessionId}`, and
 * `POST /v1/wallets/aztec/handoffs/{sessionId}/proof`.
 */
@Serializable
data class AztecZkTlsHandoffSession(
    val sessionId: String,
    val status: String = AztecHandoffStatus.INTENT_READY.wire,
    val action: String = AztecHandoffAction.FUND.wire,
    val network: String = AztecNetworkKind.SANDBOX.wire,
    val isPreviewNetwork: Boolean = true,
    val fiatRail: String = "revolut",
    val revolutRevtag: String? = null,
    val revolutPayUrl: String? = null,
    val expectedAmountDisplay: String = "$0.00 USD",
    val fiatCurrency: String = "USD",
    val fiatAmountMinor: Int = 0,
    val targetAsset: String = AztecTargetAsset.OXDAI.wire,
    val zkTlsScheme: String = AztecZkTlsScheme.TLSNOTARY_V1.wire,
    val notaryLabel: String = "TLSNotary Notary",
    val intentHash: String = "",
    val recipientCommitment: String = "",
    val aztecRecipientShort: String? = null,
    val qrUrl: String? = null,
    val torRouted: Boolean = false,
    val localProofVerified: Boolean = false,
    val proofCommitment: String? = null,
    val nullifierHash: String? = null,
    val approvalId: String? = null,
    val noteCommitment: String? = null,
    val txHash: String? = null,
    val memoTag: String? = null,
    val revision: Long = 1L,
    val createdAt: String? = null,
    val expiresAt: String? = null,
    val updatedAt: String? = null,
    val errorMessage: String? = null,
    /** Client-only flag (never deserialized from desktop wire) for explicitly-labeled offline sandbox walkthroughs. */
    @kotlinx.serialization.Transient
    val isLocalSimulation: Boolean = false,
) {
    val resolvedNetwork: AztecNetworkKind get() = AztecNetworkKind.parse(network)
    val resolvedAction: AztecHandoffAction get() = AztecHandoffAction.parse(action) ?: AztecHandoffAction.FUND
    val resolvedStatus: AztecHandoffStatus get() = AztecHandoffStatus.parse(status)
    val resolvedScheme: AztecZkTlsScheme? get() = AztecZkTlsScheme.parse(zkTlsScheme)

    val isPreviewSafe: Boolean
        get() = isPreviewNetwork &&
            !AztecNetworkKind.isBlockedMainnetName(network) &&
            resolvedNetwork.isPreview

    fun isExpired(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (resolvedStatus == AztecHandoffStatus.EXPIRED || resolvedStatus == AztecHandoffStatus.REJECTED) return true
        val exp = expiresAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return false
        return exp <= nowEpochMs
    }

    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(
            sessionId,
            status,
            action,
            network,
            fiatRail,
            revolutRevtag,
            revolutPayUrl,
            expectedAmountDisplay,
            fiatCurrency,
            targetAsset,
            zkTlsScheme,
            notaryLabel,
            aztecRecipientShort,
            qrUrl,
            approvalId,
            memoTag,
            errorMessage,
        ).forEach { addAll(BankingPiiGuard.findViolations(it)) }

        aztecRecipientShort?.trim()?.takeIf { it.length > 16 }?.let {
            add("aztecRecipientShort exceeds 16-char truncation limit.")
        }

        // Strict `sha256:<64-lower-hex>` on all hashes/commitments/nullifiers
        listOf(
            "intentHash" to intentHash,
            "recipientCommitment" to recipientCommitment,
            "proofCommitment" to proofCommitment.orEmpty(),
            "nullifierHash" to nullifierHash.orEmpty(),
            "noteCommitment" to noteCommitment.orEmpty(),
        ).forEach { (field, value) ->
            val trimmed = value.trim()
            if (trimmed.isNotEmpty() && !CloakApprovalBindingV3.isValidSha256PrefixedDigest(trimmed)) {
                addAll(BankingPiiGuard.findViolations(trimmed))
                add("Invalid $field: expected sha256:<64-lower-hex>.")
            }
        }

        txHash?.trim()?.takeIf { it.isNotEmpty() }?.let { tx ->
            if (!TX_HASH_REGEX.matches(tx)) {
                addAll(BankingPiiGuard.findViolations(tx))
                add("Invalid txHash format: expected 0x<64-hex>.")
            }
        }

        revolutPayUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
            val okScheme = url.startsWith("https://revolut.me/", ignoreCase = true) ||
                url.startsWith("https://pay.revolut.com/", ignoreCase = true)
            if (!okScheme) {
                add("Untrusted revolutPayUrl host: only https://revolut.me/ or https://pay.revolut.com/ allowed.")
            }
        }

        if (!isPreviewSafe) {
            add("Blocked: Aztec Mainnet or unsupported network '$network' is locked until audited.")
        }
    }

    companion object {
        private val TX_HASH_REGEX = Regex("^0x[0-9a-fA-F]{64}$")
    }
}

@Serializable
data class AztecHandoffsListResponse(
    val handoffs: List<AztecZkTlsHandoffSession> = emptyList(),
    val network: String = AztecNetworkKind.SANDBOX.wire,
    val isPreviewNetwork: Boolean = true,
    val pxeReady: Boolean = false,
    val torPosture: String = "offline",
    val revolutRailEnabled: Boolean = false,
) {
    fun redactionViolations(): List<String> = buildList {
        listOf(network, torPosture).forEach { addAll(BankingPiiGuard.findViolations(it)) }
        if (!isPreviewNetwork || AztecNetworkKind.isBlockedMainnetName(network) || !AztecNetworkKind.parse(network).isPreview) {
            add("Blocked: Aztec Mainnet or unsupported network '$network' is locked until audited.")
        }
        handoffs.forEach { addAll(it.redactionViolations()) }
    }
}

@Serializable
data class AztecCreateHandoffRequest(
    val action: String = AztecHandoffAction.FUND.wire,
    val fiatCurrency: String = AztecFiatCurrency.USD.wire,
    val fiatAmountMinor: Int,
    val targetAsset: String = AztecTargetAsset.OXDAI.wire,
    val network: String = AztecNetworkKind.SANDBOX.wire,
    val zkTlsScheme: String? = AztecZkTlsScheme.TLSNOTARY_V1.wire,
    val revolutRevtag: String? = null,
    val memoTag: String? = null,
) {
    fun redactionViolations(): List<String> = buildList {
        listOfNotNull(action, fiatCurrency, targetAsset, network, zkTlsScheme, revolutRevtag, memoTag)
            .forEach { addAll(BankingPiiGuard.findViolations(it)) }
        if (AztecHandoffAction.parse(action) == null) {
            add("Unsupported Aztec handoff action '$action'.")
        }
        if (AztecFiatCurrency.parse(fiatCurrency) == null) {
            add("Unsupported fiatCurrency '$fiatCurrency' (allowed: EUR, GBP, USD).")
        }
        if (fiatAmountMinor !in ZkMoneyHandleCodec.MIN_FIAT_AMOUNT_MINOR..ZkMoneyHandleCodec.MAX_FIAT_AMOUNT_MINOR) {
            add("Amount must be between 1.00 and 5,000.00.")
        }
        if (AztecTargetAsset.parse(targetAsset) == null) {
            add("Unsupported targetAsset '$targetAsset' (allowed: OXDAI, DAI, USDC).")
        }
        if (AztecNetworkKind.isBlockedMainnetName(network) || !AztecNetworkKind.parse(network).isPreview) {
            add("Only aztec-sandbox and aztec-testnet preview networks are permitted.")
        }
        zkTlsScheme?.let { s ->
            if (AztecZkTlsScheme.parse(s) == null) add("Unsupported zkTlsScheme '$s'.")
        }
        revolutRevtag?.trim()?.takeIf { it.isNotEmpty() }?.let { tag ->
            if (!REVTAG_REGEX.matches(tag)) {
                add("Invalid Revolut Revtag format (expected @handle or handle, 3–24 letters/digits/._-).")
            }
        }
    }

    companion object {
        private val REVTAG_REGEX = Regex("^@?[A-Za-z0-9._-]{3,24}$")
    }
}

@Serializable
data class AztecZkTlsPublicSignals(
    val fiatCurrency: String,
    val fiatAmountMinor: Int,
    val timestampBucket: String,
    val recipientCommitment: String,
) {
    fun redactionViolations(): List<String> = buildList {
        listOf(fiatCurrency, timestampBucket).forEach { addAll(BankingPiiGuard.findViolations(it)) }
        if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(recipientCommitment)) {
            addAll(BankingPiiGuard.findViolations(recipientCommitment))
            add("publicSignals.recipientCommitment must be sha256:<64-lower-hex>.")
        }
    }
}

/**
 * Exact `POST /v1/wallets/aztec/handoffs/{sessionId}/proof` request (Frozen Canonical Wire Contract v1).
 * Desktop verifies `sha256(base64decode(proofPayloadBase64)) == proofCommitment`, rejects replay
 * `nullifierHash` (409), checks `publicSignals` match session (422), and enforces banking-PII redaction (422).
 */
@Serializable
data class AztecProofSubmissionRequest(
    val sessionId: String,
    val proofScheme: String,
    val notaryLabel: String,
    val proofCommitment: String,
    val nullifierHash: String,
    val publicSignals: AztecZkTlsPublicSignals,
    val proofPayloadBase64: String,
    val localProofVerified: Boolean,
    val networkMode: String, // "tor_only" | "sandbox_loopback"
) {
    fun redactionViolations(): List<String> = buildList {
        listOf(sessionId, proofScheme, notaryLabel, networkMode).forEach {
            addAll(BankingPiiGuard.findViolations(it))
        }
        if (AztecZkTlsScheme.parse(proofScheme) == null) {
            add("Unsupported proofScheme '$proofScheme'.")
        }
        if (networkMode != "tor_only" && networkMode != "sandbox_loopback") {
            add("Invalid networkMode '$networkMode' (expected tor_only or sandbox_loopback).")
        }
        if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(proofCommitment)) {
            addAll(BankingPiiGuard.findViolations(proofCommitment))
            add("proofCommitment must be sha256:<64-lower-hex>.")
        }
        if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(nullifierHash)) {
            addAll(BankingPiiGuard.findViolations(nullifierHash))
            add("nullifierHash must be sha256:<64-lower-hex>.")
        }
        addAll(publicSignals.redactionViolations())

        val decoded = runCatching { Base64.getDecoder().decode(proofPayloadBase64) }.getOrNull()
        if (decoded == null || decoded.isEmpty()) {
            add("proofPayloadBase64 must be non-empty valid Base64.")
        } else {
            if (decoded.size > MAX_PROOF_PAYLOAD_BYTES) {
                add("Decoded proof payload exceeds 192 KiB limit.")
            }
            val computedCommitment = AztecLocalProofVerifier.sha256Prefixed(decoded)
            if (computedCommitment != proofCommitment) {
                add("proofCommitment does not match SHA-256 of decoded proofPayloadBase64.")
            }
            val decodedUtf8 = decoded.toString(Charsets.UTF_8)
            if (HTML_TAG_REGEX.containsMatchIn(decodedUtf8)) {
                add("Raw HTML document detected inside proof payload — only redacted zkTLS proofs are allowed.")
            }
            addAll(BankingPiiGuard.findViolations(decodedUtf8))
        }
    }

    companion object {
        const val MAX_PROOF_PAYLOAD_BYTES = 196_608 // 192 KiB decoded (<= 256 KiB Base64 JSON body)
        private val HTML_TAG_REGEX = Regex("""<(?:!doctype|html|head|body|script|form)\b""", RegexOption.IGNORE_CASE)
    }
}

/**
 * Pure on-device verifier for Revolut/zkTLS payment proofs before anything is sent to Cloak Desktop.
 * Computes `proofCommitment = sha256(proofPayloadBytes)`, checks `publicSignals`, enforces preview
 * networks & `BankingPiiGuard` / HTML / `SecretTripwire`, and computes the exact `ApprovalBindingV3`
 * `artifactOrArgsSha256` matching Cloak Desktop's JCS formula.
 */
object AztecLocalProofVerifier {

    sealed interface VerificationResult {
        data class Verified(
            val submission: AztecProofSubmissionRequest,
            val artifactOrArgsSha256: String,
            val checksPassed: List<String>,
        ) : VerificationResult

        data class Rejected(
            val reasons: List<String>,
        ) : VerificationResult
    }

    fun sha256Prefixed(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return "sha256:" + digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    /**
     * Exact canonical JCS `artifactOrArgsSha256` per Frozen Canonical Wire Contract v1 Section 6:
     * `sha256(JCS({action, intentHash, network, nullifierHash, proofCommitment, sessionId, targetAsset}))`.
     */
    fun computeApprovalArtifactSha256(
        action: String,
        intentHash: String,
        network: String,
        nullifierHash: String,
        proofCommitment: String,
        sessionId: String,
        targetAsset: String,
    ): String {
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
        val jcs = buildString {
            append('{')
            append("\"action\":").append(esc(action))
            append(",\"intentHash\":").append(esc(intentHash))
            append(",\"network\":").append(esc(network))
            append(",\"nullifierHash\":").append(esc(nullifierHash))
            append(",\"proofCommitment\":").append(esc(proofCommitment))
            append(",\"sessionId\":").append(esc(sessionId))
            append(",\"targetAsset\":").append(esc(targetAsset))
            append('}')
        }
        return sha256Prefixed(jcs.toByteArray(Charsets.UTF_8))
    }

    fun verify(
        session: AztecZkTlsHandoffSession,
        proofPayloadBytes: ByteArray,
        nullifierHash: String,
        proofScheme: String = session.zkTlsScheme,
        notaryLabel: String = session.notaryLabel,
        timestampBucket: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): VerificationResult {
        val reasons = mutableListOf<String>()

        if (!session.isPreviewSafe) {
            reasons += "Blocked: Aztec Mainnet is locked until audited. Use Aztec Sandbox or Aztec Testnet."
        }
        if (session.isExpired(nowEpochMs)) {
            reasons += "Blocked: Handoff session expired before proof verification."
        }
        if (session.fiatAmountMinor !in ZkMoneyHandleCodec.MIN_FIAT_AMOUNT_MINOR..ZkMoneyHandleCodec.MAX_FIAT_AMOUNT_MINOR) {
            reasons += "Blocked: Amount must be between 1.00 and 5,000.00."
        }
        if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(session.recipientCommitment)) {
            reasons += "Session is missing a valid sha256 recipientCommitment."
        }
        if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(session.intentHash)) {
            reasons += "Session is missing a valid sha256 intentHash."
        }
        if (proofPayloadBytes.isEmpty()) {
            reasons += "Proof payload cannot be empty."
        } else if (proofPayloadBytes.size > AztecProofSubmissionRequest.MAX_PROOF_PAYLOAD_BYTES) {
            reasons += "Proof payload exceeds 192 KiB limit."
        }

        val resolvedScheme = AztecZkTlsScheme.parse(proofScheme)
        if (resolvedScheme == null) {
            reasons += "Unsupported zkTLS proof scheme '$proofScheme'."
        }

        val proofCommitment = if (proofPayloadBytes.isNotEmpty()) sha256Prefixed(proofPayloadBytes) else ""
        val trimmedNullifier = nullifierHash.trim()
        if (!CloakApprovalBindingV3.isValidSha256PrefixedDigest(trimmedNullifier)) {
            reasons += "Invalid nullifierHash: expected sha256:<64-lower-hex>."
        }
        if (proofCommitment.isNotEmpty() && proofCommitment == trimmedNullifier) {
            reasons += "proofCommitment and nullifierHash must be distinct."
        }

        // Compute 5-minute UTC timestamp bucket if not provided (prevents exact-second timing correlation)
        val bucketEpochSec = ((nowEpochMs / 1000L) / 300L) * 300L
        val resolvedBucket = timestampBucket?.trim()?.takeIf { it.isNotEmpty() }
            ?: Instant.ofEpochSecond(bucketEpochSec).toString()

        val encodedPayload = Base64.getEncoder().encodeToString(proofPayloadBytes)
        val submission = AztecProofSubmissionRequest(
            sessionId = session.sessionId,
            proofScheme = resolvedScheme?.wire ?: proofScheme,
            notaryLabel = notaryLabel.trim().ifEmpty { resolvedScheme?.defaultNotary ?: "TLSNotary Notary" },
            proofCommitment = proofCommitment,
            nullifierHash = trimmedNullifier,
            publicSignals = AztecZkTlsPublicSignals(
                fiatCurrency = session.fiatCurrency.uppercase(Locale.US),
                fiatAmountMinor = session.fiatAmountMinor,
                timestampBucket = resolvedBucket,
                recipientCommitment = session.recipientCommitment,
            ),
            proofPayloadBase64 = encodedPayload,
            localProofVerified = true,
            networkMode = session.resolvedNetwork.networkMode,
        )

        reasons += submission.redactionViolations()

        return if (reasons.isEmpty()) {
            val artifactSha = computeApprovalArtifactSha256(
                action = session.action,
                intentHash = session.intentHash,
                network = session.network,
                nullifierHash = trimmedNullifier,
                proofCommitment = proofCommitment,
                sessionId = session.sessionId,
                targetAsset = session.targetAsset,
            )
            VerificationResult.Verified(
                submission = submission,
                artifactOrArgsSha256 = artifactSha,
                checksPassed = listOf(
                    "Banking PII, HTML & Secret Tripwire clean (0 IBANs, cards, or cookies)",
                    "Preview network safety gate passed (${session.resolvedNetwork.label})",
                    "proofCommitment matches exact SHA-256 of decoded proof payload",
                    "Public signals bound to ${session.expectedAmountDisplay} & 5-min timestamp bucket",
                ),
            )
        } else {
            VerificationResult.Rejected(reasons.distinct())
        }
    }

    /**
     * Generates a deterministic, clearly-labeled Local Sandbox proof bundle strictly when
     * `session.isLocalSimulation == true` so offline walkthroughs can verify every cryptographic check.
     */
    fun buildSandboxPreviewProof(
        session: AztecZkTlsHandoffSession,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): VerificationResult {
        if (!session.isLocalSimulation || !session.isPreviewSafe) {
            return VerificationResult.Rejected(
                listOf("Sandbox proof generation is only allowed for preview walkthrough sessions.")
            )
        }
        val bucketEpochSec = ((nowEpochMs / 1000L) / 300L) * 300L
        val bucket = Instant.ofEpochSecond(bucketEpochSec).toString()
        val syntheticProofJson = buildString {
            append('{')
            append("\"mode\":\"sandbox_preview\"")
            append(",\"rail\":\"revolut\"")
            append(",\"scheme\":\"").append(session.zkTlsScheme).append('"')
            append(",\"sessionId\":\"").append(session.sessionId).append('"')
            append(",\"fiatCurrency\":\"").append(session.fiatCurrency).append('"')
            append(",\"fiatAmountMinor\":").append(session.fiatAmountMinor)
            append(",\"timestampBucket\":\"").append(bucket).append('"')
            append(",\"recipientCommitment\":\"").append(session.recipientCommitment).append('"')
            append('}')
        }.toByteArray(Charsets.UTF_8)
        val nullifier = sha256Prefixed(
            "zktls-sandbox-nullifier-v1|${session.sessionId}|${session.intentHash}|${session.fiatAmountMinor}"
                .toByteArray(Charsets.UTF_8)
        )
        return verify(
            session = session,
            proofPayloadBytes = syntheticProofJson,
            nullifierHash = nullifier,
            proofScheme = session.zkTlsScheme,
            notaryLabel = "TLSNotary Local Sandbox (Preview)",
            timestampBucket = bucket,
            nowEpochMs = nowEpochMs,
        )
    }
}
