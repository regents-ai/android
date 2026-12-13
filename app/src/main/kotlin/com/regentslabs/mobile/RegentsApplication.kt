package com.regentslabs.mobile

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Build
import com.regentslabs.mobile.core.network.BoundlessMppClient
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.FeedbackSubmitter
import com.regentslabs.mobile.core.network.RegentsApiClient
import com.regentslabs.mobile.core.network.VenicePrivateClient
import com.regentslabs.mobile.data.auth.PrivyAuthManager
import com.regentslabs.mobile.data.hardware.DeviceTelemetry
import com.regentslabs.mobile.data.hardware.LocalDocumentExtractor
import com.regentslabs.mobile.data.hardware.LocalSpeechController
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.hardware.RegentsNotificationCoordinator
import com.regentslabs.mobile.data.local.PreferencesRepository
import com.regentslabs.mobile.data.local.RegentsDatabase
import com.regentslabs.mobile.data.network.CloakNsdDiscovery
import com.regentslabs.mobile.data.security.SecureVaultStore

class RegentsAppContainer(val application: Application) {
    val secureVaultStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { SecureVaultStore(application) }
    val database by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { RegentsDatabase.build(application) }
    val preferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PreferencesRepository(application, secureVaultStore)
    }
    val networkMonitor by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { NetworkMonitor(application) }
    val deviceTelemetry by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { DeviceTelemetry(application) }
    val speechController by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { LocalSpeechController(application) }
    val documentExtractor by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { LocalDocumentExtractor(application) }
    private val onDeviceEngineLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { OnDeviceInferenceEngine(application) }
    val onDeviceInferenceEngine: OnDeviceInferenceEngine by onDeviceEngineLazy
    val notificationCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RegentsNotificationCoordinator(application)
    }
    val cloakNsdDiscovery by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { CloakNsdDiscovery(application) }
    val authManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { PrivyAuthManager(application, secureVaultStore) }

    val apiClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RegentsApiClient(
            baseUrl = BuildConfig.REGENTS_API_BASE_URL,
            writingOrderHost = BuildConfig.REGENTS_WRITING_ORDER_HOST,
            accessTokenProvider = { authManager.getAccessToken() },
            idTokenProvider = { authManager.getIdentityToken() },
        )
    }
    val veniceClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { VenicePrivateClient() }
    val boundlessClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { BoundlessMppClient() }
    val cloakClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { CloakCompanionClient() }
    val feedbackSubmitter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FeedbackSubmitter(userAgentRelease = "Android ${Build.VERSION.RELEASE}")
    }

    fun closeInferenceEngineIfInitialized() {
        if (onDeviceEngineLazy.isInitialized()) {
            onDeviceEngineLazy.value.closeAsync()
        }
    }
}

class RegentsApplication : Application() {
    lateinit var container: RegentsAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = RegentsAppContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        val shouldReleaseEngine = level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        if (::container.isInitialized && shouldReleaseEngine) {
            container.closeInferenceEngineIfInitialized()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::container.isInitialized) {
            container.closeInferenceEngineIfInitialized()
        }
    }
}
