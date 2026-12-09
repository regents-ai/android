package com.regentslabs.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.regentslabs.mobile.debug.DebugUiStressPreset
import com.regentslabs.mobile.ui.navigation.RegentsRootApp
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentTransferMode
import com.regentslabs.mobile.viewmodel.RegentsAppViewModel
import com.regentslabs.mobile.viewmodel.RegentsUiEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val viewModel: RegentsAppViewModel by viewModels {
        RegentsAppViewModel.Factory((application as RegentsApplication).container)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Permission result handled gracefully by RegentsNotificationCoordinator.canNotify() */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        requestNotificationsPermissionIfNeeded()

        lifecycleScope.launch(Dispatchers.IO) {
            publishDynamicLauncherShortcuts()
        }
        observeWindowSecurityAndEffects()
        // S3: Only consume the launch Intent on initial cold creation, never re-fire on rotation/recreation.
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            RegentsRootApp(
                viewModel = viewModel,
                activity = this,
            )
        }
    }

    private fun requestNotificationsPermissionIfNeeded() {
        // M3: Request runtime POST_NOTIFICATIONS on Android 13+ so download, sync & approval notifications appear.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppBackgrounded()
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegrounded()
    }

    private fun observeWindowSecurityAndEffects() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        val secureRequired = state.preferences.privacyState.appSwitcherCurtain ||
                            state.preferences.biometricAppLockEnabled ||
                            state.isAppLocked
                        if (secureRequired) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                    }
                }
                launch {
                    viewModel.effects.collect { effect ->
                        when (effect) {
                            is RegentsUiEffect.OpenCustomTab -> launchCustomTab(effect.url)
                            is RegentsUiEffect.ShareText -> sharePlainText(effect.subject, effect.text)
                            RegentsUiEffect.OpenCoinbaseApp -> launchCoinbaseAndroidApp()
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                val selectedText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                if (!selectedText.isNullOrBlank()) {
                    viewModel.handleIncomingProcessText(selectedText)
                }
            }

            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!sharedText.isNullOrBlank()) {
                    viewModel.handleIncomingShareText(sharedText)
                }
                // S4: Also handle shared PDFs and images via EXTRA_STREAM by attaching directly to active private chat.
                val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) {
                    viewModel.setSelectedTab(0)
                    viewModel.attachDocument(streamUri)
                }
            }

            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                val raw = uri.toString()
                when (intent.getStringExtra(EXTRA_SHORTCUT_ACTION)) {
                    SHORTCUT_NEW_CHAT -> {
                        viewModel.setSelectedTab(0)
                        viewModel.createNewThread()
                    }
                    SHORTCUT_SCAN_QR -> viewModel.openModal(ActiveModalSheet.UniversalScanner)
                    SHORTCUT_SEND_USDC -> viewModel.handleAppDeepLink("regentsmobile://send")
                    SHORTCUT_REQUESTS -> viewModel.setSelectedTab(3)
                    else -> {
                        if (BuildConfig.DEBUG && uri.scheme == "regentsmobile" && uri.host == "debug-ui") {
                            uri.getQueryParameter("preset")?.let { raw ->
                                viewModel.setDebugStressPreset(DebugUiStressPreset.fromWire(raw))
                            }
                            uri.getQueryParameter("tab")?.toIntOrNull()?.let { tab ->
                                viewModel.setSelectedTab(tab.coerceIn(0, 3))
                            }
                        } else {
                            viewModel.handleAppDeepLink(raw)
                        }
                    }
                }
            }
        }
    }

    private fun launchCustomTab(url: String) {
        val colorParams = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(0xFFF3F0ED.toInt())
            .setNavigationBarColor(0xFFF3F0ED.toInt())
            .build()
        val tabsIntent = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(colorParams)
            .setShowTitle(true)
            .build()
        runCatching { tabsIntent.launchUrl(this, Uri.parse(url)) }
    }

    private fun sharePlainText(subject: String, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(sendIntent, subject))
    }

    private fun launchCoinbaseAndroidApp() {
        val launch = packageManager.getLaunchIntentForPackage("com.coinbase.android")
        if (launch != null) {
            startActivity(launch)
        } else {
            launchCustomTab("https://www.coinbase.com/")
        }
    }

    private fun publishDynamicLauncherShortcuts() {
        val shortcuts = listOf(
            buildShortcut(SHORTCUT_NEW_CHAT, "New Private Chat", "regentsmobile://chat"),
            buildShortcut(SHORTCUT_SCAN_QR, "Scan Universal QR", "regentsmobile://scan"),
            buildShortcut(SHORTCUT_SEND_USDC, "Send Base USDC", "regentsmobile://send"),
            buildShortcut(SHORTCUT_REQUESTS, "Pending Approvals", "regentsmobile://requests"),
        )
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(this, shortcuts) }
    }

    private fun buildShortcut(id: String, label: String, uri: String): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(this, id)
            .setShortLabel(label)
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse(uri), this, MainActivity::class.java)
                    .putExtra(EXTRA_SHORTCUT_ACTION, id)
            )
            .build()

    companion object {
        private const val EXTRA_SHORTCUT_ACTION = "regents_shortcut_action"
        private const val SHORTCUT_NEW_CHAT = "shortcut_new_chat"
        private const val SHORTCUT_SCAN_QR = "shortcut_scan_qr"
        private const val SHORTCUT_SEND_USDC = "shortcut_send_usdc"
        private const val SHORTCUT_REQUESTS = "shortcut_requests"
    }
}
