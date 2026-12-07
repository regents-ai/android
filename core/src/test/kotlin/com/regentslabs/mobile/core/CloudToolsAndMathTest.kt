package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.markdown.InlineSpan
import com.regentslabs.mobile.core.markdown.LatexMathFormatter
import com.regentslabs.mobile.core.markdown.MarkdownBlock
import com.regentslabs.mobile.core.markdown.RegentMarkdownParser
import com.regentslabs.mobile.core.model.CloudWireMessage
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.PreparedCloudRequest
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.OpenAiToolCallAccumulator
import com.regentslabs.mobile.core.network.OpenAiToolCallDelta
import com.regentslabs.mobile.core.network.OpenAiToolDefinition
import com.regentslabs.mobile.core.network.VeniceAuth
import com.regentslabs.mobile.core.network.VenicePrivateClient
import com.regentslabs.mobile.core.qr.RegentsAppLink
import com.regentslabs.mobile.core.security.RedactionMap
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudToolsAndMathTest {

    @Test
    fun `tool call accumulator reassembles chunked OpenAI SSE tool calls`() {
        val acc = OpenAiToolCallAccumulator()
        acc.ingest(listOf(OpenAiToolCallDelta(index = 0, id = "call_1", name = "wallet_", argumentsChunk = "{")))
        acc.ingest(listOf(OpenAiToolCallDelta(index = 0, name = "balance", argumentsChunk = "}")))
        acc.ingest(listOf(OpenAiToolCallDelta(index = 1, id = "call_2", name = "list_agents", argumentsChunk = "")))

        val calls = acc.finalize()
        assertEquals(2, calls.size)
        assertEquals("call_1", calls[0].id)
        assertEquals("wallet_balance", calls[0].name)
        assertEquals("{}", calls[0].argumentsJson)
        assertEquals("call_2", calls[1].id)
        assertEquals("list_agents", calls[1].name)
        assertEquals("{}", calls[1].argumentsJson)
    }

    @Test
    fun `Venice SSE stream captures reasoning_content, tool_calls, usage, cost, and onRequestSent`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val sse = buildString {
                appendLine("""data: {"choices":[{"delta":{"reasoning_content":"Checking wallet first."}}]}""")
                appendLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_w","function":{"name":"wallet_balance","arguments":"{}"}}]}}]}""")
                appendLine("""data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":42,"completion_tokens":11},"cost":{"usd":0.0012}}""")
                appendLine("data: [DONE]")
            }
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .body(sse)
                    .build()
            )
            var receiptCallbackFired = false
            val client = VenicePrivateClient(
                baseUrl = server.url("/api/v1").toString(),
                client = OkHttpClient(),
            )
            val chunks = client.streamChat(
                auth = VeniceAuth.ApiKey("sk_test"),
                modelId = "llama-3.3-70b",
                messages = listOf(OpenAiChatMessage("user", "What is my USDC balance?")),
                tools = listOf(OpenAiToolDefinition("wallet_balance", "Read Base USDC balance")),
                onRequestSent = { receiptCallbackFired = true },
            ).toList()

            assertTrue(receiptCallbackFired)
            assertEquals("Checking wallet first.", chunks.joinToString("") { it.reasoningDelta })
            val finalChunk = chunks.last()
            assertTrue(finalChunk.finished)
            assertEquals("tool_calls", finalChunk.finishReason)
            assertEquals(1, finalChunk.completedToolCalls.size)
            assertEquals("wallet_balance", finalChunk.completedToolCalls.first().name)
            assertEquals(42, finalChunk.promptTokens)
            assertEquals(11, finalChunk.completionTokens)
            assertEquals(0.0012, finalChunk.costUsd ?: 0.0, 0.00001)

            val recorded = server.takeRequest()
            val reqBody = recorded.body?.utf8().orEmpty()
            assertTrue(reqBody.contains("\"wallet_balance\""))
            assertTrue(reqBody.contains("\"include_venice_system_prompt\":false"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `LaTeX formatter and markdown parser handle math delimiters while preserving prices`() {
        assertEquals("½", LatexMathFormatter.format("""\frac{1}{2}"""))
        assertEquals("(a + b)/c", LatexMathFormatter.format("""\frac{a + b}{c}"""))
        assertEquals("ℝ", LatexMathFormatter.format("""\mathbb{R}"""))
        assertEquals("α + β ≤ ∞", LatexMathFormatter.format("""\alpha + \beta \leq \infty"""))
        assertEquals("x² + aᵢ", LatexMathFormatter.format("""x^2 + a_i"""))
        assertEquals("³√(27)", LatexMathFormatter.format("""\sqrt[3]{27}"""))

        val md = """
            Fee is $5 and $12.50, while energy is \(E = mc^2\).

            \[
            \sum_{i=1}^{n} x_i
            \]
        """.trimIndent()
        val blocks = RegentMarkdownParser.parse(md)
        assertEquals(2, blocks.size)
        val para = blocks[0] as MarkdownBlock.Paragraph
        assertTrue(para.spans.any { it is InlineSpan.Math && it.expression == "E = mc^2" })
        // Currency prices stay plain Text
        assertTrue(para.spans.none { it is InlineSpan.Math && it.expression.contains("12.50") })
        val display = blocks[1] as MarkdownBlock.DisplayMath
        assertTrue(LatexMathFormatter.format(display.expression).contains("∑"))
    }

    @Test
    fun `app deep link router resolves widget, notification, and Coinbase onramp return URIs`() {
        assertEquals(RegentsAppLink.OpenChat, RegentsAppLink.parse("regentsmobile://chat"))
        assertEquals(RegentsAppLink.OpenWallet, RegentsAppLink.parse("regentsmobile://wallet"))
        assertEquals(RegentsAppLink.OpenScanner, RegentsAppLink.parse("regentsmobile://scan"))
        assertEquals(RegentsAppLink.OpenSendUsdc, RegentsAppLink.parse("regentsmobile://send"))
        assertEquals(RegentsAppLink.OpenRequests, RegentsAppLink.parse("regentsmobile://requests"))
        assertEquals(RegentsAppLink.OpenSettings, RegentsAppLink.parse("regentsmobile://settings"))
        assertEquals(RegentsAppLink.OnrampReturn, RegentsAppLink.parse("regentsmobile://onramp-return?status=success"))
        assertTrue(RegentsAppLink.parse("regentsmobile://auth/qr?challenge=abc") is RegentsAppLink.ExternalOrQr)
        assertTrue(RegentsAppLink.parse("https://regents.sh/pair?code=ABCD1234") is RegentsAppLink.ExternalOrQr)
    }

    @Test
    fun `prepared cloud request records deterministic SHA-256, aliases, and excluded local turns`() {
        val redactionMap = RedactionMap()
        val redacted = redactionMap.redact("Email alice@example.com about Base USDC.").redactedText
        val wires = listOf(
            CloudWireMessage("0-system", "system", "You are Regents."),
            CloudWireMessage("final-user", "user", redacted),
        )
        val req1 = PreparedCloudRequest.build(
            threadId = "thread_1",
            route = InferenceRoute.VENICE_TEE,
            modelName = "llama-3.3-70b",
            wireMessages = wires,
            outgoingText = redacted,
            redactionEntries = redactionMap.snapshot(),
            priorTurnCount = 0,
            excludedLocalTurnCount = 2,
        )
        val req2 = PreparedCloudRequest.build(
            threadId = "thread_1",
            route = InferenceRoute.VENICE_TEE,
            modelName = "llama-3.3-70b",
            wireMessages = wires,
            outgoingText = redacted,
            redactionEntries = redactionMap.snapshot(),
            priorTurnCount = 0,
            excludedLocalTurnCount = 2,
        )

        assertEquals(64, req1.fingerprint.length)
        assertEquals(req1.fingerprint, req2.fingerprint)
        assertEquals(1, req1.replacementCount)
        assertTrue(req1.localContextExcludedNote.contains("2 prior local-only turn(s)"))

        val receipt = req1.toSentReceipt(restoredPlaceholderCount = 1)
        assertEquals("1 detail shielded · View", receipt.pillLabel)
        assertEquals(1, receipt.restoredPlaceholderCount)
    }
}
