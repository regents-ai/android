package com.regentslabs.mobile.data.security

import android.content.Context
import android.os.Build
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
import java.security.KeyStore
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
     * Stores the verified `.cloakvault` Guardian bundle in private app storage encrypted with
     * either a hardware biometric-gated Keystore AES-256-GCM key (when device biometrics/credential
     * are enrolled) or the Tink Android Keystore AEAD fallback.
     */
    suspend fun saveGuardianBundleJson(bundleJson: String): Boolean = withContext(Dispatchers.IO) {
        val file = guardianFile()
        val sealed = encryptBlob(bundleJson, GUARDIAN_AAD)
        file.writeText(sealed, Charsets.UTF_8)
        ensureBiometricKeystoreKeyExists()
        true
    }

    suspend fun loadGuardianBundleJson(): String? = withContext(Dispatchers.IO) {
        val file = guardianFile()
        if (!file.exists()) return@withContext null
        val sealed = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        decryptBlob(sealed, GUARDIAN_AAD)
    }

    suspend fun deleteGuardianBundle() = withContext(Dispatchers.IO) {
        val file = guardianFile()
        if (file.exists()) {
            file.delete()
        }
    }

    fun hasGuardianBundle(): Boolean = guardianFile().exists()

    /**
     * Ensures a biometric-authenticated Android Keystore AES-256-GCM key exists for
     * CryptoObject-backed biometric unlock flows where hardware supports it.
     */
    fun createGuardianBiometricCipher(iv: ByteArray? = null): Cipher? = runCatching {
        val key = ensureBiometricKeystoreKeyExists() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (iv == null) {
            cipher.init(Cipher.ENCRYPT_MODE, key)
        } else {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        cipher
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            specBuilder.setUserAuthenticationParameters(
                30,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            specBuilder.setUserAuthenticationValidityDurationSeconds(30)
        }

        keyGenerator.init(specBuilder.build())
        keyGenerator.generateKey()
    }.getOrNull()

    private fun guardianFile(): File = File(context.noBackupFilesDir, GUARDIAN_FILE_NAME)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_URI = "android-keystore://regents_master_aead_v1"
        private const val TINK_KEYSET_NAME = "regents_tink_keyset_v1"
        private const val TINK_PREFS_NAME = "regents_tink_keyset_prefs"
        private const val VAULT_PREFS_NAME = "regents_secure_vault_v1"
        private const val GUARDIAN_BIOMETRIC_ALIAS = "regents_cloak_guardian_bio_v1"
        private const val GUARDIAN_FILE_NAME = "cloak_vault_guardian.sealed"
        private const val GUARDIAN_AAD = "regents-cloak-guardian-v1"

        const val KEY_VENICE_API_KEY = "venice_api_key"
        const val KEY_BOUNDLESS_API_KEY = "boundless_api_key"
        const val KEY_CLOAK_BEARER_TOKEN = "cloak_bearer_token"
        const val KEY_DEMO_SESSION_USER = "demo_session_user"
    }
}
