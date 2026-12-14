package com.regentslabs.mobile.debug

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatMessage
import com.regentslabs.mobile.core.model.ChatRole
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakApprovalPrivacyMetadata
import com.regentslabs.mobile.core.model.CloakArcWalletSummary
import com.regentslabs.mobile.core.model.CloakBoundlessWalletSummary
import com.regentslabs.mobile.core.model.CloakEarnProviderStatus
import com.regentslabs.mobile.core.model.CloakEarnStatus
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakShieldedWalletSummary
import com.regentslabs.mobile.core.model.CloakSurplusWalletSummary
import com.regentslabs.mobile.core.model.CloakVeniceWalletSummary
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.KeyfleetKeyBadge
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.QueuedOfflinePrompt
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.RegentsLinkedWallet
import com.regentslabs.mobile.core.model.RegentsPairedDevice
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.ToolCallTrace
import com.regentslabs.mobile.core.model.UnifiedActivityItem
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.data.auth.RegentsAuthStatus
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.viewmodel.RegentsUiState
import java.time.Instant

enum class DebugUiStressPreset(val wire: String, val label: String) {
    DEMO("demo", "Demo"),
    WORST("worst", "Worst"),
    EMPTY("empty", "Empty"),
    ONE("one", "One"),
    HUGE("huge", "1,024"),
    ;

    companion object {
        fun fromWire(raw: String?): DebugUiStressPreset =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: DEMO
    }
}

/**
 * Dev-only adversarial UI stress fixtures (`BuildConfig.DEBUG` only, never active in release).
 * Enters strictly at the ViewModel `RegentsUiState` data boundary so real UI components are tested unmodified.
 */
object DebugUiStressFixtures {
    private const val PREFS_NAME = "regents_debug_ui_stress"
    private const val KEY_PRESET = "active_preset"

    private val cachedHugeAgents: List<AgentRecord> by lazy {
        List(1_024) { idx ->
            val rank = idx + 1
            val name = when (idx % 6) {
                0 -> "Christopher Alexander Montgomery III #$rank"
                1 -> "Đặng Thị Ngọc Hân — Node $rank"
                2 -> "Benachrichtigungseinstellungen-$rank"
                3 -> "J"
                4 -> "👩🏽‍💻 王秀英 #$rank"
                else -> "Aleksandra Wiśniewska-Kowalczyk #$rank"
            }
            val hexTail = "%08x".format(rank)
            AgentRecord(
                id = "stress_huge_agent_$rank",
                name = name,
                kind = if (idx % 3 == 0) "muse" else "hermes",
                walletAddress = "0x9A8f214bC89E11223344556677889900$hexTail",
                trust = if (idx % 4 == 0) "address_only" else "paired",
                addedAt = "2026-12-01T10:00:00Z",
                usdcBalance = if (idx == 0) "12345678.90" else "${(rank * 3) % 999}.50",
                status = if (idx % 9 == 0) "paused" else "active",
            )
        }
    }

    private val cachedHugeRequests: List<PaymentRequestRecord> by lazy {
        List(1_284) { idx ->
            val n = idx + 1
            PaymentRequestRecord(
                id = "stress_huge_req_$n",
                agentId = "stress_huge_agent_${(idx % 100) + 1}",
                agentName = if (idx == 0) {
                    "Aleksandra Wiśniewska-Kowalczyk — Research Procurement"
                } else {
                    "Agent #$n · Konstanze Oberhauser"
                },
                agentWallet = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
                to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                recipientLabel = "Venice Compute Gateway",
                amount = if (idx == 0) "12345678.90" else "12.50",
                note = "Batch settlement #$n for bartholomew.fitzgerald@northwind-industries-holdings.example.com",
                createdAt = "2026-12-09T09:00:00Z",
                status = if (idx < 1_284) "waiting" else "paid",
            )
        }
    }

    private val cachedHugeActivity: List<UnifiedActivityItem> by lazy {
        List(1_000) { idx ->
            val n = idx + 1
            UnifiedActivityItem(
                id = "stress_huge_act_$n",
                kind = if (idx % 2 == 0) "payment_request" else "onramp",
                title = "Settlement #$n — Aleksandra Wiśniewska-Kowalczyk",
                subtitle = "bartholomew.fitzgerald@northwind-industries-holdings.example.com",
                status = if (idx % 5 == 0) "failed" else "complete",
                direction = if (idx % 2 == 0) "out" else "in",
                amountUSDC = if (idx == 0) "12345678.90" else "${n}.25",
                timestamp = "2026-12-09T08:00:00Z",
            )
        }
    }

