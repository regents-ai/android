package com.regentslabs.mobile.data.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.regentslabs.mobile.MainActivity
import com.regentslabs.mobile.R

enum class NotificationAccessState {
    /** Runtime permission granted (API 33+) and Android app notifications enabled. */
    ENABLED,

    /** API 33+: POST_NOTIFICATIONS is not granted yet and Android can still present the system prompt. */
    PERMISSION_NEEDED,

    /** Permanently denied ("Don't ask again") on API 33+, or turned off in Android Settings (API 30+). */
    BLOCKED_IN_SETTINGS,
}

/**
 * Pure, in-memory guard for an in-flight Android `POST_NOTIFICATIONS` system dialog.
 *
 * Kept strictly in `remember` (never `rememberSaveable`) so process death or activity recreation
 * cannot resurrect a wedged lock, while `promptedNotificationsThisSession` stays in `rememberSaveable`
 * to preserve session suppression across configuration changes.
 *
 * Recovers cleanly without calling `markNotificationPermissionRequested()` when:
 * 1. Activity transitions `ON_PAUSE -> ON_RESUME` without an ActivityResult callback,
 * 2. Window focus transitions `false -> true` (API 29+ split-screen / multi-resume), or
 * 3. Conservative `MAX_IN_FLIGHT_MS` (20s) safety ceiling elapses with no lifecycle/focus event.
 */
class NotificationPromptGuard(
    private val staleResumeTimeoutMs: Long = STALE_RESUME_TIMEOUT_MS,
    private val maxInFlightMs: Long = MAX_IN_FLIGHT_MS,
) {
    var inFlight: Boolean = false
        private set
    var sawPauseWhileInFlight: Boolean = false
        private set
    var sawWindowFocusLossWhileInFlight: Boolean = false
        private set
    var launchedAtElapsedMs: Long = 0L
        private set

    fun isInFlight(nowMs: Long): Boolean {
        if (inFlight && nowMs - launchedAtElapsedMs >= maxInFlightMs) {
            clear()
        }
        return inFlight
    }

    fun beginLaunch(nowMs: Long) {
        inFlight = true
        sawPauseWhileInFlight = false
        sawWindowFocusLossWhileInFlight = false
        launchedAtElapsedMs = nowMs
    }

    fun onLaunchFailed() {
        clear()
    }

    fun onPause() {
        if (inFlight) {
            sawPauseWhileInFlight = true
        }
    }

    fun onWindowFocusChanged(hasFocus: Boolean, nowMs: Long) {
        if (!inFlight) return
        if (!hasFocus) {
            sawWindowFocusLossWhileInFlight = true
        } else if (sawWindowFocusLossWhileInFlight || nowMs - launchedAtElapsedMs >= staleResumeTimeoutMs) {
            clear()
        }
    }

    fun onResume(nowMs: Long) {
        if (!inFlight) return
        if (sawPauseWhileInFlight || sawWindowFocusLossWhileInFlight || nowMs - launchedAtElapsedMs >= staleResumeTimeoutMs) {
            clear()
        }
    }

    fun onResultCallback() {
        clear()
    }

    private fun clear() {
        inFlight = false
        sawPauseWhileInFlight = false
        sawWindowFocusLossWhileInFlight = false
        launchedAtElapsedMs = 0L
    }

    companion object {
        const val STALE_RESUME_TIMEOUT_MS = 1_500L
        const val MAX_IN_FLIGHT_MS = 20_000L
    }
}

/**
 * Android ongoing live-progress & approval notification coordinator leveraging
 * **Android 16 (API 36) `Notification.ProgressStyle` Live Updates** for multi-segment
 * model downloads and offline chat outbox syncing, with clean fallbacks on API 30–35.
 */
