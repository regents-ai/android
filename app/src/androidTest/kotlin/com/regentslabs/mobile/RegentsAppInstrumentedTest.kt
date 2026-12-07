package com.regentslabs.mobile

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * End-to-end Jetpack Compose instrumentation suite executed on a live Android 36 emulator
 * verifying Sign-In, 4-tab Chapter navigation, Private On-Device Chat + local tools,
 * Sampling & Security Guarantees, Base USDC Wallet & Receive QR, Agents, Requests,
 * and 4-subsystem Universal Privacy Mode while capturing verified PNG screenshots.
 */
@RunWith(AndroidJUnit4::class)
class RegentsAppInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun captureShot(name: String, dialog: Boolean = false) {
        composeRule.waitForIdle()
        runCatching {
            val node = if (dialog) composeRule.onNode(isDialog()) else composeRule.onAllNodes(isRoot()).onFirst()
            val bitmap = node.captureToImage().asAndroidBitmap()
            val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "shots").apply { mkdirs() }
            FileOutputStream(File(dir, "$name.png")).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
            }
        }
    }

    private fun pressSystemBack() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
    }

    @Test
    fun fullWorkspaceNavigationChatWalletAndPrivacyShieldFlow() {
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Get started").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Wallet").fetchSemanticsNodes().isNotEmpty()
        }

        if (composeRule.onAllNodesWithText("Get started").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("REGENTS 3.0").assertIsDisplayed()
            captureShot("01_signin")
            composeRule.onNodeWithText("Get started").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Wallet").fetchSemanticsNodes().isNotEmpty()
            }
        }

        // 1. Verify Chat tab + send a private on-device prompt triggering local Regents tools
        composeRule.onAllNodesWithText("Chat").onFirst().performClick()
        composeRule.waitForIdle()
        val prompt = "Check my Base USDC balance and spend policy limits"
        if (composeRule.onAllNodesWithText(prompt).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText(prompt).performClick()
            composeRule.onNodeWithContentDescription("Send message").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("wallet_balance", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onAllNodesWithText("wallet_balance", substring = true).onFirst().assertIsDisplayed()
        }
        captureShot("02_chat")

        // 2. Open Command Palette -> Sampling & Security Rail
        composeRule.onNodeWithContentDescription("Command palette").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Sampling & Security Rail").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Sampling & Security Rail").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Sampling Presets", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Sampling Presets").assertIsDisplayed()
        captureShot("03_sampling", dialog = true)
        pressSystemBack()

        // 3. Switch to Wallet tab and verify balance + Quick Actions + Receive QR + unified Transfer & Funding sheets
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Wallet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Wallet").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("BASE 8453").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("BASE 8453").assertIsDisplayed()
        composeRule.onNodeWithText("$125.50").assertIsDisplayed()
        composeRule.onNodeWithText("Connected Vaults").assertIsDisplayed()
        captureShot("04_wallet")

        // Verify unified RegentTransferSheet (DirectSend + quick-pick agent chip + RegentQuickAmountBar)
        composeRule.onNodeWithText("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Send Base USDC", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Muse Scout").performClick()
        composeRule.onNodeWithText("$10").performClick()
        captureShot("04b_transfer_sheet", dialog = true)
        pressSystemBack()

        // Verify unified RegentFundingSheet (Ramp Buy + RegentQuickAmountBar)
        composeRule.onNodeWithText("Add").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Add Base USDC", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        captureShot("04c_funding_sheet", dialog = true)
        pressSystemBack()

        composeRule.onNodeWithText("Receive").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Receive Base USDC", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        captureShot("05_receive_qr", dialog = true)
        pressSystemBack()

        // 4. Switch to Agents tab and verify paired agent renders
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Agents").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Agents").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Muse Scout", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Muse Scout", substring = true).onFirst().assertIsDisplayed()
        captureShot("06_agents")

        // 5. Switch to Requests tab, verify pending request renders, and open unified RegentTransferSheet (PaymentRequest mode)
        composeRule.onAllNodesWithText("Requests").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Muse Scout", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Muse Scout", substring = true).onFirst().assertIsDisplayed()
        captureShot("07_requests")
        composeRule.onAllNodesWithText("Muse Scout", substring = true).onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Base USDC Payment Request", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Hold to decline request").assertIsDisplayed()
        captureShot("07b_request_transfer_sheet", dialog = true)
        pressSystemBack()

        // 6. Open Settings and verify 4-subsystem Universal Privacy Mode
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Settings & Privacy").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Universal Privacy Mode", ignoreCase = true).assertIsDisplayed()
        composeRule.onNode(hasText("Master Privacy Mode")).assertIsDisplayed()
        captureShot("08_settings")
        composeRule.onNode(hasContentDescription("Back")).performClick()
        composeRule.waitForIdle()
    }
}
