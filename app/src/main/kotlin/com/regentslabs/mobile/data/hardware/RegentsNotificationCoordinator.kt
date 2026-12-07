package com.regentslabs.mobile.data.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.regentslabs.mobile.MainActivity
import com.regentslabs.mobile.R

/**
 * Android ongoing live-progress & approval notification coordinator mirroring
 * `RegentsLiveActivityCoordinator.swift` (iOS ActivityKit Live Activities).
 */
class RegentsNotificationCoordinator(private val context: Context) {

    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val liveChannel = NotificationChannel(
            CHANNEL_LIVE_ACTIVITY,
            "Live Activity & Downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Ongoing progress for on-device model downloads and private inference."
            setShowBadge(false)
        }
        val approvalsChannel = NotificationChannel(
            CHANNEL_APPROVALS,
            "Payment & Cloak Approvals",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts when paired agents or Cloak Desktop request biometric approval."
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(liveChannel)
        nm.createNotificationChannel(approvalsChannel)
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }
        return manager.areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")
    fun updateModelDownloadProgress(modelId: String, progressPercent: Int, statusText: String) {
        if (!canNotify()) return
        val notif = NotificationCompat.Builder(appContext, CHANNEL_LIVE_ACTIVITY)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Downloading $modelId")
            .setContentText(statusText)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(progressPercent < 100)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), progressPercent == 0)
            .setContentIntent(launchIntent("regentsmobile://settings"))
            .build()
        runCatching { manager.notify(NOTIF_ID_DOWNLOAD, notif) }
    }

    fun clearModelDownloadProgress() {
        runCatching { manager.cancel(NOTIF_ID_DOWNLOAD) }
    }

    @SuppressLint("MissingPermission")
    fun notifyPendingApprovals(count: Int, summary: String) {
        if (!canNotify() || count <= 0) {
            runCatching { manager.cancel(NOTIF_ID_APPROVALS) }
            return
        }
        val publicVersion = NotificationCompat.Builder(appContext, CHANNEL_APPROVALS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Regents")
            .setContentText("New activity waiting for review")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        val notif = NotificationCompat.Builder(appContext, CHANNEL_APPROVALS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$count Regents Approval${if (count == 1) "" else "s"} Waiting")
            .setContentText(summary)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(launchIntent("regentsmobile://requests"))
            .build()
        runCatching { manager.notify(NOTIF_ID_APPROVALS, notif) }
    }

    private fun launchIntent(uri: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri), appContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            appContext,
            uri.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val CHANNEL_LIVE_ACTIVITY = "regents_live_activity"
        private const val CHANNEL_APPROVALS = "regents_approvals"
        private const val NOTIF_ID_DOWNLOAD = 3001
        private const val NOTIF_ID_APPROVALS = 3002
    }
}
