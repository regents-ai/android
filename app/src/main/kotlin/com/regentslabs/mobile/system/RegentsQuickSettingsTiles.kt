package com.regentslabs.mobile.system

import com.regentslabs.mobile.core.model.RegentsJson
import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.net.toUri
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import com.regentslabs.mobile.MainActivity
import com.regentslabs.mobile.RegentsApplication
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.widget.RegentsWalletWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android-exclusive Quick Settings Tile (`TileService`) letting users toggle Regents'
 * 4-Subsystem Universal Privacy Mode (Balance Shield, App Switcher Curtain, Widget Masking,
 * and Local-Only AI Routing) from the system shade over ANY app without opening Regents.
 */
class RegentsPrivacyTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = serviceScope.launch {
            val repository = (application as RegentsApplication).container.preferencesRepository
            repository.preferences.collect { prefs ->
                val privacy = prefs.privacyState
                applyTileState(privacy.isMasterEnabled, privacy.activeCount)
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        // S8: Require unlocking the device before toggling Privacy Mode from the Quick Settings shade.
        val app = application as? RegentsApplication ?: return
        val appCtx = applicationContext
        unlockAndRun {
            // Run on an application-lifetime IO scope so tile unbind/destroy on shade dismiss or
            // lock-screen transition never cancels the privacy toggle or blocks Main on Tink decryption.
            tileActionScope.launch {
                val container = app.container
                // S7: Atomic updatePrivacyState so rapid consecutive switches never race.
                val updated = container.preferencesRepository.updatePrivacyState { current ->
                    current.withMasterEnabled(!current.isMasterEnabled)
                }
                RegentsHttpFactory.setGlobalConnectionsPolicy(updated.allowedConnectionsPolicy)
                // S8: Preserve real cached balance & pending approval count from encrypted wallet snapshot instead of fake strings.
                val cachedSnapshot = runCatching {
                    val raw = container.secureVaultStore.getSecret(
                        com.regentslabs.mobile.data.security.SecureVaultStore.KEY_OFFLINE_WALLET_SNAPSHOT
                    ) ?: return@runCatching null
                    com.regentslabs.mobile.core.model.RegentsJson.default
                        .decodeFromString<com.regentslabs.mobile.core.model.OfflineWalletSnapshot>(raw)
                }.getOrNull()
                val formattedBal = cachedSnapshot?.smartAccountUsdc?.formattedDollars() ?: "$0.00"
                val pendingCount = cachedSnapshot?.paymentRequests?.count { it.isWaiting } ?: 0
                RegentsWalletWidgetProvider.updateSnapshot(
                    context = appCtx,
                    formattedBalance = formattedBal,
                    maskWidgets = updated.maskWidgets,
                    pendingApprovals = pendingCount,
                )
            }
        }
    }

    private fun applyTileState(isActive: Boolean, activeCount: Int) {
        val tile = qsTile ?: return
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Regents Privacy"
        tile.subtitle = "$activeCount/4 shields on"
        tile.updateTile()
    }

    companion object {
        private val tileActionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** Opens a new chat with the user's selected model. */
class RegentsQuickChatTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Regents Chat"
            subtitle = "New chat"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(Intent.ACTION_VIEW, "regentsmobile://chat?new=1".toUri(), this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        TileServiceCompat.startActivityAndCollapse(
            this,
            PendingIntentActivityWrapper(this, REQUEST_CODE_QUICK_CHAT, intent, PendingIntent.FLAG_UPDATE_CURRENT, false),
        )
    }

    companion object {
        private const val REQUEST_CODE_QUICK_CHAT = 4102
    }
}