class RegentsNotificationCoordinator(private val context: Context) {

    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)
    private val systemManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        val nm = systemManager ?: return
        val liveChannel = NotificationChannel(
            CHANNEL_LIVE_ACTIVITY,
            "Live Activity & Downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Ongoing Android Live Updates for on-device model downloads and offline sync."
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

    private fun canNotify(): Boolean =
        isRuntimePermissionGranted(appContext) && manager.areNotificationsEnabled()

    @SuppressLint("MissingPermission")
    fun updateModelDownloadProgress(title: String, progressPercent: Int, statusText: String) {
        if (!canNotify()) return
        val pct = progressPercent.coerceIn(0, 100)
        val nm = systemManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && nm != null) {
            runCatching {
                val notif = buildAndroid16DownloadLiveUpdate(title, pct, statusText)
                nm.notify(NOTIF_ID_DOWNLOAD, notif)
            }.onSuccess { return }
        }
        val notif = NotificationCompat.Builder(appContext, CHANNEL_LIVE_ACTIVITY)
            .setSmallIcon(R.drawable.ic_qs_regents_crown)
            .setContentTitle(title)
            .setContentText(statusText)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(pct < 100)
            .setOnlyAlertOnce(true)
            .setProgress(100, pct, pct == 0)
            .setContentIntent(launchIntent("regentsmobile://settings"))
            .build()
        runCatching { manager.notify(NOTIF_ID_DOWNLOAD, notif) }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildAndroid16DownloadLiveUpdate(
        title: String,
        progressPercent: Int,
        statusText: String,
    ): Notification {
        // 3-stage Live Update journey: Connect (5) -> Download Weights (94) -> SHA-256 Verify (1, lights at 99%+)
        val style = Notification.ProgressStyle()
            .setProgress(progressPercent)
            .setProgressSegments(
                listOf(
                    Notification.ProgressStyle.Segment(5).setColor(COLOR_LILAC),
                    Notification.ProgressStyle.Segment(94).setColor(COLOR_LILAC),
                    Notification.ProgressStyle.Segment(1).setColor(COLOR_MINT),
                )
            )
            .setProgressTrackerIcon(Icon.createWithResource(appContext, R.drawable.ic_qs_regents_crown))

        return Notification.Builder(appContext, CHANNEL_LIVE_ACTIVITY)
            .setSmallIcon(R.drawable.ic_qs_regents_crown)
            .setContentTitle(title)
            .setContentText(statusText)
            .setShortCriticalText("$progressPercent%")
            .setStyle(style)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(progressPercent < 100)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent("regentsmobile://settings"))
            .build()
    }

    fun clearModelDownloadProgress() {
        runCatching { manager.cancel(NOTIF_ID_DOWNLOAD) }
    }

    @SuppressLint("MissingPermission")
    fun updateOfflineOutboxSync(completed: Int, total: Int) {
        if (!canNotify()) return
        if (total <= 0 || completed >= total) {
            runCatching { manager.cancel(NOTIF_ID_OFFLINE_SYNC) }
            return
        }
        val pct = ((completed * 100) / total).coerceIn(5, 99)
        val nm = systemManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && nm != null) {
            runCatching {
                val style = Notification.ProgressStyle()
                    .setProgress(pct)
                    .setProgressSegments(
                        listOf(
                            Notification.ProgressStyle.Segment(100).setColor(COLOR_MINT),
                        )
                    )
                    .setProgressTrackerIcon(Icon.createWithResource(appContext, R.drawable.ic_qs_regents_crown))
                val notif = Notification.Builder(appContext, CHANNEL_LIVE_ACTIVITY)
                    .setSmallIcon(R.drawable.ic_qs_regents_crown)
                    .setContentTitle("Syncing queued Regents chats")
                    .setContentText("$completed of $total sent after reconnect")
                    .setShortCriticalText("$completed/$total")
                    .setStyle(style)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(launchIntent("regentsmobile://chat"))
                    .build()
                nm.notify(NOTIF_ID_OFFLINE_SYNC, notif)
            }.onSuccess { return }
        }
        val notif = NotificationCompat.Builder(appContext, CHANNEL_LIVE_ACTIVITY)
            .setSmallIcon(R.drawable.ic_qs_regents_crown)
            .setContentTitle("Syncing queued Regents chats")
            .setContentText("$completed of $total sent after reconnect")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(total, completed, false)
            .setContentIntent(launchIntent("regentsmobile://chat"))
            .build()
        runCatching { manager.notify(NOTIF_ID_OFFLINE_SYNC, notif) }
    }

    @SuppressLint("MissingPermission")
    fun notifyPendingApprovals(count: Int, summary: String) {
        if (!canNotify() || count <= 0) {
            runCatching { manager.cancel(NOTIF_ID_APPROVALS) }
            return
        }
        val publicVersion = NotificationCompat.Builder(appContext, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_qs_regents_crown)
            .setContentTitle("Regents")
            .setContentText("New activity waiting for review")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        val notif = NotificationCompat.Builder(appContext, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_qs_regents_crown)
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
        private const val NOTIF_ID_OFFLINE_SYNC = 3003
        private val COLOR_LILAC = Color.rgb(0x96, 0x8E, 0xF1)
        private val COLOR_MINT = Color.rgb(0xAB, 0xFA, 0xF2)

        fun isRuntimePermissionGranted(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }

        fun resolveAccessState(
            sdkInt: Int,
            runtimePermissionGranted: Boolean,
            areNotificationsEnabled: Boolean,
            hasRequestedPermissionBefore: Boolean,
            shouldShowRationale: Boolean,
        ): NotificationAccessState {
            if (sdkInt < Build.VERSION_CODES.TIRAMISU) {
                return if (areNotificationsEnabled) {
                    NotificationAccessState.ENABLED
                } else {
                    NotificationAccessState.BLOCKED_IN_SETTINGS
                }
            }
            if (runtimePermissionGranted && areNotificationsEnabled) {
                return NotificationAccessState.ENABLED
            }
            if (runtimePermissionGranted) {
                return NotificationAccessState.BLOCKED_IN_SETTINGS
            }
            return if (hasRequestedPermissionBefore && !shouldShowRationale) {
                NotificationAccessState.BLOCKED_IN_SETTINGS
            } else {
                NotificationAccessState.PERMISSION_NEEDED
            }
        }

        fun currentAccessState(
            context: Context,
            activity: Activity?,
            hasRequestedPermissionBefore: Boolean,
        ): NotificationAccessState {
            val runtimeGranted = isRuntimePermissionGranted(context)
            val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            val shouldShowRationale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activity != null) {
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                false
            }
            return resolveAccessState(
                sdkInt = Build.VERSION.SDK_INT,
                runtimePermissionGranted = runtimeGranted,
                areNotificationsEnabled = enabled,
                hasRequestedPermissionBefore = hasRequestedPermissionBefore,
                shouldShowRationale = shouldShowRationale,
            )
        }

        fun openAppNotificationSettings(context: Context): Boolean {
            val needsNewTask = context !is Activity
            val notificationIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                if (needsNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(notificationIntent) }.isSuccess) {
                return true
            }
            val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                if (needsNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching { context.startActivity(detailsIntent) }.isSuccess
        }
    }
}
