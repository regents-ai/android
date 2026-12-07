package com.regentslabs.mobile.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.regentslabs.mobile.MainActivity
import com.regentslabs.mobile.R

/**
 * Native Android Home Screen Widget mirroring `RegentsWidgetsBundle.swift`:
 * displays Base USDC balance (automatically masked to `••••••` when the Universal Privacy
 * Widget Masking shield is engaged), pending approvals badge, and 1-tap deep links.
 */
class RegentsWalletWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            renderWidget(context, appWidgetManager, widgetId)
        }
    }

    companion object {
        private const val WIDGET_PREFS = "regents_widget_snapshot_v1"
        private const val KEY_BALANCE = "balance_formatted"
        private const val KEY_MASKED = "masked"
        private const val KEY_PENDING_COUNT = "pending_count"

        fun updateSnapshot(
            context: Context,
            formattedBalance: String,
            maskWidgets: Boolean,
            pendingApprovals: Int,
        ) {
            val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            prefs.edit().apply {
                if (maskWidgets) {
                    // Never persist plaintext balance on disk when widget masking is engaged.
                    remove(KEY_BALANCE)
                } else {
                    putString(KEY_BALANCE, formattedBalance)
                }
                putBoolean(KEY_MASKED, maskWidgets)
                putInt(KEY_PENDING_COUNT, pendingApprovals)
            }.apply()

            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, RegentsWalletWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                renderWidget(context, manager, id)
            }
        }

        private fun renderWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            val masked = prefs.getBoolean(KEY_MASKED, false)
            val balance = if (masked) "••••••" else (prefs.getString(KEY_BALANCE, "$0.00") ?: "$0.00")
            val pending = prefs.getInt(KEY_PENDING_COUNT, 0)

            val views = RemoteViews(context.packageName, R.layout.widget_regents_wallet).apply {
                setTextViewText(R.id.widget_balance, balance)
                setTextViewText(
                    R.id.widget_status,
                    if (pending > 0) "$pending approval${if (pending == 1) "" else "s"} waiting" else "Base Mainnet · USDC",
                )
                setOnClickPendingIntent(R.id.widget_btn_chat, deepLinkPendingIntent(context, "regentsmobile://chat", 101))
                setOnClickPendingIntent(R.id.widget_btn_scan, deepLinkPendingIntent(context, "regentsmobile://scan", 102))
                setOnClickPendingIntent(R.id.widget_btn_send, deepLinkPendingIntent(context, "regentsmobile://send", 103))
            }
            manager.updateAppWidget(widgetId, views)
        }

        private fun deepLinkPendingIntent(context: Context, uri: String, reqCode: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
