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

    companion object {
        const val MAX_PAIRED_DEVICES: Int = 8
    }
}

/**
 * Pure, deterministic multi-desktop roster manager supporting up to [CloakPairedDevice.MAX_PAIRED_DEVICES] (8)
 * paired Cloak Desktops with active selection, deduplication by `deviceId` or `fingerprint`, and
 * backward-compatible migration from legacy single-desktop storage.
 */
@Serializable
data class CloakPairedDesktopRoster(
    val devices: List<CloakPairedDevice> = emptyList(),
    val activeDeviceId: String? = null,
) {
    val activeDevice: CloakPairedDevice?
        get() = devices.firstOrNull { it.deviceId == activeDeviceId } ?: devices.firstOrNull()

    val isFull: Boolean
        get() = devices.size >= CloakPairedDevice.MAX_PAIRED_DEVICES

    fun upsert(device: CloakPairedDevice, setActive: Boolean = true): CloakPairedDesktopRoster {
        val normFp = device.fingerprint?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        val existingIndex = devices.indexOfFirst { existing ->
            existing.deviceId == device.deviceId ||
                (normFp != null && existing.fingerprint?.trim()?.lowercase(Locale.US) == normFp)
        }
        val nextDevices = if (existingIndex >= 0) {
            val previous = devices[existingIndex]
            val merged = device.copy(deviceId = previous.deviceId)
            devices.mapIndexed { idx, item -> if (idx == existingIndex) merged else item }
        } else {
            require(devices.size < CloakPairedDevice.MAX_PAIRED_DEVICES) {
                "Maximum of ${CloakPairedDevice.MAX_PAIRED_DEVICES} paired Cloak Desktops reached. Unpair one first."
            }
            devices + device
        }
        val effectiveId = if (existingIndex >= 0) devices[existingIndex].deviceId else device.deviceId
        val nextActiveId = when {
            setActive -> effectiveId
            activeDeviceId != null && nextDevices.any { it.deviceId == activeDeviceId } -> activeDeviceId
            else -> nextDevices.firstOrNull()?.deviceId
        }
        return CloakPairedDesktopRoster(devices = nextDevices, activeDeviceId = nextActiveId)
    }

    fun selectActive(deviceId: String?): CloakPairedDesktopRoster {
        if (deviceId == null) return copy(activeDeviceId = devices.firstOrNull()?.deviceId)
        val matched = devices.firstOrNull { it.deviceId == deviceId } ?: return this
        return copy(activeDeviceId = matched.deviceId)
    }

    fun remove(deviceId: String): CloakPairedDesktopRoster {
        val remaining = devices.filterNot { it.deviceId == deviceId }
        val nextActive = if (activeDeviceId == deviceId || remaining.none { it.deviceId == activeDeviceId }) {
            remaining.firstOrNull()?.deviceId
        } else {
            activeDeviceId
        }
        return CloakPairedDesktopRoster(devices = remaining, activeDeviceId = nextActive)
    }

    companion object {
        fun fromLegacySingle(device: CloakPairedDevice?): CloakPairedDesktopRoster =
            if (device == null) {
                CloakPairedDesktopRoster()
            } else {
                CloakPairedDesktopRoster(devices = listOf(device), activeDeviceId = device.deviceId)
            }
    }
}

/**
 * Verified `GET /v1/probe` response returned by Cloak Desktop for authenticated LAN / Tailscale
 * roaming without transmitting the paired bearer token to unverified mDNS responders.
 */
