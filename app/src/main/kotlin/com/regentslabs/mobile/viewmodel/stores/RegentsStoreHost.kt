package com.regentslabs.mobile.viewmodel.stores

import com.regentslabs.mobile.RegentsAppContainer
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.network.VeniceAuth
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentsUiEffect
import com.regentslabs.mobile.viewmodel.RegentsUiState
import com.regentslabs.mobile.widget.RegentsWalletWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared state host injected into each focused domain store (`NavigationRouterStore`, `WalletStore`,
 * `ChatStore`, `AgentsStore`, `CloakCompanionStore`) coordinated by `RegentsAppViewModel`.
 */
class RegentsStoreHost(
    val container: RegentsAppContainer,
    val scope: CoroutineScope,
    val uiState: MutableStateFlow<RegentsUiState>,
    val effectsChannel: Channel<RegentsUiEffect>,
) {
    val json: Json = RegentsJson.default

    // Owns isSubmittingAction for every store: actions still running, so progress shows until the last one ends.
    // Never blocks a press.
    private val actionsInFlight = AtomicInteger()

    val state: RegentsUiState
        get() = uiState.value

    fun updateState(transform: (RegentsUiState) -> RegentsUiState) {
        uiState.update(transform)
    }

    /** Call when an action starts, and [endAction] in its `finally`. */
    fun beginAction() {
        actionsInFlight.incrementAndGet()
        uiState.update { it.copy(isSubmittingAction = actionsInFlight.get() > 0) }
    }

    fun endAction() {
        actionsInFlight.updateAndGet { (it - 1).coerceAtLeast(0) }
        uiState.update { it.copy(isSubmittingAction = actionsInFlight.get() > 0) }
    }

    fun emitEffect(effect: RegentsUiEffect) {
        effectsChannel.trySend(effect)
    }

    fun postSnackbar(message: String) {
        uiState.update { it.copy(snackbarMessage = message) }
    }

    fun openModal(modal: ActiveModalSheet) {
        uiState.update { it.copy(activeModal = modal) }
    }

    fun dismissModal() {
        uiState.update { it.copy(activeModal = null, generatedPairingCode = null) }
    }

    fun syncHomeScreenWidget() {
        val current = uiState.value
        runCatching {
            RegentsWalletWidgetProvider.updateSnapshot(
                context = container.application,
                formattedBalance = if (current.isSignedIn) current.smartAccountUsdc.formattedDollars() else "$0.00",
                maskWidgets = !current.isSignedIn || current.preferences.privacyState.maskWidgets,
                pendingApprovals = if (current.isSignedIn) current.pendingApprovalsCount else 0,
            )
        }
    }

    suspend fun resolveVeniceAuth(): VeniceAuth? {
        val apiKey = container.secureVaultStore.getSecret(SecureVaultStore.KEY_VENICE_API_KEY)
        if (!apiKey.isNullOrBlank()) return VeniceAuth.ApiKey(apiKey)
        val signer = container.authManager.buildVeniceWalletSigner()
        if (signer != null) return VeniceAuth.Wallet(signer)
        return null
    }
}
