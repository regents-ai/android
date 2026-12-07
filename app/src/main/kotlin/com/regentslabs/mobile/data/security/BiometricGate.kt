package com.regentslabs.mobile.data.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Hardware biometric & device-credential confirmation gate matching iOS Face ID / Touch ID signing gates.
 */
object BiometricGate {

    private const val ALLOWED_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

    sealed interface Result {
        data object Authenticated : Result
        data object Cancelled : Result
        data class Unavailable(val reason: String) : Result
        data class Failed(val message: String) : Result
    }

    fun isAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun capabilityLabel(context: Context): String {
        val manager = BiometricManager.from(context)
        return when (manager.canAuthenticate(ALLOWED_AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> "Biometrics or Device Lock ready"
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "No biometric or screen lock enrolled"
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "No biometric sensor on this device"
            else -> "Device authentication unavailable"
        }
    }

    suspend fun authenticate(
        activity: FragmentActivity?,
        title: String,
        subtitle: String,
        description: String? = null,
    ): Result {
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            return Result.Unavailable("Activity not available for biometric prompt.")
        }
        val manager = BiometricManager.from(activity)
        val status = manager.canAuthenticate(ALLOWED_AUTHENTICATORS)
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            return Result.Unavailable(capabilityLabel(activity))
        }

        return suspendCancellableCoroutine { cont ->
            val executor = ContextCompat.getMainExecutor(activity)
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (cont.isActive) cont.resume(Result.Authenticated)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!cont.isActive) return
                    val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    cont.resume(if (cancelled) Result.Cancelled else Result.Failed(errString.toString()))
                }
            }

            val prompt = BiometricPrompt(activity, executor, callback)
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .apply { if (!description.isNullOrBlank()) setDescription(description) }
                .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                .build()

            activity.runOnUiThread {
                prompt.authenticate(promptInfo)
            }

            cont.invokeOnCancellation {
                activity.runOnUiThread {
                    runCatching { prompt.cancelAuthentication() }
                }
            }
        }
    }
}
