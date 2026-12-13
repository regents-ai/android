package com.regentslabs.mobile.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyState
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.ui.theme.RegentAppearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.regentsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "regents_mobile_preferences_v3",
)

data class RegentsPreferences(
    val privacyState: RegentUniversalPrivacyState = RegentUniversalPrivacyState(),
    val privacyShieldEnabled: Boolean = true,
    val reviewBeforeCloudSend: Boolean = false,
    val customPrivateEntities: List<String> = emptyList(),
    val activeRoute: InferenceRoute = InferenceRoute.ON_DEVICE,
    val activeModelId: String = DefaultModels.ON_DEVICE_DEFAULT_ID,
    val inferenceParameters: InferenceParameters = InferenceParameters.BALANCED,
    val systemPromptPresetId: String = "default",
    val boundlessGatewayUrl: String = "https://api.inference.boundless.network/mpp",
    val biometricAppLockEnabled: Boolean = false,
    val pairedCloakDevice: CloakPairedDevice? = null,
    val expressFundingDismissed: Boolean = false,
    val dismissedTrioSetupGuide: Boolean = false,
    val readAloudEnabled: Boolean = false,
    val reducedMotionOverride: Boolean = false,
    val selectedTabIndex: Int = 0,
    val appearance: RegentAppearance = RegentAppearance.YUKON_PAPER,
    val notificationPermissionRequested: Boolean = false,
)

