package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.markdown.InlineSpan
import com.regentslabs.mobile.core.markdown.MarkdownBlock
import com.regentslabs.mobile.core.markdown.RegentMarkdownParser
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RegentFundingWaterfallPolicy
import com.regentslabs.mobile.core.model.RegentsToolContextSnapshot
import com.regentslabs.mobile.core.model.RegentsToolExecutor
import com.regentslabs.mobile.core.model.RegentsToolKind
import com.regentslabs.mobile.core.model.SpendPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FundingAndToolsTest {

    @Test
    fun `funding waterfall selects smart account, vault, or rounded onramp deterministically`() {
        val vault = RegentFundingWaterfallPolicy.VaultCandidate(
            id = "v1",
            label = "Cloak Treasury",
            address = EvmAddress.require("0x3333333333333333333333333333333333333333"),
            baseUsdcBalance = BaseUSDC(50_000_000L),
            source = "cloak",
        )

        val ready = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC.TEN_DOLLARS,
            smartAccountBalance = BaseUSDC.TWENTY_FIVE_DOLLARS,
            connectedVaults = listOf(vault),
        )
        assertTrue(ready is RegentFundingWaterfallPolicy.FundingPlan.Ready)

        val fromVault = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC(30_000_000L),
            smartAccountBalance = BaseUSDC.TEN_DOLLARS,
            connectedVaults = listOf(vault),
        )
        assertTrue(fromVault is RegentFundingWaterfallPolicy.FundingPlan.TransferFromVault)
        assertEquals(BaseUSDC(20_000_000L), (fromVault as RegentFundingWaterfallPolicy.FundingPlan.TransferFromVault).shortfall)
        assertTrue(fromVault.coversFullShortfall)

        val fromOnramp = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC(12_000_000L),
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        )
        assertTrue(fromOnramp is RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp)
        assertEquals(BaseUSDC(15_000_000L), (fromOnramp as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp).suggestedTopUpAmount)
    }

    @Test
    fun `regents chat tools execute locally and respect balance privacy mode`() {
        val snapshot = RegentsToolContextSnapshot(
            smartAccountAddress = "0x1111111111111111111111111111111111111111",
            smartAccountUsdc = BaseUSDC(42_000_000L),
            connectedVaults = emptyList(),
            agents = listOf(AgentRecord(id = "a1", name = "Researcher", paired = true)),
            pendingRequests = emptyList(),
            spendPolicy = SpendPolicy(),
            hideBalances = false,
        )
        val detected = RegentsToolExecutor.detectRelevantTools("What is my USDC balance and spend limit?")
        assertTrue(RegentsToolKind.WALLET_BALANCE in detected)
        assertTrue(RegentsToolKind.SPEND_POLICY in detected)

        val trace = RegentsToolExecutor.execute(RegentsToolKind.WALLET_BALANCE, snapshot)
        assertTrue(trace.resultSummary.contains("42.00 USDC"))

        val discreetTrace = RegentsToolExecutor.execute(
            RegentsToolKind.WALLET_BALANCE,
            snapshot.copy(hideBalances = true),
        )
        assertTrue(discreetTrace.resultSummary.contains("Balances hidden"))
    }

    @Test
    fun `markdown parser handles headings, code blocks, tables, math, and literal prices`() {
        val md = """
            # Portfolio Summary
            Balance is $25.00 and **ready** with `BaseUSDC` and inline math ${'$'}a^2 + b^2 = c^2${'$'}.

            | Asset | Amount |
            | --- | --- |
            | USDC | 25.00 |

            ```kotlin
            val x = BaseUSDC.TEN_DOLLARS
            ```

            $$
            \sum_{i=1}^{n} x_i
            $$
        """.trimIndent()

        val blocks = RegentMarkdownParser.parse(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        val para = blocks[1] as MarkdownBlock.Paragraph
        assertTrue(para.spans.any { it is InlineSpan.Bold && it.value == "ready" })
        assertTrue(para.spans.any { it is InlineSpan.Code && it.value == "BaseUSDC" })
        assertTrue(para.spans.any { it is InlineSpan.Math && it.expression.contains("a^2") })
        assertTrue(blocks.any { it is MarkdownBlock.PipeTable && it.headers == listOf("Asset", "Amount") })
        assertTrue(blocks.any { it is MarkdownBlock.CodeBlock && it.language == "kotlin" })
        assertTrue(blocks.any { it is MarkdownBlock.DisplayMath })
    }
}
