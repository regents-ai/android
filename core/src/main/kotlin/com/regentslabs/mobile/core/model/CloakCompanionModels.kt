package com.regentslabs.mobile.core.model

import com.regentslabs.mobile.core.security.CloakRedactionGuard
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

@Serializable
data class CloakPairedDevice(
    val deviceId: String,
    val deviceName: String,
    val endpointUrl: String,
    val tailscaleUrl: String? = null,
    val platform: String = "macOS",
    val cloakVersion: String? = null,
    val fingerprint: String? = null,
    val pairedAtEpochMs: Long,
    val lastSeenEpochMs: Long = pairedAtEpochMs,
    val activeTransport: String = "lan",
)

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

@Serializable
data class CloakWalletsSummaryResponse(
    val deviceName: String = "Cloak Desktop",
    val wallets: List<CloakWalletSummaryItem> = emptyList(),
    val signatureVerified: Boolean = false,
    val fetchedAtEpochMs: Long = 0L,
)

@Serializable
data class CloakPendingApproval(
    val id: String,
    val kind: String, // "spend", "sign", "tool", "export", "cloud_escalation"
    val title: String,
    val detail: String = "",
    val appName: String? = null,
    val amountMicroUnits: Long? = null,
    val recipient: String? = null,
    val riskLevel: String = "medium",
    val createdAt: String? = null,
    val expiresAt: String? = null,
) {
    val amount: BaseUSDC?
        get() = amountMicroUnits?.let { BaseUSDC.fromMicroUnits(it) }
}

@Serializable
data class CloakPendingApprovalsResponse(
    val approvals: List<CloakPendingApproval> = emptyList(),
)

/**
 * Encrypted `.cloakvault` Guardian bundle synchronized from Cloak Desktop and stored
 * under a biometric-gated Android Keystore AES-GCM key.
 *
 * Canonical checksum formula matching Cloak Desktop & Regents iOS 3.0:
 * `SHA256("$format|$version|$kdf|$rounds|$saltBase64|$ciphertextBase64")`
 */
@Serializable
data class CloakVaultGuardianBundle(
    val format: String,
    val version: Int,
    val kdf: String,
    val rounds: Int,
    val saltBase64: String,
    val ciphertextBase64: String,
    val checksumSha256: String,
    val walletCount: Int = 0,
    val deviceName: String = "Cloak Desktop",
    val createdAt: String? = null,
    val signatureVerified: Boolean = false,
) {
    sealed interface VerificationResult {
        data object Valid : VerificationResult
        data class Invalid(val reason: String) : VerificationResult
    }

    fun canonicalChecksumInput(): String =
        "$format|$version|$kdf|$rounds|$saltBase64|$ciphertextBase64"

    fun computeCanonicalSha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonicalChecksumInput().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun verify(): VerificationResult {
        if (format != EXPECTED_FORMAT) {
            return VerificationResult.Invalid("Unsupported vault format '$format'.")
        }
        if (version < 1) {
            return VerificationResult.Invalid("Invalid vault version $version.")
        }
        if (kdf.isBlank()) {
            return VerificationResult.Invalid("Missing vault KDF identifier.")
        }
        if (rounds < MIN_KDF_ROUNDS) {
            return VerificationResult.Invalid("KDF rounds $rounds is below minimum $MIN_KDF_ROUNDS.")
        }
        val saltBytes = runCatching { Base64.getDecoder().decode(saltBase64) }.getOrNull()
            ?: return VerificationResult.Invalid("Salt is not valid Base64.")
        if (saltBytes.size < MIN_SALT_BYTES) {
            return VerificationResult.Invalid("Salt length ${saltBytes.size}B is below minimum ${MIN_SALT_BYTES}B.")
        }
        val cipherBytes = runCatching { Base64.getDecoder().decode(ciphertextBase64) }.getOrNull()
            ?: return VerificationResult.Invalid("Ciphertext is not valid Base64.")
        if (cipherBytes.size < MIN_CIPHERTEXT_BYTES) {
            return VerificationResult.Invalid(
                "Ciphertext length ${cipherBytes.size}B is below minimum ${MIN_CIPHERTEXT_BYTES}B.",
            )
        }
        val metadataViolations = CloakRedactionGuard.findViolations("$deviceName ${createdAt.orEmpty()}")
        if (metadataViolations.isNotEmpty()) {
            return VerificationResult.Invalid(metadataViolations.first())
        }
        val expected = computeCanonicalSha256()
        if (!constantTimeEquals(expected, checksumSha256.trim().lowercase(Locale.US))) {
            return VerificationResult.Invalid("Canonical SHA-256 checksum mismatch.")
        }
        return VerificationResult.Valid
    }

    companion object {
        const val EXPECTED_FORMAT = "regents-cloak-wallet-vault"
        const val MIN_KDF_ROUNDS = 100_000
        const val MIN_SALT_BYTES = 16
        const val MIN_CIPHERTEXT_BYTES = 28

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

@Serializable
data class CloakTransferItem(
    val id: String,
    val kind: String = "note", // "note", "url", "text", "file"
    val title: String = "",
    val content: String = "",
    val direction: String = "from_desktop",
    val createdAt: String? = null,
)

@Serializable
data class CloakTransfersResponse(
    val transfers: List<CloakTransferItem> = emptyList(),
)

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