class PreferencesRepository(
    private val context: Context,
    private val secureVaultStore: SecureVaultStore,
) {

    private val json: Json = RegentsJson.default

    val preferences: Flow<RegentsPreferences> = context.regentsDataStore.data.map { prefs ->
        val privacyState = prefs[KEY_PRIVACY_STATE_JSON]
            ?.let { runCatching { json.decodeFromString<RegentUniversalPrivacyState>(it) }.getOrNull() }
            ?: RegentUniversalPrivacyState()
        val activeRoute = prefs[KEY_ACTIVE_ROUTE]
            ?.let { runCatching { InferenceRoute.valueOf(it) }.getOrNull() }
            ?: InferenceRoute.ON_DEVICE
        val inferenceParams = prefs[KEY_INFERENCE_PARAMS_JSON]
            ?.let { runCatching { json.decodeFromString<InferenceParameters>(it) }.getOrNull() }
            ?: InferenceParameters.BALANCED

        // Decrypt Tink-sealed customPrivateEntities; lazily migrate any legacy plaintext value.
        val entitiesPlain = prefs[KEY_CUSTOM_ENTITIES_ENC]
            ?.let { secureVaultStore.decryptBlob(it, AAD_CUSTOM_ENTITIES) }
            ?: prefs[KEY_CUSTOM_ENTITIES]?.also { legacy ->
                migrateLegacyEntities(legacy)
            }
        val entities = entitiesPlain
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        // Decrypt Tink-sealed pairedCloakDevice; lazily migrate any legacy plaintext JSON.
        val pairedCloakJson = prefs[KEY_PAIRED_CLOAK_ENC]
            ?.let { secureVaultStore.decryptBlob(it, AAD_PAIRED_CLOAK) }
            ?: prefs[KEY_PAIRED_CLOAK_JSON]?.also { legacy ->
                migrateLegacyPairedCloak(legacy)
            }
        val pairedCloak = pairedCloakJson
            ?.let { runCatching { json.decodeFromString<CloakPairedDevice>(it) }.getOrNull() }

        RegentsPreferences(
            privacyState = privacyState,
            privacyShieldEnabled = prefs[KEY_PRIVACY_SHIELD] ?: true,
            reviewBeforeCloudSend = prefs[KEY_REVIEW_CLOUD] ?: false,
            customPrivateEntities = entities,
            activeRoute = activeRoute,
            activeModelId = DefaultModels.normalizeModelId(prefs[KEY_ACTIVE_MODEL_ID]),
            inferenceParameters = inferenceParams,
            systemPromptPresetId = prefs[KEY_SYSTEM_PROMPT_PRESET] ?: "default",
            boundlessGatewayUrl = prefs[KEY_BOUNDLESS_GATEWAY]
                ?: "https://api.inference.boundless.network/mpp",
            biometricAppLockEnabled = prefs[KEY_BIOMETRIC_LOCK] ?: false,
            pairedCloakDevice = pairedCloak,
            expressFundingDismissed = prefs[KEY_EXPRESS_FUNDING_DISMISSED] ?: false,
            dismissedTrioSetupGuide = prefs[KEY_DISMISSED_TRIO_SETUP_GUIDE] ?: false,
            readAloudEnabled = prefs[KEY_READ_ALOUD] ?: false,
            reducedMotionOverride = prefs[KEY_REDUCED_MOTION_OVERRIDE] ?: false,
            selectedTabIndex = prefs[KEY_SELECTED_TAB]?.toIntOrNull()?.coerceIn(0, 3) ?: 0,
            appearance = prefs[KEY_APPEARANCE]
                ?.let { runCatching { RegentAppearance.valueOf(it) }.getOrNull() }
                ?: RegentAppearance.YUKON_PAPER,
            notificationPermissionRequested = prefs[KEY_NOTIFICATION_PERMISSION_REQUESTED] ?: false,
        )
    }.flowOn(Dispatchers.IO)

    private suspend fun migrateLegacyEntities(legacyPlain: String) {
        val sealed = runCatching { secureVaultStore.encryptBlob(legacyPlain, AAD_CUSTOM_ENTITIES) }.getOrNull() ?: return
        context.regentsDataStore.edit {
            it[KEY_CUSTOM_ENTITIES_ENC] = sealed
            it.remove(KEY_CUSTOM_ENTITIES)
        }
    }

    private suspend fun migrateLegacyPairedCloak(legacyJson: String) {
        val sealed = runCatching { secureVaultStore.encryptBlob(legacyJson, AAD_PAIRED_CLOAK) }.getOrNull() ?: return
        context.regentsDataStore.edit {
            it[KEY_PAIRED_CLOAK_ENC] = sealed
            it.remove(KEY_PAIRED_CLOAK_JSON)
        }
    }

    suspend fun setPrivacyState(state: RegentUniversalPrivacyState) {
        context.regentsDataStore.edit {
            it[KEY_PRIVACY_STATE_JSON] = json.encodeToString(state)
            if (state.isMasterEnabled) {
                it[KEY_PRIVACY_SHIELD] = true
            }
        }
    }

    /**
     * Atomically updates [RegentUniversalPrivacyState] inside DataStore's serialized transaction
     * so rapid consecutive privacy switches never overwrite each other.
     */
    suspend fun updatePrivacyState(
        transform: (RegentUniversalPrivacyState) -> RegentUniversalPrivacyState,
    ): RegentUniversalPrivacyState {
        var result = RegentUniversalPrivacyState()
        context.regentsDataStore.edit { prefs ->
            val current = prefs[KEY_PRIVACY_STATE_JSON]
                ?.let { runCatching { json.decodeFromString<RegentUniversalPrivacyState>(it) }.getOrNull() }
                ?: RegentUniversalPrivacyState()
            val next = transform(current)
            result = next
            prefs[KEY_PRIVACY_STATE_JSON] = json.encodeToString(next)
            if (next.isMasterEnabled) {
                prefs[KEY_PRIVACY_SHIELD] = true
            }
        }
        return result
    }

    suspend fun setPrivacyShieldEnabled(enabled: Boolean) {
        context.regentsDataStore.edit { it[KEY_PRIVACY_SHIELD] = enabled }
    }

    suspend fun setReviewBeforeCloudSend(enabled: Boolean) {
        context.regentsDataStore.edit { it[KEY_REVIEW_CLOUD] = enabled }
    }

    suspend fun setInferenceParameters(params: InferenceParameters) {
        context.regentsDataStore.edit {
            it[KEY_INFERENCE_PARAMS_JSON] = json.encodeToString(params.clamped())
        }
    }

    suspend fun setSystemPromptPresetId(presetId: String) {
        context.regentsDataStore.edit { it[KEY_SYSTEM_PROMPT_PRESET] = presetId }
    }

    suspend fun setCustomPrivateEntities(entities: List<String>) {
        val normalized = entities.map { item -> item.trim() }
            .filter { item -> item.isNotEmpty() }
            .distinct()
            .joinToString("\n")
        val sealed = secureVaultStore.encryptBlob(normalized, AAD_CUSTOM_ENTITIES)
        context.regentsDataStore.edit {
            it[KEY_CUSTOM_ENTITIES_ENC] = sealed
            it.remove(KEY_CUSTOM_ENTITIES)
        }
    }

    suspend fun setActiveRouteAndModel(route: InferenceRoute, modelId: String) {
        context.regentsDataStore.edit {
            it[KEY_ACTIVE_ROUTE] = route.name
            it[KEY_ACTIVE_MODEL_ID] = modelId
        }
    }

    suspend fun setBoundlessGatewayUrl(url: String) {
        context.regentsDataStore.edit { it[KEY_BOUNDLESS_GATEWAY] = url.trim() }
    }

    suspend fun setBiometricAppLock(enabled: Boolean) {
        context.regentsDataStore.edit { it[KEY_BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setPairedCloakDevice(device: CloakPairedDevice?) {
        if (device == null) {
            context.regentsDataStore.edit {
                it.remove(KEY_PAIRED_CLOAK_ENC)
                it.remove(KEY_PAIRED_CLOAK_JSON)
            }
        } else {
            val sealed = secureVaultStore.encryptBlob(json.encodeToString(device), AAD_PAIRED_CLOAK)
            context.regentsDataStore.edit {
                it[KEY_PAIRED_CLOAK_ENC] = sealed
                it.remove(KEY_PAIRED_CLOAK_JSON)
            }
        }
    }

    suspend fun setExpressFundingDismissed(dismissed: Boolean) {
        context.regentsDataStore.edit { it[KEY_EXPRESS_FUNDING_DISMISSED] = dismissed }
    }

    suspend fun setDismissedTrioSetupGuide(dismissed: Boolean) {
        context.regentsDataStore.edit { it[KEY_DISMISSED_TRIO_SETUP_GUIDE] = dismissed }
    }

    suspend fun setReadAloudEnabled(enabled: Boolean) {
        context.regentsDataStore.edit { it[KEY_READ_ALOUD] = enabled }
    }

    suspend fun setReducedMotionOverride(enabled: Boolean) {
        context.regentsDataStore.edit { it[KEY_REDUCED_MOTION_OVERRIDE] = enabled }
    }

    suspend fun setSelectedTabIndex(index: Int) {
        context.regentsDataStore.edit { it[KEY_SELECTED_TAB] = index.coerceIn(0, 3).toString() }
    }

    suspend fun setAppearance(appearance: RegentAppearance) {
        context.regentsDataStore.edit { it[KEY_APPEARANCE] = appearance.name }
    }

    suspend fun setNotificationPermissionRequested(requested: Boolean) {
        context.regentsDataStore.edit { it[KEY_NOTIFICATION_PERMISSION_REQUESTED] = requested }
    }

    companion object {
        private const val AAD_CUSTOM_ENTITIES = "prefs:custom_private_entities_v1"
        private const val AAD_PAIRED_CLOAK = "prefs:paired_cloak_device_v1"

        private val KEY_PRIVACY_STATE_JSON = stringPreferencesKey("universal_privacy_state_json")
        private val KEY_PRIVACY_SHIELD = booleanPreferencesKey("privacy_shield_enabled")
        private val KEY_REVIEW_CLOUD = booleanPreferencesKey("review_before_cloud_send")
        private val KEY_CUSTOM_ENTITIES = stringPreferencesKey("custom_private_entities")
        private val KEY_CUSTOM_ENTITIES_ENC = stringPreferencesKey("custom_private_entities_enc")
        private val KEY_ACTIVE_ROUTE = stringPreferencesKey("active_inference_route")
        private val KEY_ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
        private val KEY_INFERENCE_PARAMS_JSON = stringPreferencesKey("inference_parameters_json")
        private val KEY_SYSTEM_PROMPT_PRESET = stringPreferencesKey("system_prompt_preset_id")
        private val KEY_BOUNDLESS_GATEWAY = stringPreferencesKey("boundless_gateway_url")
        private val KEY_BIOMETRIC_LOCK = booleanPreferencesKey("biometric_app_lock")
        private val KEY_PAIRED_CLOAK_JSON = stringPreferencesKey("paired_cloak_device_json")
        private val KEY_PAIRED_CLOAK_ENC = stringPreferencesKey("paired_cloak_device_enc")
        private val KEY_EXPRESS_FUNDING_DISMISSED = booleanPreferencesKey("express_funding_dismissed")
        private val KEY_DISMISSED_TRIO_SETUP_GUIDE = booleanPreferencesKey("dismissed_trio_setup_guide")
        private val KEY_READ_ALOUD = booleanPreferencesKey("read_aloud_enabled")
        private val KEY_REDUCED_MOTION_OVERRIDE = booleanPreferencesKey("reduced_motion_override")
        private val KEY_SELECTED_TAB = stringPreferencesKey("selected_tab_index")
        private val KEY_APPEARANCE = stringPreferencesKey("regent_appearance_mode")
        private val KEY_NOTIFICATION_PERMISSION_REQUESTED = booleanPreferencesKey("notification_permission_requested")
    }
}