    fun loadPersistedPreset(context: Context): DebugUiStressPreset {
        if (!BuildConfig.DEBUG) return DebugUiStressPreset.DEMO
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PRESET, DebugUiStressPreset.DEMO.wire)
        return DebugUiStressPreset.fromWire(raw)
    }

    fun persistPreset(context: Context, preset: DebugUiStressPreset) {
        if (!BuildConfig.DEBUG) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PRESET, preset.wire)
            .apply()
    }

    fun apply(base: RegentsUiState, preset: DebugUiStressPreset): RegentsUiState {
        if (!BuildConfig.DEBUG || preset == DebugUiStressPreset.DEMO) return base
        return when (preset) {
            DebugUiStressPreset.DEMO -> base
            DebugUiStressPreset.WORST -> buildWorstCase(base)
            DebugUiStressPreset.EMPTY -> buildEmptyCase(base)
            DebugUiStressPreset.ONE -> buildOneCase(base)
            DebugUiStressPreset.HUGE -> buildHugeCase(base)
        }
    }

    private fun buildWorstCase(base: RegentsUiState): RegentsUiState {
        val nowMs = 1_796_824_800_000L
        val smartAddr = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F"
        val account = RegentsAccountSummary(
            handle = "thisisaverylongusernamethatisallowed",
            displayName = "Aleksandra Wiśniewska-Kowalczyk",
            privyUserId = "did:privy:stress_worst_user_01",
            email = "bartholomew.fitzgerald@northwind-industries-holdings.example.com",
            keyfleetKey = KeyfleetKeyBadge(
                id = "kf_worst_1",
                label = "Senior Product Design Engineer, Platform Infrastructure",
                verified = true,
                fingerprint = "9f8e7d6c-5b4a-4c3d-8e2f-1a0b9c8d7e6f",
            ),
            primarySmartAccount = smartAddr,
            linkedWallets = listOf(
                RegentsLinkedWallet(
                    address = smartAddr,
                    label = "Paramètres de confidentialité et de sécurité — Primary Treasury",
                    kind = "smart_account",
                    isPrimary = true,
                ),
                RegentsLinkedWallet(
                    address = "not-an-evm-address-9f8e7d6c-5b4a-4c3d-8e2f",
                    label = "👩🏽‍💻 Priya Hardware Signer",
                    kind = "hardware",
                    isPrimary = false,
                ),
            ),
            pairedDevices = listOf(
                RegentsPairedDevice(
                    id = "dev_worst_1",
                    name = "Konstantin Oberhauser-Wettstein's MacBook Pro 16-inch (Engineering)",
                    kind = "cloak_mac",
                    pairedAt = "2026-12-01T00:00:00Z",
                ),
            ),
            source = "regents_bridge",
        )

        val pairedCloak = CloakPairedDevice(
            deviceId = "cloak_worst_1",
            deviceName = "Konstantin Oberhauser-Wettstein's Mac Studio Ultra",
            endpointUrl = "http://192.168.1.42:17654",
            tailscaleUrl = "https://konstantin-mac-studio.tailnet-example.ts.net",
            platform = "macos",
            confirmed = true,
            pairedAtEpochMs = nowMs - 86_400_000L * 12,
            activeTransport = "Tailscale · Benachrichtigungseinstellungen",
        )

        val cloakWallets = CloakWalletsSummaryResponse(
            deviceName = pairedCloak.deviceName,
            totalSpendableMicroUSD = 12_345_678_901_234L,
            formattedTotalUSD = "$12,345,678.90",
            surplus = CloakSurplusWalletSummary(
                status = "Invitation expired 12 days ago",
                network = "Base Mainnet",
                totalMicroUSD = 12_345_678_900_000L,
                canRefill = true,
                depositAddress = "0x24b45721C7E26F539A2A0047a7401B5f6d89A120",
            ),
            venice = CloakVeniceWalletSummary(
                status = "active",
                network = "Base",
                totalMicroUSD = 987_654_320_000L,
                canRefill = true,
                depositAddress = "0x24b45721C7E26F539A2A0047a7401B5f6d89A120",
            ),
            boundless = CloakBoundlessWalletSummary(
                status = "active",
                network = "Tempo",
                asset = "USDC.e",
                totalMicroUSD = 1_284_500_000L,
            ),
            arc = CloakArcWalletSummary(
                status = "bridging",
                network = "Arc",
                totalMicroUSD = 500_000_000L,
                pendingCCTPBurns = 1_284,
            ),
            shielded = CloakShieldedWalletSummary(
                status = "ready",
                network = "Ethereum",
                torPosture = "onion-circuit-established-v3",
                noteCount = 1,
                shieldedBalanceText = "12,345,678.901234 USDC",
                isAvailable = true,
            ),
        )

        val cloakControlStatus = CloakRemoteControlStatus(
            platform = "macos",
            deviceName = pairedCloak.deviceName,
            appsPaused = false,
            connectedAppCount = 12,
            earn = CloakEarnStatus(
                providers = listOf(
                    CloakEarnProviderStatus(
                        id = "darkbloom",
                        name = "Darkbloom-Benachrichtigungseinstellungen",
                        status = "serving",
                    ),
                ),
            ),
        )

        val agents = listOf(
            AgentRecord(
                id = "worst_agent_1",
                name = "Christopher Alexander Montgomery III — Autonomous Treasury",
                kind = "muse",
                walletAddress = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
                trust = "paired",
                addedAt = "2025-12-31T23:30:00-08:00",
                usdcBalance = "12345678.90",
                status = "active",
            ),
            AgentRecord(
                id = "worst_agent_2",
                name = "Benachrichtigungseinstellungen-Agent",
                kind = "hermes",
                walletAddress = "not-a-valid-evm-address-fallback-9f8e7d6c5b4a",
                trust = "Invitation expired 12 days ago",
                addedAt = "1970-01-01T00:00:00Z",
                usdcBalance = null,
                status = "paused",
            ),
            AgentRecord(
                id = "worst_agent_3",
                name = "J",
                kind = "other",
                walletAddress = "0x1111111111111111111111111111111111111111",
                trust = "address_only",
                usdcBalance = "0.000001",
                status = "active",
            ),
            AgentRecord(
                id = "worst_agent_4",
                name = "Đặng Thị Ngọc Hân & Seán O'Brien-Ó Súilleabháin",
                kind = "grok_bot",
                walletAddress = "0x2222222222222222222222222222222222222222",
                trust = "paired",
                usdcBalance = "1284.00",
                status = "active",
            ),
            AgentRecord(
                id = "worst_agent_5",
                name = "👩🏽‍💻 王秀英 · نور الهدى عبد الرحمن",
                kind = "muse",
                walletAddress = "0x3333333333333333333333333333333333333333",
                trust = "paired",
                usdcBalance = "999999.99",
                status = "active",
            ),
            AgentRecord(
                id = "worst_agent_6",
                name = "  dana   lee  ",
                kind = "other",
                walletAddress = "",
                trust = "paired",
                usdcBalance = "0.00",
                status = "active",
            ),
        )

        val agentPolicies = mapOf(
            "worst_agent_1" to RegentSpendPolicy(
                subjectId = "worst_agent_1",
                subjectName = agents[0].name,
                dailyAutoApproveLimitMicroUsdc = 12_345_678_900_000L,
                biometricThresholdMicroUsdc = 500_000_000_000L,
                spentTodayMicroUsdc = 17_500_000_000_000L, // > 100% (142% utilization!)
            ),
            "worst_agent_2" to RegentSpendPolicy(
                subjectId = "worst_agent_2",
                subjectName = agents[1].name,
                isPaused = true,
            ),
        )

        val cloakApprovals = listOf(
            CloakPendingApproval(
                id = "cloak_app_worst_1",
                kind = "privacy_pools_v2",
                title = "Aleksandra Wiśniewska-Kowalczyk — Cross-Rail Treasury Rebalance",
                summary = "Approve shielded settlement to bartholomew.fitzgerald@northwind-industries-holdings.example.com " +
                    "referencing https://example.com/workspaces/acme/projects/q3-launch/docs/9f8e7d6c5b4a?tab=comments&filter=unresolved " +
                    "— Line one\nLine two\nAlso verify Q3 Board Deck — FINAL (revised) v12 [approved by legal].pdf " +
                    "and literal markup <script>alert(1)</script> &amp; **bold** before signing.",
                amountMicroUSD = 12_345_678_900_000L,
                formattedAmount = "$12,345,678.90 USDC",
                deviceName = pairedCloak.deviceName,
                challengeNonce = "nonce-worst-1",
                privacyMetadata = CloakApprovalPrivacyMetadata(
                    protocolBadge = "Benachrichtigungseinstellungen",
                    aspStatus = "verified",
                ),
            ),
            CloakPendingApproval(
                id = "cloak_app_worst_2",
                kind = "privacy_pools_v2",
                title = "نور الهدى عبد الرحمن · Đặng Thị Ngọc Hân",
                summary = "Blocked ASP pending verification for shielded withdrawal.",
                amountMicroUSD = 1_284_500_000L,
                formattedAmount = "$1,284.50 USDC",
                deviceName = pairedCloak.deviceName,
                challengeNonce = "nonce-worst-2",
                privacyMetadata = CloakApprovalPrivacyMetadata(
                    protocolBadge = "Privacy Pools v2",
                    aspStatus = "pending",
                ),
            ),
        )

        val paymentRequests = listOf(
            PaymentRequestRecord(
                id = "req_worst_1",
                agentId = "worst_agent_1",
                agentName = "Aleksandra Wiśniewska-Kowalczyk — Research Procurement",
                agentWallet = agents[0].walletAddress,
                to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                recipientLabel = "bartholomew.fitzgerald@northwind-industries-holdings.example.com",
                amount = "12345678.90",
                note = "Q3 compute settlement for https://example.com/workspaces/acme/projects/q3-launch/docs/9f8e7d6c5b4a?tab=comments&filter=unresolved\n" +
                    "Line two — Paramètres de confidentialité et de sécurité &amp; <script>alert(1)</script> **bold** " +
                    "contact first.last+billing-notifications@example.com for invoice reconciliation across 1,284 nodes.",
                createdAt = "2026-12-09T09:30:00Z",
                status = "waiting",
            ),
            PaymentRequestRecord(
                id = "req_worst_2",
                agentId = "worst_agent_4",
                agentName = "🦊 Fox · Đặng Thị Ngọc Hân",
                agentWallet = agents[3].walletAddress,
                to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                amount = "0.000001",
                note = "Micro-inference settlement",
                createdAt = "2026-12-09T09:20:00Z",
                status = "waiting",
            ),
            PaymentRequestRecord(
                id = "req_worst_3",
                agentId = "worst_agent_3",
                agentName = "J",
                agentWallet = agents[2].walletAddress,
                to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                amount = "1.00",
                note = "",
                createdAt = "2026-12-08T12:00:00Z",
                status = "paid",
            ),
            PaymentRequestRecord(
                id = "req_worst_4",
                agentId = "worst_agent_2",
                agentName = "Konstantin Oberhauser-Wettstein",
                agentWallet = agents[1].walletAddress,
                to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                amount = "99999.99",
                note = "Paramètres de confidentialité et de sécurité — exceeded daily cap",
                createdAt = "2026-11-27T12:00:00Z",
                status = "declined",
            ),
        )

        val activityFeed = listOf(
            UnifiedActivityItem(
                id = "act_worst_1",
                kind = "onramp",
                title = "Coinbase Institutional Treasury Settlement — Q3 Board Deck",
                subtitle = "bartholomew.fitzgerald@northwind-industries-holdings.example.com",
                status = "complete",
                direction = "in",
                amountUSDC = "12345678.90",
                txHash = "0x" + "a".repeat(64),
                timestamp = "2026-12-09T09:15:00Z",
            ),
            UnifiedActivityItem(
                id = "act_worst_2",
                kind = "payment_request",
                title = "Đặng Thị Ngọc Hân — Research Grant",
                subtitle = "Invitation expired 12 days ago",
                status = "failed",
                direction = "out",
                amountUSDC = "0.000001",
                timestamp = "2026-12-09T08:45:00Z",
            ),
            UnifiedActivityItem(
                id = "act_worst_3",
                kind = "refill",
                title = "نور الهدى عبد الرحمن",
                subtitle = null,
                status = "pending",
                direction = "out",
                amountUSDC = "1284.50",
                timestamp = "2026-12-08T23:30:00Z",
            ),
            UnifiedActivityItem(
                id = "act_worst_4",
                kind = "payment_request",
                title = "👩🏽‍💻 Priya <script>alert(1)</script> &amp; **bold**",
                subtitle = "https://example.com/workspaces/acme/projects/q3-launch/docs/9f8e7d6c5b4a?tab=comments",
                status = "complete",
                direction = "in",
                amountUSDC = "42.50",
                timestamp = "2025-12-31T23:30:00-08:00",
            ),
            UnifiedActivityItem(
                id = "act_worst_5",
                kind = "onramp",
                title = "J",
                subtitle = "a@b.test",
                status = "",
                direction = "in",
                amountUSDC = "0.00",
                timestamp = "1970-01-01T00:00:00Z",
            ),
        )

        val longModel = ModelDescriptor(
            id = "worst-long-model-id",
            displayName = "DeepSeek-R1-Distill-Qwen-32B-Instruct-Benachrichtigungseinstellungen-Q4_K_M",
            route = InferenceRoute.VENICE_TEE,
            contextWindow = 131_072,
            isTeePrivate = true,
            privacyTier = "tee",
            description = "Long model name stress test",
        )

        val worstAttachments = listOf(
            ChatAttachment(
                id = "att_1",
                fileName = "Q3 Board Deck — FINAL (revised) v12 [approved by legal].pdf",
                mimeType = "application/pdf",
                byteCount = 4_200_000L,
                extractedText = "Deck v12",
                sha256 = "0".repeat(64),
            ),
            ChatAttachment(
                id = "att_2",
                fileName = "Q3 Board Deck — FINAL (revised) v13 [approved by legal].pdf",
                mimeType = "application/pdf",
                byteCount = 4_350_000L,
                extractedText = "Deck v13",
                sha256 = "1".repeat(64),
            ),
            ChatAttachment(
                id = "att_3",
                fileName = "IMG_20250914_183022_HDR_portrait_edited_edited.HEIC",
                mimeType = "image/heic",
                byteCount = 3_100_000L,
                extractedText = "Photo",
                sha256 = "2".repeat(64),
            ),
        )

        val worstThread = ChatThread(
            id = "thread_worst_1",
            title = "Aleksandra Wiśniewska-Kowalczyk — Q3 Board Deck — FINAL (revised) v12 [approved by legal].pdf",
            route = InferenceRoute.VENICE_TEE,
            modelId = longModel.id,
            createdAtEpochMs = nowMs - 3_600_000L,
            updatedAtEpochMs = nowMs,
            messages = listOf(
                ChatMessage(
                    id = "msg_worst_u1",
                    role = ChatRole.USER,
                    content = "Review https://example.com/workspaces/acme/projects/q3-launch/docs/9f8e7d6c5b4a?tab=comments&filter=unresolved " +
                        "from bartholomew.fitzgerald@northwind-industries-holdings.example.com for Đặng Thị Ngọc Hân & نور الهدى عبد الرحمن " +
                        "(<script>alert(1)</script> &amp; **bold**).",
                    attachments = worstAttachments,
                    redactionCount = 1_284,
                    route = InferenceRoute.VENICE_TEE,
                    modelId = longModel.id,
                    createdAtEpochMs = nowMs - 60_000L,
                ),
                ChatMessage(
                    id = "msg_worst_a1",
                    role = ChatRole.ASSISTANT,
                    content = "Verified **Đặng Thị Ngọc Hân** & `bartholomew.fitzgerald@northwind-industries-holdings.example.com`.\n\n" +
                        "Literal escaping check: `<script>alert(1)</script>` &amp; Benachrichtigungseinstellungen.\n\n" +
                        "Reference URL: https://example.com/workspaces/acme/projects/q3-launch/docs/9f8e7d6c5b4a?tab=comments&filter=unresolved",
                    reasoningContent = "Checked 1,284 entries across Aleksandra Wiśniewska-Kowalczyk's vault and validated every rail.",
                    toolTraces = listOf(
                        ToolCallTrace(
                            id = "trace_1",
                            toolName = "wallet_balance_reconciliation_benachrichtigungseinstellungen",
                            argumentsSummary = "address=$smartAddr",
                            resultSummary = "Balance $12,345,678.901234 USDC · 1,284 pending CCTP burns",
                        ),
                    ),
                    sentCloudReceipt = SentCloudReceipt(
                        id = "rcpt_worst_1",
                        providerName = "Venice Private TEE",
                        modelName = longModel.displayName,
                        transport = "TLS 1.3 · Zero Data Retention",
                        outgoingText = "Review [URL_1] from [EMAIL_1]...",
                        wireMessages = emptyList(),
                        replacements = emptyList(),
                        replacementCount = 1_284,
                        priorTurnCount = 42,
                        localContextExcludedNote = "Excluded USER.md & MEMORY.md",
                        sentAtEpochMs = nowMs - 55_000L,
                        transportConfirmed = true,
                        restoredPlaceholderCount = 1_284,
                    ),
                    route = InferenceRoute.VENICE_TEE,
                    modelId = longModel.id,
                    promptTokens = 48_120,
                    completionTokens = 1_000_000,
                    costUsd = 12.3456,
                    latencyMs = 128_400L,
                    redactionCount = 1_284,
                    errorMessage = "Partial rate-limit notice from https://ops.sub.department.region.example.test/v1/chat/completions",
                    createdAtEpochMs = nowMs - 50_000L,
                ),
            ),
        )

        val cloakMeshModels = listOf(
            CloakMeshModel(id = "m1", name = "DeepSeek-R1-Distill-Qwen-32B-Instruct", quant = "Q4_K_M_XL", loaded = true),
            CloakMeshModel(id = "m2", name = "Benachrichtigungseinstellungen-70B", quant = "IQ3_XXS", loaded = false),
            CloakMeshModel(id = "m3", name = "Đặng-Thị-Ngọc-Hân-Vision-14B", quant = "BF16", loaded = true),
        )

        val queuedOffline = List(12) { idx ->
            QueuedOfflinePrompt(
                id = "q_worst_$idx",
                threadId = worstThread.id,
                rawPrompt = "Queued prompt #${idx + 1}: https://example.com/workspaces/acme/projects/q3-launch/docs/9f8e7d6c5b4a?tab=comments&filter=unresolved",
                route = InferenceRoute.VENICE_TEE,
                modelId = longModel.id,
                queuedAtEpochMs = nowMs - idx * 60_000L,
            )
        }

        return base.copy(
            authStatus = RegentsAuthStatus.Authenticated(
                account = account,
                isPreviewSession = false,
            ),
            serverAccount = account,
            smartAccountAddress = smartAddr,
            smartAccountUsdc = BaseUSDC.parse("12345678.901234") ?: BaseUSDC(12_345_678_901_234L),
            walletSnapshotCachedAtMs = nowMs - 12L * 86_400_000L,
            networkStatus = NetworkMonitor.Status(
                isOnline = false,
                isOnWifiOrEthernet = false,
                isUnmetered = false,
                posture = NetworkPosture.OFFLINE,
            ),
            preferences = base.preferences.copy(
                activeRoute = InferenceRoute.VENICE_TEE,
                activeModelId = longModel.id,
                pairedCloakDevices = listOf(pairedCloak),
                activeCloakDeviceId = pairedCloak.deviceId,
            ),
            availableModels = listOf(longModel) + DefaultModels.curatedModels,
            cloakWallets = cloakWallets,
            cloakControlStatus = cloakControlStatus,
            cloakMeshModels = cloakMeshModels,
            cloakApprovals = cloakApprovals,
            agents = agents,
            agentPolicies = agentPolicies,
            globalSpendPolicy = RegentSpendPolicy(
                dailyAutoApproveLimitMicroUsdc = 12_345_678_900_000L,
                biometricThresholdMicroUsdc = 100_000_000_000L,
            ),
            paymentRequests = paymentRequests,
            activityFeed = activityFeed,
            veniceBalance = VeniceAccountBalance(usd = 987_654.32, diem = 1_234.56, canSpend = true),
            threads = listOf(worstThread),
            activeThreadId = worstThread.id,
            pendingAttachments = worstAttachments,
            queuedOfflinePrompts = queuedOffline,
        )
    }

    private fun buildEmptyCase(base: RegentsUiState): RegentsUiState {
        val smartAddr = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F"
        val account = RegentsAccountSummary(
            handle = "",
            displayName = null,
            privyUserId = "did:privy:stress_empty_01",
            primarySmartAccount = smartAddr,
            linkedWallets = emptyList(),
            pairedDevices = emptyList(),
        )
        val emptyThread = ChatThread(
            id = "thread_empty_1",
            title = "",
            messages = emptyList(),
            createdAtEpochMs = 1_796_824_800_000L,
            updatedAtEpochMs = 1_796_824_800_000L,
        )
        return base.copy(
            authStatus = RegentsAuthStatus.Authenticated(
                account = account,
                isPreviewSession = true,
            ),
            serverAccount = account,
            smartAccountAddress = smartAddr,
            smartAccountUsdc = BaseUSDC.ZERO,
            preferences = base.preferences.copy(
                pairedCloakDevices = emptyList(),
                activeCloakDeviceId = null,
            ),
            connectedVaults = emptyList(),
            agents = emptyList(),
            agentPolicies = emptyMap(),
            paymentRequests = emptyList(),
            cloakApprovals = emptyList(),
            cloakWallets = null,
            cloakControlStatus = null,
            cloakMeshModels = emptyList(),
            activityFeed = emptyList(),
            veniceBalance = null,
            threads = listOf(emptyThread),
            activeThreadId = emptyThread.id,
            pendingAttachments = emptyList(),
            queuedOfflinePrompts = emptyList(),
        )
    }

    private fun buildOneCase(base: RegentsUiState): RegentsUiState {
        val nowMs = 1_796_824_800_000L
        val smartAddr = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F"
        val account = RegentsAccountSummary(
            handle = "jo",
            displayName = "Jo",
            privyUserId = "did:privy:stress_one_01",
            email = "a@b.test",
            primarySmartAccount = smartAddr,
            linkedWallets = listOf(
                RegentsLinkedWallet(address = smartAddr, label = "Primary", isPrimary = true),
            ),
            pairedDevices = listOf(
                RegentsPairedDevice(id = "dev_one_1", name = "Mac", kind = "cloak_mac"),
            ),
        )
        val pairedCloak = CloakPairedDevice(
            deviceId = "cloak_one_1",
            deviceName = "Jo's Mac",
            endpointUrl = "http://192.168.1.5:17654",
            platform = "macos",
            confirmed = true,
            pairedAtEpochMs = nowMs - 60_000L,
            activeTransport = "LAN",
        )
        val agent = AgentRecord(
            id = "one_agent_1",
            name = "Jo",
            kind = "muse",
            walletAddress = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
            trust = "paired",
            usdcBalance = "1.00",
        )
        val req = PaymentRequestRecord(
            id = "one_req_1",
            agentId = agent.id,
            agentName = "Jo",
            agentWallet = agent.walletAddress,
            to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
            amount = "1.00",
            note = "1 credit",
            createdAt = Instant.ofEpochMilli(nowMs).toString(),
            status = "waiting",
        )
        val att = ChatAttachment(
            id = "one_att_1",
            fileName = "note.txt",
            mimeType = "text/plain",
            byteCount = 128L,
            extractedText = "Hi",
            sha256 = "0".repeat(64),
        )
        val thread = ChatThread(
            id = "thread_one_1",
            title = "Jo",
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs,
            messages = listOf(
                ChatMessage(
                    id = "one_msg_1",
                    role = ChatRole.USER,
                    content = "Hi",
                    attachments = listOf(att),
                    redactionCount = 1,
                    createdAtEpochMs = nowMs,
                ),
            ),
        )
        return base.copy(
            authStatus = RegentsAuthStatus.Authenticated(
                account = account,
                isPreviewSession = false,
            ),
            serverAccount = account,
            smartAccountAddress = smartAddr,
            smartAccountUsdc = BaseUSDC.ONE_DOLLAR,
            preferences = base.preferences.copy(
                pairedCloakDevices = listOf(pairedCloak),
                activeCloakDeviceId = pairedCloak.deviceId,
            ),
            cloakWallets = CloakWalletsSummaryResponse(
                deviceName = pairedCloak.deviceName,
                totalSpendableMicroUSD = 1_000_000L,
                formattedTotalUSD = "$1.00",
                arc = CloakArcWalletSummary(status = "ready", pendingCCTPBurns = 1, totalMicroUSD = 1_000_000L),
                shielded = CloakShieldedWalletSummary(
                    status = "ready",
                    torPosture = "tor",
                    noteCount = 1,
                    shieldedBalanceText = "1.00 USDC",
                    isAvailable = true,
                ),
            ),
            agents = listOf(agent),
            paymentRequests = listOf(req),
            cloakApprovals = emptyList(),
            activityFeed = listOf(
                UnifiedActivityItem(
                    id = "one_act_1",
                    kind = "payment_request",
                    title = "Jo",
                    subtitle = "1 item",
                    status = "complete",
                    direction = "in",
                    amountUSDC = "1.00",
                    timestamp = Instant.ofEpochMilli(nowMs).toString(),
                ),
            ),
            veniceBalance = VeniceAccountBalance(usd = 1.0, diem = 1.0, canSpend = true),
            threads = listOf(thread),
            activeThreadId = thread.id,
            pendingAttachments = listOf(att),
            queuedOfflinePrompts = listOf(
                QueuedOfflinePrompt(
                    id = "one_q_1",
                    threadId = thread.id,
                    rawPrompt = "One queued prompt",
                    route = InferenceRoute.VENICE_TEE,
                    modelId = DefaultModels.VENICE_DEFAULT_ID,
                    queuedAtEpochMs = nowMs,
                ),
            ),
        )
    }

    private fun buildHugeCase(base: RegentsUiState): RegentsUiState {
        val smartAddr = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F"
        val account = RegentsAccountSummary(
            handle = "northwind_treasury",
            displayName = "Northwind Treasury (1,024 Agents)",
            privyUserId = "did:privy:stress_huge_01",
            primarySmartAccount = smartAddr,
            linkedWallets = List(24) { i ->
                RegentsLinkedWallet(
                    address = "0x71C7656EC7ab88b098defB751B7401B5f6d8%04x".format(i),
                    label = "Treasury Vault #${i + 1}",
                    isPrimary = i == 0,
                )
            },
            pairedDevices = List(12) { i ->
                RegentsPairedDevice(id = "d_$i", name = "Workstation #${i + 1}", kind = "cloak_mac")
            },
        )
        return base.copy(
            authStatus = RegentsAuthStatus.Authenticated(
                account = account,
                isPreviewSession = false,
            ),
            serverAccount = account,
            smartAccountAddress = smartAddr,
            smartAccountUsdc = BaseUSDC.parse("12345678.90") ?: BaseUSDC(12_345_678_900_000L),
            agents = cachedHugeAgents,
            paymentRequests = cachedHugeRequests,
            cloakApprovals = emptyList(),
            activityFeed = cachedHugeActivity,
            veniceBalance = VeniceAccountBalance(usd = 1284.0, diem = 100.0, canSpend = true),
        )
    }
}

/**
 * Plain, neutral, dev-only floating segmented toggle (`BuildConfig.DEBUG` only).
 * Deliberately unstyled system chrome so it stays visually separate from the product UI under test.
 */
@Composable
fun DebugUiStressToggleBar(
    selected: DebugUiStressPreset,
    onSelect: (DebugUiStressPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!BuildConfig.DEBUG) return
    Row(
        modifier = modifier
            .shadow(4.dp, RoundedCornerShape(999.dp))
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFFE5E7EB))
            .border(1.dp, Color(0xFFD1D5DB), RoundedCornerShape(999.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DebugUiStressPreset.entries.forEach { preset ->
            val active = preset == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) Color.White else Color.Transparent)
                    .clickable { onSelect(preset) }
                    .semantics { contentDescription = "Stress dataset ${preset.label}" }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = preset.label,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) Color(0xFF111827) else Color(0xFF4B5563),
                    maxLines = 1,
                )
            }
        }
    }
}