@Serializable
data class CloakProbeResult(
    val nonce: String = "",
    val fingerprint: String = "",
    val deviceName: String = "",
    val platform: String = "unknown",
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
    val wallets: List<CloakWalletSummaryItem> = emptyList(),
    val signatureVerified: Boolean = false,
    val fetchedAtEpochMs: Long = 0L,
) {
    val totalSpendableUsdc: BaseUSDC
        get() = if (totalSpendableMicroUSD > 0L) {
            BaseUSDC(totalSpendableMicroUSD)
        } else {
            wallets.fold(BaseUSDC.ZERO) { acc, w -> acc + w.usdc }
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
        return fields.flatMap { CloakRedactionGuard.findViolations(it) }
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
    SECRET_TRIPWIRE("secret_tripwire", "Secret Tripwire Override", false),
    PERMISSION_CENTER("permission_center", "Permission Center Request", false);

    val isSecurityPrompt: Boolean
        get() = this == SECRET_TRIPWIRE || this == PERMISSION_CENTER

    companion object {
        fun parse(raw: String?): CloakRemoteApprovalKind =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: WALLET_TRANSFER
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
    val deviceId: String? = null,
) {
    val resolvedKind: CloakRemoteApprovalKind
        get() = CloakRemoteApprovalKind.parse(kind)

    val isPrivateMoneyRail: Boolean
        get() = resolvedKind.isPrivateMoneyRail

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
     * Fail-closed Pillar 3 mobile guardrails matching iOS Build 23 (`CloakCompanionModels.swift`):
     * - Blocks approving a Privacy Pools v2 request while the Association Set (ASP) root is pending.
     * - Blocks approving a Post-Quantum Frame transaction flagged as non-Tor clearnet.
     */
    val safetyBlockReason: String?
        get() = when {
            resolvedKind == CloakRemoteApprovalKind.PRIVACY_POOLS_V2 && privacyMetadata?.isAspPending == true ->
                "Blocked: Privacy Pools v2 Association Set (ASP) root is still pending verification."
            resolvedKind == CloakRemoteApprovalKind.PQ_FRAME_TX && privacyMetadata?.torRouted == false ->
                "Blocked: Post-quantum Frame transactions cannot bypass Cloak's Tor circuit."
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
    val note: String? = null,
) {
    init {
        require(!(decision == "approved" && !biometricVerified)) {
            "Biometric verification is required before approving a Cloak Desktop action."
        }
        require(challengeNonce.isNotBlank()) { "Missing approval challenge nonce." }
    }

    companion object {
        const val APPROVAL_SIGNATURE_PREFIX = "ecdsa-p256-sha256="

        fun canonicalSigningPayload(
            approvalId: String,
            challengeNonce: String,
            decision: String,
        ): ByteArray = "${approvalId.trim().lowercase(Locale.US)}|${challengeNonce.trim()}|${decision.trim().lowercase(Locale.US)}"
            .toByteArray(Charsets.UTF_8)

        fun verifyEcdsaP256Signature(
            signatureHeader: String?,
            approvalId: String,
            challengeNonce: String,
            decision: String,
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
                verifier.update(canonicalSigningPayload(approvalId, challengeNonce, decision))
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
) {
    fun toModelDescriptor(): ModelDescriptor = ModelDescriptor(
        id = id,
        displayName = name.ifBlank { id },
        route = InferenceRoute.CLOAK_DESKTOP,
        contextWindow = 65_536,
        supportsTools = true,
        supportsVision = capabilities.any { it.equals("vision", ignoreCase = true) },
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

    fun redactionViolations(): List<String> =
        listOf(id, name, family, quant).flatMap { CloakRedactionGuard.findViolations(it) }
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

// MARK: - Cloak Companion v3: Remote Desktop Controls & Idle Earn (CloakDoor, Darkbloom/Antseed, Emergency Lock)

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
    val activeAtKeyboard: Boolean = false,
    val idleSeconds: Int? = null,
    val earn: CloakEarnStatus = CloakEarnStatus(),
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

    fun redactionViolations(): List<String> {
        val fields = buildList {
            add(deviceName)
            earn.providers.forEach { p ->
                add(p.name)
                p.activeModel?.let { add(it) }
                p.formattedEarnedUSD?.let { add(it) }
                add(p.settlement)
                add(p.detail)
            }
        }
        return fields.flatMap { CloakRedactionGuard.findViolations(it) }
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
