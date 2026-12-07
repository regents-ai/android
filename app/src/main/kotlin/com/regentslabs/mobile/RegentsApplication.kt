package com.regentslabs.mobile

import android.app.Application
import android.content.ComponentCallbacks2
import com.regentslabs.mobile.core.network.BoundlessMppClient
import com.regentslabs.mobile.core.network.CloakCompanionClient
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
    val secureVaultStore = SecureVaultStore(application)
    val database = RegentsDatabase.build(application)
    val preferencesRepository = PreferencesRepository(application, secureVaultStore)
    val networkMonitor = NetworkMonitor(application)
    val deviceTelemetry = DeviceTelemetry(application)
    val speechController = LocalSpeechController(application)
    val documentExtractor = LocalDocumentExtractor(application)
    val onDeviceInferenceEngine = OnDeviceInferenceEngine(application)
    val notificationCoordinator = RegentsNotificationCoordinator(application)
    val cloakNsdDiscovery = CloakNsdDiscovery(application)
    val authManager = PrivyAuthManager(application, secureVaultStore)

    val apiClient = RegentsApiClient(
        baseUrl = BuildConfig.REGENTS_API_BASE_URL,
        writingOrderHost = BuildConfig.REGENTS_WRITING_ORDER_HOST,
        accessTokenProvider = { authManager.getAccessToken() },
        idTokenProvider = { authManager.getIdentityToken() },
    )
    val veniceClient = VenicePrivateClient()
    val boundlessClient = BoundlessMppClient()
    val cloakClient = CloakCompanionClient()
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
            container.onDeviceInferenceEngine.close()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::container.isInitialized) {
            container.onDeviceInferenceEngine.close()
        }
    }
}
