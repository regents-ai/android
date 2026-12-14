package com.regentslabs.mobile.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.AesGcmKeyManager
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed encrypted storage built on Google Tink (Android Keystore master key)
 * plus a dedicated biometric-gated Android Keystore AES-256-GCM key for `.cloakvault` Guardian bundles.
 */
class SecureVaultStore(private val context: Context) {

    private val vaultPrefs by lazy {
        context.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val aead: Aead by lazy {
        AeadConfig.register()
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(context, TINK_KEYSET_NAME, TINK_PREFS_NAME)
            .withKeyTemplate(AesGcmKeyManager.aes256GcmTemplate())
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
        keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    suspend fun putSecret(key: String, value: String) = withContext(Dispatchers.IO) {
        val ciphertext = aead.encrypt(value.toByteArray(Charsets.UTF_8), key.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        vaultPrefs.edit().putString(key, encoded).apply()
    }

    suspend fun getSecret(key: String): String? = withContext(Dispatchers.IO) {
        val encoded = vaultPrefs.getString(key, null) ?: return@withContext null
        runCatching {
            val ciphertext = Base64.decode(encoded, Base64.NO_WRAP)
            aead.decrypt(ciphertext, key.toByteArray(Charsets.UTF_8)).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun removeSecret(key: String) = withContext(Dispatchers.IO) {
        vaultPrefs.edit().remove(key).apply()
    }

    /**
     * Stores a Cloak Desktop bearer token scoped to a specific paired [deviceId] (supporting up to
     * 8 paired desktops cleanly without token cross-contamination).
     */
    suspend fun putCloakBearerToken(deviceId: String, token: String) {
        putSecret(cloakBearerTokenKey(deviceId), token)
    }

    /**
     * Loads the bearer token for [deviceId], transparently migrating any legacy single-desktop
     * [KEY_CLOAK_BEARER_TOKEN] secret on first read so existing pairings never break.
     */
    suspend fun getCloakBearerToken(deviceId: String): String? {
        val scopedKey = cloakBearerTokenKey(deviceId)
        getSecret(scopedKey)?.let { return it }
        val legacy = getSecret(KEY_CLOAK_BEARER_TOKEN) ?: return null
        putSecret(scopedKey, legacy)
        removeSecret(KEY_CLOAK_BEARER_TOKEN)
        return legacy
    }

    suspend fun removeCloakBearerToken(deviceId: String) {
        removeSecret(cloakBearerTokenKey(deviceId))
    }

    suspend fun encryptBlob(plaintext: String, associatedData: String): String = withContext(Dispatchers.IO) {
        val encrypted = aead.encrypt(
            plaintext.toByteArray(Charsets.UTF_8),
            associatedData.toByteArray(Charsets.UTF_8),
        )
        Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    suspend fun decryptBlob(encodedCiphertext: String, associatedData: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = Base64.decode(encodedCiphertext, Base64.NO_WRAP)
            aead.decrypt(bytes, associatedData.toByteArray(Charsets.UTF_8)).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    /**
     * Seals the verified `.cloakvault` Guardian bundle on disk using a hardware biometric-authenticated
     * AES-256-GCM [Cipher] unlocked via `BiometricPrompt.CryptoObject`.
     */
    suspend fun saveGuardianBundleWithCipher(bundleJson: String, authenticatedCipher: Cipher): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                authenticatedCipher.updateAAD(GUARDIAN_AAD.toByteArray(Charsets.UTF_8))
                val ciphertext = authenticatedCipher.doFinal(bundleJson.toByteArray(Charsets.UTF_8))
                val iv = authenticatedCipher.iv ?: return@runCatching false
                val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
                val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
                guardianFile().writeText("$BIO_V1_PREFIX$ivB64:$ctB64", Charsets.UTF_8)
                true
            }.getOrDefault(false)
        }

    /**
     * Decrypts a biometric-sealed (`bio-v1`) `.cloakvault` Guardian bundle from disk using a
     * Keystore AES-256-GCM [Cipher] initialized with [peekGuardianBundleIv] and unlocked via `CryptoObject`.
     */
    suspend fun loadGuardianBundleWithCipher(authenticatedCipher: Cipher): String? = withContext(Dispatchers.IO) {
        val file = guardianFile()
        if (!file.exists()) return@withContext null
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        if (!raw.startsWith(BIO_V1_PREFIX)) return@withContext null
        val parts = raw.removePrefix(BIO_V1_PREFIX).split(':', limit = 2)
        if (parts.size != 2) return@withContext null
        runCatching {
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            authenticatedCipher.updateAAD(GUARDIAN_AAD.toByteArray(Charsets.UTF_8))
            authenticatedCipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    /**
     * Returns the GCM IV if the `.cloakvault` file on disk is sealed with the biometric Keystore key (`bio-v1`).
     */
    suspend fun peekGuardianBundleIv(): ByteArray? = withContext(Dispatchers.IO) {
        val file = guardianFile()
        if (!file.exists()) return@withContext null
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        if (!raw.startsWith(BIO_V1_PREFIX)) return@withContext null
        val ivB64 = raw.removePrefix(BIO_V1_PREFIX).substringBefore(':', "")
        if (ivB64.isEmpty()) return@withContext null
        runCatching { Base64.decode(ivB64, Base64.NO_WRAP) }.getOrNull()
    }

    suspend fun isGuardianBiometricSealed(): Boolean = peekGuardianBundleIv() != null

    /**
     * Fallback Tink Android Keystore AEAD sealing for devices without Strong Biometric hardware enrolled
     * (still gated by fail-closed device-credential authentication at the caller).
     */
    suspend fun saveGuardianBundleJson(bundleJson: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val file = guardianFile()
            val sealed = encryptBlob(bundleJson, GUARDIAN_AAD)
            file.writeText("$TINK_V1_PREFIX$sealed", Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /**
     * Loads a Tink-sealed (or legacy unprefixed) `.cloakvault` Guardian bundle from disk.
     * Returns null if the file is sealed with a hardware biometric CryptoObject (`bio-v1`), which
     * requires [loadGuardianBundleWithCipher] after biometric confirmation.
     */
    suspend fun loadGuardianBundleJson(): String? = withContext(Dispatchers.IO) {
        val file = guardianFile()
        if (!file.exists()) return@withContext null
        val sealed = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        if (sealed.startsWith(BIO_V1_PREFIX)) return@withContext null
        val payload = sealed.removePrefix(TINK_V1_PREFIX)
        decryptBlob(payload, GUARDIAN_AAD)
    }

    suspend fun deleteGuardianBundle() = withContext(Dispatchers.IO) {
        val file = guardianFile()
        if (file.exists()) {
            file.delete()
        }
    }

    fun hasGuardianBundle(): Boolean = guardianFile().exists()

    /**
     * Creates a Keystore AES-256-GCM [Cipher] backed by a per-use Strong Biometric Keystore key
     * for `BiometricPrompt.CryptoObject` sealing (`iv == null`) or unsealing (`iv != null`).
     */
    fun createGuardianBiometricCipher(iv: ByteArray? = null): Cipher? = runCatching {
        val key = ensureBiometricKeystoreKeyExists() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (iv == null) {
            try {
                cipher.init(Cipher.ENCRYPT_MODE, key)
            } catch (_: android.security.keystore.KeyPermanentlyInvalidatedException) {
                // C12: Regenerate invalidated biometric key on fresh seal so sealing stays biometric-backed after new enrollment.
                val freshKey = regenerateBiometricKeystoreKey() ?: return null
                cipher.init(Cipher.ENCRYPT_MODE, freshKey)
            }
        } else {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        cipher
    }.getOrNull()

    private fun regenerateBiometricKeystoreKey(): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(GUARDIAN_BIOMETRIC_ALIAS)) {
            keyStore.deleteEntry(GUARDIAN_BIOMETRIC_ALIAS)
        }
        ensureBiometricKeystoreKeyExists()
    }.getOrNull()

    private fun ensureBiometricKeystoreKeyExists(): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(GUARDIAN_BIOMETRIC_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val specBuilder = KeyGenParameterSpec.Builder(
            GUARDIAN_BIOMETRIC_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        // Timeout 0 = require per-use BiometricPrompt.CryptoObject unlock on every encrypt/decrypt (minSdk is 30 / R).
        specBuilder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)

        keyGenerator.init(specBuilder.build())
        keyGenerator.generateKey()
    }.getOrNull()

    /**
     * Exports the SPKI Base64 public key matching the device's Android Keystore ECDSA P-256 signing key
     * so Cloak Desktop can cryptographically verify remote approval signatures (C2).
     */
    suspend fun getCloakApprovalPublicKeySpkiB64(): String? = withContext(Dispatchers.IO) {
        runCatching {
            ensureCloakApprovalEcPrivateKey() ?: return@withContext null
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val cert = keyStore.getCertificate(CLOAK_APPROVAL_EC_ALIAS) ?: return@withContext null
            val encoded = cert.publicKey?.encoded ?: return@withContext null
            Base64.encodeToString(encoded, Base64.NO_WRAP)
        }.getOrNull()
    }

    /**
     * Signs an exact-effect RFC 8785 JCS `ApprovalBindingV3` decision payload (`"v3|<decision>|<jcs>"`)
     * using the Android Keystore ECDSA P-256 device key, formatted with Cloak's `"p256-der-base64:"` prefix.
     */
    suspend fun signCloakApprovalBindingV3(
        binding: com.regentslabs.mobile.core.model.CloakApprovalBindingV3,
        decision: String,
    ): String? = signCloakApprovalPayload(
        com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest.canonicalSigningPayloadV3(
            binding = binding,
            decision = decision,
        )
    )

    /**
     * Signs a Cloak Desktop remote approval decision using v2 canonical payload binding the exact
     * action kind, canonical micro-USD amount, destination, title, and summary (C3).
     */
    suspend fun signCloakApprovalDecision(
        approval: com.regentslabs.mobile.core.model.CloakPendingApproval,
        decision: String,
    ): String? = signCloakApprovalPayload(
        com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest.canonicalSigningPayload(
            approval = approval,
            decision = decision,
        )
    )

    /**
     * Legacy v1 signature helper matching Cloak Desktop `verifyApprovalSignature` (`"<id>|<nonce>|<decision>"`).
     */
    suspend fun signCloakApprovalDecision(
        approvalId: String,
        challengeNonce: String,
        decision: String,
    ): String? = signCloakApprovalPayload(
        com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest.canonicalSigningPayload(
            approvalId = approvalId,
            challengeNonce = challengeNonce,
            decision = decision,
        )
    )

    private suspend fun signCloakApprovalPayload(payload: ByteArray): String? = withContext(Dispatchers.IO) {
        runCatching {
            val privateKey = ensureCloakApprovalEcPrivateKey() ?: return@withContext null
            val signer = Signature.getInstance("SHA256withECDSA")
            signer.initSign(privateKey)
            signer.update(payload)
            val derSig = signer.sign()
            com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest.APPROVAL_SIGNATURE_PREFIX +
                Base64.encodeToString(derSig, Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun ensureCloakApprovalEcPrivateKey(): java.security.PrivateKey? = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(CLOAK_APPROVAL_EC_ALIAS, null) as? java.security.PrivateKey)?.let { return it }

        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            CLOAK_APPROVAL_EC_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        kpg.initialize(spec)
        kpg.generateKeyPair().private
    }.getOrNull()

    private fun guardianFile(): File = File(context.noBackupFilesDir, GUARDIAN_FILE_NAME)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_URI = "android-keystore://regents_master_aead_v1"
        private const val TINK_KEYSET_NAME = "regents_tink_keyset_v1"
        private const val TINK_PREFS_NAME = "regents_tink_keyset_prefs"
        private const val VAULT_PREFS_NAME = "regents_secure_vault_v1"
        private const val GUARDIAN_BIOMETRIC_ALIAS = "regents_cloak_guardian_bio_v2"
        private const val CLOAK_APPROVAL_EC_ALIAS = "regents_cloak_approval_ec_p256_v1"
        private const val GUARDIAN_FILE_NAME = "cloak_vault_guardian.sealed"
        private const val GUARDIAN_AAD = "regents-cloak-guardian-v1"
        private const val BIO_V1_PREFIX = "bio-v1:"
        private const val TINK_V1_PREFIX = "tink-v1:"

        const val KEY_VENICE_API_KEY = "venice_api_key"
        const val KEY_BOUNDLESS_API_KEY = "boundless_api_key"
        const val KEY_CLOAK_BEARER_TOKEN = "cloak_bearer_token"
        const val KEY_DEMO_SESSION_USER = "demo_session_user"
        const val KEY_OFFLINE_WALLET_SNAPSHOT = "offline_wallet_snapshot_v1"
        const val KEY_OFFLINE_CHAT_OUTBOX = "offline_chat_outbox_v1"

        fun cloakBearerTokenKey(deviceId: String): String =
            "cloak_bearer_token_${deviceId.trim()}"
    }
}
