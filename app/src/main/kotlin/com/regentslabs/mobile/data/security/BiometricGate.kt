package com.regentslabs.mobile.data.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

/**
 * Hardware biometric & device-credential confirmation gate matching iOS Face ID / Touch ID signing gates.
 * All callers MUST treat ONLY [Result.Authenticated] / [CryptoResult.Authenticated] as authorized (fail-closed).
 *
 * Callers take turns: the device shows one prompt at a time and androidx.biometric keeps one result
 * callback per activity, so a prompt started while another is up would take over that one's answer.
 * Each prompt is posted to the main thread, so a prompt that answered has had its screen removed before the
 * next one shows.
 */
object BiometricGate {

    private val promptTurn = Mutex()

    private const val NO_ACTIVITY = "Activity not available for biometric prompt."

    private const val ALLOWED_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private const val STRONG_BIOMETRIC_ONLY = BiometricManager.Authenticators.BIOMETRIC_STRONG

    sealed interface Result {
        data object Authenticated : Result
        data object Cancelled : Result
        data class Unavailable(val reason: String) : Result
        data class Failed(val message: String) : Result
    }

    sealed interface CryptoResult {
        data class Authenticated(val cryptoObject: BiometricPrompt.CryptoObject) : CryptoResult
        data object Cancelled : CryptoResult
        data class Unavailable(val reason: String) : CryptoResult
        data class Failed(val message: String) : CryptoResult
    }

    /** One prompt's answer, before each caller turns it into its own result type. */
    private sealed interface Answer {
        data class Succeeded(val result: BiometricPrompt.AuthenticationResult) : Answer
        data object Cancelled : Answer
        data object Unavailable : Answer
        data class Failed(val message: String) : Answer
    }

    fun isAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun isStrongBiometricAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(STRONG_BIOMETRIC_ONLY) == BiometricManager.BIOMETRIC_SUCCESS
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
            return Result.Unavailable(NO_ACTIVITY)
        }
        val manager = BiometricManager.from(activity)
        val status = manager.canAuthenticate(ALLOWED_AUTHENTICATORS)
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            return Result.Unavailable(capabilityLabel(activity))
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .apply { if (!description.isNullOrBlank()) setDescription(description) }
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .build()

        return when (val answer = showPrompt(activity) { authenticate(promptInfo) }) {
            is Answer.Succeeded -> Result.Authenticated
            Answer.Cancelled -> Result.Cancelled
            Answer.Unavailable -> Result.Unavailable(NO_ACTIVITY)
            is Answer.Failed -> Result.Failed(answer.message)
        }
    }

    /**
     * Hardware-backed Strong Biometric prompt bound to a Keystore [BiometricPrompt.CryptoObject]
     * (used to seal and unseal `.cloakvault` Recovery Guardian bundles).
     */
    suspend fun authenticateWithCrypto(
        activity: FragmentActivity?,
        title: String,
        subtitle: String,
        cryptoObject: BiometricPrompt.CryptoObject,
        description: String? = null,
    ): CryptoResult {
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            return CryptoResult.Unavailable(NO_ACTIVITY)
        }
        val manager = BiometricManager.from(activity)
        if (manager.canAuthenticate(STRONG_BIOMETRIC_ONLY) != BiometricManager.BIOMETRIC_SUCCESS) {
            return CryptoResult.Unavailable("Strong hardware biometric sensor not enrolled.")
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .apply { if (!description.isNullOrBlank()) setDescription(description) }
            .setAllowedAuthenticators(STRONG_BIOMETRIC_ONLY)
            .setNegativeButtonText("Cancel")
            .build()

        return when (val answer = showPrompt(activity) { authenticate(promptInfo, cryptoObject) }) {
            is Answer.Succeeded -> answer.result.cryptoObject?.let { CryptoResult.Authenticated(it) }
                ?: CryptoResult.Failed("Hardware biometric did not unlock Keystore cipher.")
            Answer.Cancelled -> CryptoResult.Cancelled
            Answer.Unavailable -> CryptoResult.Unavailable(NO_ACTIVITY)
            is Answer.Failed -> CryptoResult.Failed(answer.message)
        }
    }

    /**
     * Shows one prompt once it is the caller's turn, and makes sure the turn always ends.
     *
     * The activity check and [start] run as one step on the main thread: the library silently refuses a prompt
     * once the activity has saved its state, so that prompt would never answer.
     *
     * When the activity is destroyed for any reason the call ends as [Answer.Cancelled], its prompt is closed and
     * the person presses again. The library is built to carry an answer across a rebuilt activity (rotation, a
     * dark mode or font change), but that is not proven on a device, and a turn that never ended would block
     * every later prompt, the app-unlock prompt included. Until the system confirms that close, the library
     * still counts the old prompt as showing: a press made in that instant ends as cancelled without a prompt.
     */
    private suspend fun showPrompt(activity: FragmentActivity, start: BiometricPrompt.() -> Unit): Answer =
        promptTurn.withLock {
            suspendCancellableCoroutine { cont ->
                val executor = ContextCompat.getMainExecutor(activity)
                var prompt: BiometricPrompt? = null
                lateinit var activityGone: LifecycleEventObserver

                // Runs on the main thread: the prompt's callbacks, the start step and the lifecycle event all do.
                fun finish(answer: Answer) {
                    activity.lifecycle.removeObserver(activityGone)
                    if (cont.isActive) cont.resume(answer)
                }

                activityGone = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_DESTROY) {
                        finish(Answer.Cancelled)
                        runCatching { prompt?.cancelAuthentication() }
                    }
                }
                val callback = object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        finish(Answer.Succeeded(result))
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                            errorCode == BiometricPrompt.ERROR_CANCELED
                        finish(if (cancelled) Answer.Cancelled else Answer.Failed(errString.toString()))
                    }
                }

                executor.execute {
                    if (!cont.isActive) return@execute
                    if (!activity.canShowPrompt()) {
                        finish(Answer.Unavailable)
                        return@execute
                    }
                    runCatching {
                        activity.lifecycle.addObserver(activityGone)
                        prompt = BiometricPrompt(activity, executor, callback).apply(start)
                    }.onFailure { err ->
                        runCatching { prompt?.cancelAuthentication() }
                        finish(Answer.Failed(err.message ?: "Biometric prompt failed to start."))
                    }
                }

                cont.invokeOnCancellation {
                    activity.runOnUiThread {
                        activity.lifecycle.removeObserver(activityGone)
                        runCatching { prompt?.cancelAuthentication() }
                    }
                }
            }
        }

    private fun FragmentActivity.canShowPrompt(): Boolean =
        !isFinishing && !isDestroyed && !supportFragmentManager.isStateSaved
}
