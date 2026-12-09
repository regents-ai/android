package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.MachineDirectoryPolicy
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.RegentsLinkedWallet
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

    @Test
    fun `reconciles Android Privy EOA with iOS CDP Smart Account and Web wallets without clobbering`() = runTest {
        val androidEoa = EvmAddress.require("0xAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
        val iosSmartAcct = EvmAddress.require("0xBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB")
        val webWallet = EvmAddress.require("0xCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC")

        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "account": {
                            "handle": "@sean",
                            "displayName": "Sean",
                            "privyUserId": "did:privy:user123",
                            "primarySmartAccount": "${iosSmartAcct.value}",
                            "linkedWallets": [
                              {"address": "${iosSmartAcct.value}", "label": "Primary Smart Account", "kind": "smart_account", "chainId": 8453, "isPrimary": true},
                              {"address": "${webWallet.value}", "label": "Web Wallet", "kind": "external", "chainId": 8453, "isPrimary": false}
                            ],
                            "pairedDevices": [],
                            "source": "regents_bridge"
                          }
                        }
                        """.trimIndent(),
                    )
                    .build(),
            )

            val client = RegentsApiClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true),
                accessTokenProvider = { "privy_access_token" },
                idTokenProvider = { "privy_id_token" },
            )

            client.registerMobileWallet(
                address = androidEoa,
                kind = "embedded",
                label = "Android Embedded Wallet",
                platform = "android",
            )
            val regReq = server.takeRequest()
            assertEquals("/mobile/account/wallet", regReq.target)
            assertEquals("privy_id_token", regReq.headers["Privy-Id-Token"])
            assertTrue(regReq.body!!.utf8().contains("\"kind\":\"embedded\""))

            val serverSummary = client.fetchAccountSummary(walletAddress = androidEoa, walletKind = "embedded")
            val acctReq = server.takeRequest()
            assertTrue(acctReq.target.contains("walletAddress=${androidEoa.value}"))
            assertTrue(acctReq.target.contains("walletKind=embedded"))
            assertEquals(androidEoa.value, acctReq.headers["x-smart-account-address"])
            assertEquals("privy_id_token", acctReq.headers["Privy-Id-Token"])

            val localFallback = RegentsAccountSummary(
                handle = "sean",
                privyUserId = "did:privy:user123",
                email = "sean@regents.sh",
                primarySmartAccount = androidEoa.value,
                activeSignerAddress = androidEoa.value,
                linkedWallets = listOf(
                    RegentsLinkedWallet(androidEoa.value, "Android Embedded Wallet", "embedded", 8453, true, "android")
                ),
            )
            val reconciled = serverSummary.reconcileWithAndroidSigner(
                androidEmbeddedAddress = androidEoa.value,
                localFallback = localFallback,
            )

            // Android's Privy EOA stays active signing wallet; iOS CDP Smart Account stays primarySmartAccount
            assertEquals(androidEoa.value, reconciled.activeSignerAddress)
            assertEquals(androidEoa.value, reconciled.resolvedSigningAddress)
            assertEquals(iosSmartAcct.value, reconciled.primarySmartAccount)
            assertEquals("sean@regents.sh", reconciled.email)
            assertEquals(3, reconciled.linkedWallets.size)

            val iosEntry = reconciled.linkedWallets.first { it.isSameAddress(iosSmartAcct.value) }
            val androidEntry = reconciled.linkedWallets.first { it.isSameAddress(androidEoa.value) }
            val webEntry = reconciled.linkedWallets.first { it.isSameAddress(webWallet.value) }
            assertEquals("iOS Smart Account (CDP)", iosEntry.label)
            assertTrue(iosEntry.isPrimary)
            assertEquals("Android Embedded Wallet", androidEntry.label)
            assertEquals("embedded", androidEntry.kind)
            assertFalse(androidEntry.isPrimary)
            assertEquals("Web Wallet", webEntry.label)
        } finally {
            server.close()
        }
    }

    @Test
    fun `decodes mobile directory and unified inbox and enforces never-wake background poll policy`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "privyUserId": "did:privy:user123",
                          "desktopActiveAtKeyboard": true,
                          "cloakDesktops": [
                            {
                              "deviceId": "dev_mac_1",
                              "platform": "macos",
                              "label": "Mac Studio",
                              "tailscaleOrigin": "https://mac.tail9a.ts.net",
                              "fingerprint": "a1b2c3d4e5f60718",
                              "lastSeenAtUnix": 1765290000,
                              "activeAtKeyboard": true
                            }
                          ],
                          "cloudSprites": [
                            {
                              "id": 42,
                              "spriteName": "hermes-cloud-1",
                              "url": "https://hermes-cloud-1.sprites.dev",
                              "status": "stopped",
                              "observedAt": "2026-12-09T14:00:00Z",
                              "wakeOnOpenOnly": true
                            }
                          ],
                          "siwaAgents": [
                            {
                              "id": 7,
                              "name": "Hermes",
                              "harness": "hermes",
                              "wallet": "0x1111111111111111111111111111111111111111"
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "passToken": "pass_hmac_token_abc",
                          "machineId": "42",
                          "targetKind": "cloud_sprite",
                          "endpointUrl": "https://hermes-cloud-1.sprites.dev",
                          "status": "running",
                          "expiresAtUnix": 1765290300,
                          "ttlSeconds": 300
                        }
                        """.trimIndent(),
                    )
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "desktopActiveAtKeyboard": true,
                          "items": [
                            {
                              "id": "inbox-1",
                              "kind": "cloak_approval",
                              "approvalKind": "secret_tripwire",
                              "machineId": "dev_mac_1",
                              "machineName": "Mac Studio",
                              "title": "Secret Tripwire Override",
                              "summary": "Outbound prompt contained API key",
                              "status": "pending",
                              "pushSuppressedReason": "desktop_keyboard_active",
                              "createdAt": "2026-12-09T14:00:00Z"
                            },
                            {
                              "id": "inbox-2",
                              "kind": "keyfleet_routine",
                              "machineName": "Keyfleet",
                              "title": "Daily Research Digest Ready",
                              "summary": "3 updates summarized in Room #research",
                              "status": "pending",
                              "createdAt": "2026-12-09T14:01:00Z"
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "item": {
                            "id": "inbox-2",
                            "kind": "keyfleet_routine",
                            "title": "Daily Research Digest Ready",
                            "summary": "3 updates summarized in Room #research",
                            "status": "acknowledged",
                            "createdAt": "2026-12-09T14:01:00Z"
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
                idTokenProvider = { "privy_id_token" },
            )

            val dir = client.fetchMachineDirectory()
            assertTrue(dir.desktopActiveAtKeyboard)
            assertEquals(1, dir.cloakDesktops.size)
            assertEquals("Mac Studio", dir.cloakDesktops[0].label)
            assertEquals(1, dir.cloudSprites.size)
            assertEquals("42", dir.cloudSprites[0].id)
            assertFalse(dir.cloudSprites[0].isRunning)
            assertEquals("7", dir.siwaAgents[0].id)
            val dirReq = server.takeRequest()
            assertEquals("/mobile/directory", dirReq.target)
            assertEquals("privy_id_token", dirReq.headers["Privy-Id-Token"])

            // Strict never-wake policy: backgroundPoll = true MUST be refused for sleeping sprite (0 HTTP calls)
            assertFalse(MachineDirectoryPolicy.canRequestPass("cloud_sprite", "stopped", backgroundPoll = true))
            assertTrue(MachineDirectoryPolicy.canRequestPass("cloud_sprite", "running", backgroundPoll = true))
            assertTrue(MachineDirectoryPolicy.canRequestPass("cloud_sprite", "stopped", backgroundPoll = false))

            var blockedWake = false
            try {
                client.mintMachinePass(
                    machineId = "42",
                    targetKind = MachineDirectoryPolicy.TARGET_CLOUD_SPRITE,
                    backgroundPoll = true,
                    knownStatus = "stopped",
                )
            } catch (_: IllegalStateException) {
                blockedWake = true
            }
            assertTrue(blockedWake)

            // Explicit user tap (backgroundPoll = false) issues the pass cleanly
            val pass = client.mintMachinePass(
                machineId = "42",
                targetKind = MachineDirectoryPolicy.TARGET_CLOUD_SPRITE,
                backgroundPoll = false,
                knownStatus = "stopped",
            )
            assertEquals("pass_hmac_token_abc", pass.passToken)
            assertEquals(300, pass.ttlSeconds)
            val passReq = server.takeRequest()
            assertEquals("/mobile/directory/machines/42/pass", passReq.target)
            assertTrue(passReq.body!!.utf8().contains("\"backgroundPoll\":false"))

            val inbox = client.fetchUnifiedInbox()
            assertTrue(inbox.desktopActiveAtKeyboard)
            assertEquals(2, inbox.items.size)
            assertTrue(inbox.items[0].isCloakApproval)
            assertEquals("desktop_keyboard_active", inbox.items[0].pushSuppressedReason)
            assertTrue(inbox.items[1].isKeyfleetRoutine)
            assertTrue(inbox.items[1].isRoutine)
            server.takeRequest()

            val acked = client.ackInboxItem("inbox-2", "acknowledged")
            assertEquals("acknowledged", acked.status)
            assertFalse(acked.isPending())
            val ackReq = server.takeRequest()
            assertEquals("/mobile/inbox/inbox-2/ack", ackReq.target)
            assertTrue(ackReq.body!!.utf8().contains("\"status\":\"acknowledged\""))
        } finally {
            server.close()
        }
    }
}
