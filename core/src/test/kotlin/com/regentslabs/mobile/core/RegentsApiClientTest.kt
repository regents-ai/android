package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.RegentsApiClient
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.network.VenicePrivateClient
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegentsApiClientTest {

    @Test
    fun `deserializes both modern paired and legacy trust agent schemas`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "agents": [
                            {"id": "ag_1", "name": "Ops Agent", "paired": true, "createdAt": "2026-12-01T10:00:00Z"},
                            {"id": "ag_2", "name": "Legacy Bot", "trust": "trusted", "addedAt": "2026-11-15T08:00:00Z"}
                          ]
                        }
                        """.trimIndent()
                    )
                    .build()
            )
            val client = RegentsApiClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
                accessTokenProvider = { "privy_access_token_123" },
            )
            val agents = client.listAgents()
            assertEquals(2, agents.size)
            assertTrue(agents[0].isPaired)
            assertEquals("2026-12-01T10:00:00Z", agents[0].effectiveCreatedAt)
            assertTrue(agents[1].isPaired)
            assertEquals("2026-11-15T08:00:00Z", agents[1].effectiveCreatedAt)

            val recorded = server.takeRequest()
            assertEquals("Bearer privy_access_token_123", recorded.headers["Authorization"])
        } finally {
            server.close()
        }
    }

    @Test
    fun `streams Venice SSE chunks and captures token usage`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val ssePayload = """
                data: {"choices":[{"delta":{"content":"Hello "}}]}

                data: {"choices":[{"delta":{"content":"Regents!"}}]}

                data: {"choices":[],"usage":{"prompt_tokens":18,"completion_tokens":4}}

                data: [DONE]

            """.trimIndent()

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .body(ssePayload)
                    .build()
            )

            val client = VenicePrivateClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
            )
            val chunks = client.streamChat(
                apiKey = "test_venice_key",
                modelId = "llama-3.3-70b",
                messages = listOf(OpenAiChatMessage("user", "Hi")),
            ).toList()

            val fullReply = chunks.joinToString("") { it.deltaText }
            assertEquals("Hello Regents!", fullReply)
            val finalChunk = chunks.last()
            assertTrue(finalChunk.finished)
            assertEquals(18, finalChunk.promptTokens)
            assertEquals(4, finalChunk.completionTokens)
        } finally {
            server.close()
        }
    }
}
