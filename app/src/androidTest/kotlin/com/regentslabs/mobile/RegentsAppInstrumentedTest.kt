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
 * End-to-end Jetpack Compose instrumentation suite executed on Android 12 & Android 16 emulators
 * verifying cold launch directly into Regents Chat, modal Sign-In Sheet, 4-tab Chapter navigation,
 * Model Picker, Cloak Control Deck, Thread List, Private On-Device Chat + local tools,
 * Sampling & Security Guarantees, Base USDC Wallet + Connected Vaults + Receive QR + Scanner,
 * Agents, Requests, and 4-subsystem Universal Privacy Mode.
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

    private fun dismissModalDialog() {
        composeRule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        val dismissedFirstTry = runCatching {
            composeRule.waitUntil(timeoutMillis = 1_500L) {
                composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
            }
        }.isSuccess
        if (!dismissedFirstTry && composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.waitForIdle()
            if (composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) {
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun fullWorkspaceNavigationChatWalletAndPrivacyShieldFlow() {
        // Launches straight into Regents Chat (matching iOS RegentsMobileApp.swift)
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Wallet").fetchSemanticsNodes().isNotEmpty()
        }

        // 1. Open Wallet tab -> wait for signed-out OR signed-in state -> sign in via modal SignInSheet
        composeRule.onAllNodesWithText("Wallet").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Sign In").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Base Smart Account").fetchSemanticsNodes().isNotEmpty()
        }
        if (composeRule.onAllNodesWithText("Sign In").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Sign In").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Sign in to Regents").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Sign in to Regents").assertIsDisplayed()
            captureShot("01_signin", dialog = true)
            composeRule.onNodeWithText("Continue with Google").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Base Smart Account").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
            }
        }

        // 2. Verify Chat tab + Model Picker + Thread List + Cloak Control Deck + Local Tool Chat
        composeRule.onAllNodesWithText("Chat").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("On-Device").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Cloak Desktop").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Venice Private").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Thread List sheet
        composeRule.onNodeWithContentDescription("Chat threads").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Encrypted Chats").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Encrypted Chats").assertIsDisplayed()
        dismissModalDialog()

        // Verify Model Picker sheet
        composeRule.onNodeWithContentDescription("Choose model").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Inference Route & Model").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Inference Route & Model").assertIsDisplayed()
        dismissModalDialog()

        // Verify Cloak Control Deck sheet
        composeRule.onNodeWithContentDescription("Chat actions").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Cloak Control Deck").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Cloak Control Deck").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("LAN & Tailscale Mesh").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("LAN & Tailscale Mesh").assertIsDisplayed()
        captureShot("02b_cloak_deck", dialog = true)
        dismissModalDialog()

        // Send a private on-device prompt triggering local Regents tools
        val prompt = "Check my Base wallet balance"
        if (composeRule.onAllNodesWithText(prompt).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText(prompt).performClick()
            composeRule.onNodeWithContentDescription("Send message").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("wallet_balance", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onAllNodesWithText("wallet_balance", substring = true).onFirst().assertIsDisplayed()
        }
        captureShot("02_chat")

        // 3. Open Chat overflow menu -> Sampling & Prompt
        composeRule.onNodeWithContentDescription("Chat actions").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Sampling & Prompt").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Sampling & Prompt").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Sampling Presets", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Sampling Presets").assertIsDisplayed()
        captureShot("03_sampling", dialog = true)
        dismissModalDialog()

        // 4. Switch to Wallet tab and verify balance hero + Connected Vaults + Scanner + Transfer/Funding/Receive
        composeRule.onAllNodesWithText("Wallet").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Base Smart Account").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Base Smart Account").assertIsDisplayed()
        composeRule.onNodeWithText("$125.50").assertIsDisplayed()
        composeRule.onNodeWithText("Connected vaults").assertIsDisplayed()
        captureShot("04_wallet")

        // Verify inline Connected Vaults drawer expands & collapses cleanly
        composeRule.onNodeWithText("Connected vaults").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Pair Cloak Desktop").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Vault Guardian").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Connected vaults").performClick()
        composeRule.waitForIdle()

        // Verify Universal QR Scanner sheet handles missing camera permission cleanly without crashing
        composeRule.onNodeWithContentDescription("Scan Universal QR").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Universal Scanner").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Universal Scanner").assertIsDisplayed()
        dismissModalDialog()

        // Verify unified RegentTransferSheet
        composeRule.onNodeWithText("Send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Send Base USDC", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Muse Scout").performClick()
        composeRule.onNodeWithText("$10").performClick()
        captureShot("04b_transfer_sheet", dialog = true)
        dismissModalDialog()

        // Verify unified RegentFundingSheet
        composeRule.onNodeWithText("Add money").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Add Base USDC", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        captureShot("04c_funding_sheet", dialog = true)
        dismissModalDialog()

        composeRule.onNodeWithText("Receive").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Receive on Base", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        captureShot("05_receive_qr", dialog = true)
        dismissModalDialog()

        // 5. Switch to Agents tab and verify Tweet Writer, Find screenshots & paired agent row
        composeRule.onAllNodesWithText("Agents").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Muse Scout", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Tweet Writer", substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("Muse Scout", substring = true).onFirst().assertIsDisplayed()
        captureShot("06_agents")

        // 6. Switch to Requests tab, verify pending request renders, and open unified RegentTransferSheet
        composeRule.onAllNodesWithText("Requests").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Muse Scout", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Waiting for Your Signature").assertIsDisplayed()
        captureShot("07_requests")
        composeRule.onAllNodesWithText("Muse Scout", substring = true).onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Base USDC Payment Request", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Hold to decline request").assertIsDisplayed()
        captureShot("07b_request_transfer_sheet", dialog = true)
        dismissModalDialog()

        // 7. Open Settings via Wallet tab gear and verify 4-subsystem Universal Privacy Mode
        composeRule.onAllNodesWithText("Wallet").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Base Smart Account").fetchSemanticsNodes().isNotEmpty()
        }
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
