package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.RegentsApiClient
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.network.VeniceAuth
import com.regentslabs.mobile.core.network.VenicePrivateClient
import com.regentslabs.mobile.core.network.VeniceWalletSigner
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Base64

class RegentsApiClientTest {

    @Test
    fun `matches live regents-mobile-server prepare, portfolio, and dual-schema agent contracts`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val wallet = EvmAddress.require("0x1111111111111111111111111111111111111111")
            val recipient = EvmAddress.require("0x2222222222222222222222222222222222222222")
            val calldata = BaseUSDC.TEN_DOLLARS.encodeErc20TransferCalldata(recipient)

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "agents": [
                            {"id": "ag_1", "name": "Muse", "kind": "muse", "walletAddress": "0x2222222222222222222222222222222222222222", "trust": "paired", "addedAt": "2026-12-01T10:00:00Z", "usdcBalance": "12.50"},
                            {"id": "ag_2", "name": "Ops", "paired": true, "createdAt": "2026-12-02T10:00:00Z"}
                          ],
                          "balancesAvailable": true
                        }
                        """.trimIndent()
                    )
                    .build()
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "wallet_action": {
                            "action": "pay",
                            "chain_id": 8453,
                            "request_id": "req_99",
                            "to": "${BaseChain.USDC_CONTRACT}",
                            "value": "0",
                            "data": "$calldata",
                            "expected_signer": "${wallet.value}",
                            "recipient": "${recipient.value}",
                            "amount_raw": "10000000"
                          }
                        }
                        """.trimIndent()
                    )
                    .build()
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "portfolio": {
                            "chain_id": 8453,
                            "block_number": 25000000,
                            "wallets": [
                              {"wallet_address": "${wallet.value}", "eth_balance": "0.02", "usdc_balance": "145.25"}
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                    .build()
            )

            val client = RegentsApiClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
                accessTokenProvider = { "privy_access_token_123" },
                idTokenProvider = { "privy_id_token_456" },
            )

            val agentsRes = client.listAgents()
            assertEquals(2, agentsRes.agents.size)
            assertTrue(agentsRes.agents[0].isPaired)
            assertTrue(agentsRes.agents[1].isPaired)
            assertEquals("Bearer privy_access_token_123", server.takeRequest().headers["Authorization"])

            val prepared = client.preparePaymentRequest("req_99", wallet)
            val prepareReq = server.takeRequest()
            assertTrue(prepareReq.body!!.utf8().contains("\"walletAddress\":\"${wallet.value}\""))
            assertEquals(8453L, prepared.chainId)

            val portfolio = client.fetchPortfolio(listOf(wallet))
            assertEquals(8453, portfolio.chainId)
            assertEquals(BaseUSDC(145_250_000L), portfolio.wallets.first().usdc)
        } finally {
            server.close()
        }
    }

    @Test
    fun `executes Venice 2-step x402 Base USDC EIP-3009 top-up and streams reasoning + SIWX chat`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val signerAddress = EvmAddress.require("0x1111111111111111111111111111111111111111")
            val payTo = "0x9999999999999999999999999999999999999999"

            // 1. 402 terms response
            server.enqueue(
                MockResponse.Builder()
                    .code(402)
                    .body(
                        """
                        {
                          "accepts": [
                            {
                              "scheme": "exact",
                              "network": "eip155:8453",
                              "asset": "${BaseChain.USDC_CONTRACT}",
                              "amount": "1000000",
                              "payTo": "$payTo",
                              "maxTimeoutSeconds": 300,
                              "extra": {"name": "USD Coin", "version": "2"}
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                    .build()
            )
            // 2. 200 x402 top-up credit receipt
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body("""{"data":{"amountCredited":5.0,"newBalance":14.42}}""")
                    .build()
            )
            // 3. SSE chat stream with reasoning_content + usage + cost
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .body(
                        """
                        data: {"choices":[{"delta":{"reasoning_content":"Checking Base math..."}}]}

                        data: {"choices":[{"delta":{"content":"Hello Regents!"}}]}

                        data: {"choices":[],"usage":{"prompt_tokens":18,"completion_tokens":4},"cost":{"usd":0.0004}}

                        data: [DONE]

                        """.trimIndent()
                    )
                    .build()
            )

            var signedTypedData = ""
            var signedPersonalMsg = ""
            val signer = VeniceWalletSigner(
                address = signerAddress,
                signPersonalMessage = { msg ->
                    signedPersonalMsg = msg
                    "0x" + "11".repeat(65)
                },
                signTypedData = { typed ->
                    signedTypedData = typed
                    "0x" + "22".repeat(65)
                },
            )

            val client = VenicePrivateClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
                nowProvider = { Instant.parse("2026-12-07T01:00:00Z") },
                randomBytesProvider = { n -> ByteArray(n) { 0xab.toByte() } },
            )

            val terms = client.fetchTopUpTerms()
            assertEquals(BaseUSDC.ONE_DOLLAR, terms.minimumAmount)
            assertTrue(terms.payTo.equalsIgnoreCase(payTo))
            server.takeRequest()

            val receipt = client.topUpWithBaseUsdc(BaseUSDC(5_000_000L), terms, signer)
            assertEquals(5.0, receipt.creditedUsd, 0.001)
            assertEquals(14.42, receipt.newBalanceUsd, 0.001)
            assertTrue(signedTypedData.contains("\"primaryType\":\"TransferWithAuthorization\""))
            assertTrue(signedTypedData.contains("\"verifyingContract\":\"${BaseChain.USDC_CONTRACT}\""))

            val topUpReq = server.takeRequest()
            val headerDecoded = String(Base64.getDecoder().decode(topUpReq.headers["payment-signature"]!!))
            assertTrue(headerDecoded.contains("\"x402Version\":2"))
            assertTrue(headerDecoded.contains("\"value\":\"5000000\""))

            var requestSentConfirmed = false
            val chunks = client.streamChat(
                auth = VeniceAuth.Wallet(signer),
                modelId = "deepseek-r1-671b",
                messages = listOf(OpenAiChatMessage("user", "Hi")),
                parameters = InferenceParameters.CREATIVE,
                onRequestSent = { requestSentConfirmed = true },
            ).toList()

            assertTrue(requestSentConfirmed)
            assertTrue(signedPersonalMsg.contains("Sign in to Venice AI"))
            assertEquals("Checking Base math...", chunks.joinToString("") { it.reasoningDelta })
            assertEquals("Hello Regents!", chunks.joinToString("") { it.deltaText })
            assertEquals(0.0004, chunks.last().costUsd!!, 0.00001)

            val chatReq = server.takeRequest()
            assertTrue(chatReq.headers["sign-in-with-x"]!!.isNotBlank())
            assertTrue(chatReq.body!!.utf8().contains("\"include_venice_system_prompt\":false"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `decodes live SIWA pairing code omitting name and kind plus paired-createdAt agent contract`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            // 1. Live POST /mobile/agents/pairing-codes omits name and kind
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body("""{"code":"ABCD-EFGH","expiresAt":"2026-12-08T18:10:00.000Z"}""")
                    .build(),
            )
            // 2. Live GET /mobile/agents returns paired (Bool) + createdAt
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "agents": [
                            {
                              "id": "ag_live_1",
                              "name": "Contessa Android",
                              "kind": "other",
                              "walletAddress": "0x1111111111111111111111111111111111111111",
                              "paired": true,
                              "createdAt": "2026-12-08T18:05:00.000Z",
                              "usdcBalance": "42.50"
                            },
                            {
                              "id": "ag_live_2",
                              "name": "Watch Wallet",
                              "kind": "muse",
                              "walletAddress": "0x2222222222222222222222222222222222222222",
                              "paired": false,
                              "createdAt": "2026-12-08T18:06:00.000Z",
                              "usdcBalance": null
                            }
                          ],
                          "balancesAvailable": true
                        }
                        """.trimIndent(),
                    )
                    .build(),
            )
            // 3. Live POST /mobile/agents/pairing-codes/{code}/confirm returns paired + createdAt
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "agent": {
                            "id": "ag_live_3",
                            "name": "Hermes CLI",
                            "kind": "hermes",
                            "walletAddress": "0x3333333333333333333333333333333333333333",
                            "paired": true,
                            "createdAt": "2026-12-08T18:07:00.000Z"
                          }
                        }
                        """.trimIndent(),
                    )
                    .build(),
            )

            val client = RegentsApiClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
                accessTokenProvider = { "privy_token" },
            )

            val issued = client.createPairingCode(name = "Contessa Android", kind = AgentKind.OTHER)
            assertEquals("ABCD-EFGH", issued.code)
            assertEquals("2026-12-08T18:10:00.000Z", issued.expiresAt)
            assertEquals("", issued.name)

            val list = client.listAgents()
            assertTrue(list.balancesAvailable)
            assertEquals(2, list.agents.size)
            assertTrue(list.agents[0].isPaired)
            assertEquals("Paired", list.agents[0].effectiveTrustLabel)
            assertEquals("2026-12-08T18:05:00.000Z", list.agents[0].effectiveAddedAt)
            assertEquals(BaseUSDC(42_500_000L), list.agents[0].balanceUsdc)
            assertFalse(list.agents[1].isPaired)
            assertEquals("Address only", list.agents[1].effectiveTrustLabel)
            assertNull(list.agents[1].balanceUsdc)

            val confirmed = client.confirmPairing("ABCD-EFGH")
            assertEquals("ag_live_3", confirmed.id)
            assertTrue(confirmed.isPaired)
            assertEquals(AgentKind.HERMES, confirmed.agentKind)

            // Round-trip serialization preserves paired + createdAt/addedAt semantics
            val encoded = RegentsJson.default.encodeToString(list.agents[0])
            val decoded = RegentsJson.default.decodeFromString<AgentRecord>(encoded)
            assertEquals(list.agents[0], decoded)
            assertTrue(decoded.isPaired)
        } finally {
            server.close()
        }
    }
}
