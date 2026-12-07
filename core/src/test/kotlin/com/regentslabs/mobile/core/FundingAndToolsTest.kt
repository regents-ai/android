package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.markdown.InlineSpan
import com.regentslabs.mobile.core.markdown.MarkdownBlock
import com.regentslabs.mobile.core.markdown.RegentMarkdownParser
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RampAmountSide
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RampMethod
import com.regentslabs.mobile.core.model.RampTransaction
import com.regentslabs.mobile.core.model.RegentFundingWaterfallPolicy
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyState
import com.regentslabs.mobile.core.model.RegentsToolContextSnapshot
import com.regentslabs.mobile.core.model.RegentsToolExecutor
import com.regentslabs.mobile.core.model.RegentsToolKind
import com.regentslabs.mobile.core.model.SpendPolicyDecision
import com.regentslabs.mobile.core.model.UnifiedActivityExporter
import com.regentslabs.mobile.core.model.UnifiedActivityItem
import com.regentslabs.mobile.core.model.WritingModelOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FundingAndToolsTest {

    @Test
    fun `spend policy evaluator is strictly fail-closed across every boundary`() {
        val everyday = RegentSpendPolicy(
            subjectId = "agent_1",
            subjectName = "Muse",
            dailyAutoApproveLimitMicroUsdc = 25_000_000L,
            biometricThresholdMicroUsdc = 10_000_000L,
            spentTodayMicroUsdc = 20_000_000L,
            isPaused = false,
        )

        // Within remaining $5 daily and under $10 biometric threshold -> auto-approve
        val ok = everyday.evaluate(BaseUSDC(4_000_000L))
        assertTrue(ok is SpendPolicyDecision.AutoApprove)
        assertEquals(BaseUSDC(1_000_000L), (ok as SpendPolicyDecision.AutoApprove).remainingDailyUsdc)

        // Exceeds remaining daily headroom ($6 > $5 left) -> require biometric
        assertTrue(everyday.evaluate(BaseUSDC(6_000_000L)) is SpendPolicyDecision.RequireBiometric)

        // Exceeds per-tx biometric threshold ($11 > $10) -> require biometric
        assertTrue(everyday.copy(spentTodayMicroUsdc = 0L).evaluate(BaseUSDC(11_000_000L)) is SpendPolicyDecision.RequireBiometric)

        // Paused policy -> ALWAYS deny
        assertTrue(everyday.copy(isPaused = true).evaluate(BaseUSDC.ONE_DOLLAR) is SpendPolicyDecision.Deny)

        // Zero or malformed amount -> ALWAYS deny
        assertTrue(everyday.evaluate(BaseUSDC.ZERO) is SpendPolicyDecision.Deny)
        assertTrue(everyday.evaluateAmountString("-5.00") is SpendPolicyDecision.Deny)

        // Missing optional policy -> require biometric
        assertTrue(RegentSpendPolicy.evaluateOptional(null, BaseUSDC.ONE_DOLLAR) is SpendPolicyDecision.RequireBiometric)
    }

    @Test
    fun `universal privacy state machine preserves pre-master baseline and manual overrides`() {
        val initial = RegentUniversalPrivacyState(hideBalances = true, appSwitcherCurtain = false)
        val masterOn = initial.withMasterEnabled(true)
        assertTrue(masterOn.isMasterEnabled)
        assertEquals(4, masterOn.activeCount)
        assertTrue(masterOn.cloakLocalOnly)

        // User manually disables widget masking while master is on
        val overridden = masterOn.withSubsystem(RegentPrivacySubsystem.WIDGET_MASKING, false)
        assertTrue(overridden.hasCustomOverrides)
        assertFalse(overridden.maskWidgets)
        assertEquals(3, overridden.activeCount)

        // Turning master OFF restores baseline (`hideBalances = true`, `appSwitcherCurtain = false`)
        // while keeping overridden subsystem (`maskWidgets = false`)
        val restored = overridden.withMasterEnabled(false)
        assertFalse(restored.isMasterEnabled)
        assertTrue(restored.hideBalances)
        assertFalse(restored.appSwitcherCurtain)
        assertFalse(restored.maskWidgets)
        assertFalse(restored.cloakLocalOnly)
    }

    @Test
    fun `csv exporter neutralizes OWASP spreadsheet formula injection and validates BaseScan URLs`() {
        assertEquals("'=cmd|' /C calc'!A0", UnifiedActivityExporter.sanitizeCsvField("=cmd|' /C calc'!A0"))
        assertEquals("\"' +SUM(A1:A2)\"", UnifiedActivityExporter.sanitizeCsvField(" +SUM(A1:A2)"))
        assertEquals("'-100", UnifiedActivityExporter.sanitizeCsvField("-100"))
        assertEquals("'@evil", UnifiedActivityExporter.sanitizeCsvField("@evil"))

        val validHash = "0x" + "a".repeat(64)
        assertEquals("https://basescan.org/tx/$validHash", UnifiedActivityItem.validatedBaseScanUrl("https://basescan.org/tx/$validHash"))
        assertNull(UnifiedActivityItem.validatedBaseScanUrl("https://evil.com/tx/$validHash"))
        assertNull(UnifiedActivityItem.validatedBaseScanUrl("http://basescan.org/tx/$validHash"))

        val csv = UnifiedActivityExporter.exportCsv(
            listOf(
                UnifiedActivityItem(
                    id = "1",
                    kind = "onramp",
                    title = "=HACK",
                    status = "complete",
                    direction = "in",
                    amountUSDC = "25.00",
                    amountMicroUSDC = 25_000_000L,
                    txHash = validHash,
                    timestamp = "2026-12-07T00:00:00Z",
                )
            )
        )
        assertTrue(csv.startsWith("id,timestamp,kind,direction,status,title,subtitle,amountUSDC,amountMicroUSDC,counterparty,txHash,baseScanUrl\r\n"))
        assertTrue(csv.contains("'=HACK"))
    }

    @Test
    fun `validates ramp sell transfers and canonical Techtree order URLs`() {
        val wallet = EvmAddress.require("0x1111111111111111111111111111111111111111")
        val dest = "0x2222222222222222222222222222222222222222"
        val future = Instant.now().plusSeconds(600).toString()
        val sellTx = RampTransaction(
            id = "ramp-1",
            direction = RampDirection.SELL,
            method = RampMethod.COINBASE,
            status = "transferRequired",
            amount = "50.00",
            amountSide = RampAmountSide.CRYPTO,
            walletAddress = wallet.value,
            transfer = RampTransaction.Transfer(dest, "50.00", future, "USDC", "base"),
        )
        assertNotNull(sellTx.transferForSigning(wallet))
        // Reject spoofed USDC contract as sell target
        assertNull(sellTx.copy(transfer = sellTx.transfer!!.copy(address = BaseChain.USDC_CONTRACT)).transferForSigning(wallet))

        val order = WritingModelOrder(
            id = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
            stage = "ready",
            websiteURL = "https://regents.sh/techtree/account/orders/aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
        )
        assertNotNull(order.verifiedWebsiteUrl("regents.sh"))
        assertNull(order.copy(websiteURL = "https://evil.sh/techtree/account/orders/aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee").verifiedWebsiteUrl("regents.sh"))
    }

    @Test
    fun `funding waterfall, regents tools, and markdown parser work deterministically`() {
        val vault = RegentFundingWaterfallPolicy.VaultCandidate(
            id = "v1",
            label = "Cloak Treasury",
            address = EvmAddress.require("0x3333333333333333333333333333333333333333"),
            baseUsdcBalance = BaseUSDC(50_000_000L),
            source = "cloak",
        )
        val fromVault = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC(30_000_000L),
            smartAccountBalance = BaseUSDC.TEN_DOLLARS,
            connectedVaults = listOf(vault),
        )
        assertTrue(fromVault is RegentFundingWaterfallPolicy.FundingPlan.TransferFromVault)

        val snapshot = RegentsToolContextSnapshot(
            smartAccountAddress = "0x1111111111111111111111111111111111111111",
            smartAccountUsdc = BaseUSDC(42_000_000L),
            connectedVaults = emptyList(),
            agents = listOf(AgentRecord(id = "a1", name = "Researcher", trust = "paired")),
            pendingRequests = emptyList(),
            spendPolicy = RegentSpendPolicy(),
            hideBalances = false,
        )
        assertTrue(RegentsToolKind.WALLET_BALANCE in RegentsToolExecutor.detectRelevantTools("Check my USDC balance"))
        assertTrue(RegentsToolExecutor.execute(RegentsToolKind.WALLET_BALANCE, snapshot).resultSummary.contains("42.00 USDC"))

        val blocks = RegentMarkdownParser.parse("# Title\nCost $25.00 with **bold** and ${'$'}x^2${'$'}")
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        val para = blocks[1] as MarkdownBlock.Paragraph
        assertTrue(para.spans.any { it is InlineSpan.Bold })
        assertTrue(para.spans.any { it is InlineSpan.Math })
    }
}
