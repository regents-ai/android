package com.regentslabs.mobile.system

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.regentslabs.mobile.MainActivity
import com.regentslabs.mobile.RegentsApplication
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.widget.RegentsWalletWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Android-exclusive Quick Settings Tile (`TileService`) letting users toggle Regents'
 * 4-Subsystem Universal Privacy Mode (Balance Shield, App Switcher Curtain, Widget Masking,
 * and Local-Only AI Routing) from the system shade over ANY app without opening Regents.
 */
class RegentsPrivacyTileService : TileService() {

    private var tileScope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        tileScope?.cancel()
        tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        refreshTile()
    }

    override fun onStopListening() {
        tileScope?.cancel()
        tileScope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        // S8: Require unlocking the device before toggling Privacy Mode from the Quick Settings shade.
        unlockAndRun {
            val scope = tileScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { tileScope = it }
            scope.launch {
                val container = (application as? RegentsApplication)?.container ?: return@launch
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
                    com.regentslabs.mobile.core.network.RegentsJson.default
                        .decodeFromString<com.regentslabs.mobile.core.model.OfflineWalletSnapshot>(raw)
                }.getOrNull()
                val formattedBal = cachedSnapshot?.smartAccountUsdc?.formattedDollars() ?: "$0.00"
                val pendingCount = cachedSnapshot?.paymentRequests?.count { it.isWaiting } ?: 0
                RegentsWalletWidgetProvider.updateSnapshot(
                    context = applicationContext,
                    formattedBalance = formattedBal,
                    maskWidgets = updated.maskWidgets,
                    pendingApprovals = pendingCount,
                )
                applyTileState(isActive = updated.isMasterEnabled, activeCount = updated.activeCount)
            }
        }
    }

    private fun refreshTile() {
        tileScope?.launch {
            val container = (application as? RegentsApplication)?.container ?: return@launch
            val privacy = container.preferencesRepository.preferences.first().privacyState
            applyTileState(isActive = privacy.isMasterEnabled, activeCount = privacy.activeCount)
        }
    }

    private fun applyTileState(isActive: Boolean, activeCount: Int) {
        val tile = qsTile ?: return
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Regents Privacy"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                isActive -> "4/4 Shields On"
                activeCount > 0 -> "$activeCount/4 Active"
                else -> "Standard"
            }
        }
        tile.updateTile()
    }
}

/**
 * Android-exclusive Quick Settings Tile (`TileService`) for 1-tap instant private on-device
 * Regents Chat from anywhere on the phone (even offline in airplane mode or subway tunnels).
 */
class RegentsQuickChatTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Regents Chat"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "Private AI"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("regentsmobile://chat?new=1"), this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                REQUEST_CODE_QUICK_CHAT,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val REQUEST_CODE_QUICK_CHAT = 4102
    }
}
