package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.network.RegentsApiClient
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.MessageDigest

class TechtreeUpliftOrderTest {

    @Test
    fun `lists Base x402 and Tempo MPP orders with Privy auth and downloads SHA-256 verified tar gz`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val payload = "android-verified-base-x402-skill-package".toByteArray()
            val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
            val orderId = "55555555-5555-4555-8555-555555555555"

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(
                        """
                        {
                          "orders": [
                            {
                              "id": "$orderId",
                              "title": "Base x402 Skill Uplift",
                              "lane": "skills",
                              "offer": "skills-pilot-x402-v1",
                              "state": "delivered",
                              "active": false,
                              "payment_rail": "base_x402",
                              "payer_wallet": "0x1111111111111111111111111111111111111111",
                              "preferred_model": "gemini-4-neon",
                              "stage": "Delivered",
                              "progress_percent": 100,
                              "verdict": "improved",
                              "package_ready": true,
                              "package_filename": "base-x402-skill.tar.gz",
                              "package_sha256": "$sha"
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
                    .addHeader("Content-Type", "application/gzip")
                    .addHeader("X-Package-SHA256", sha)
                    .addHeader("Content-Disposition", "attachment; filename=\"base-x402-skill.tar.gz\"")
                    .body(okio.Buffer().write(payload))
                    .build(),
            )

            val baseUrl = server.url("").toString().trimEnd('/')
            val api = RegentsApiClient(
                baseUrl = baseUrl,
                writingOrderBaseUrl = baseUrl,
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true, followRedirects = false),
                accessTokenProvider = { "privy-access-tok" },
                idTokenProvider = { "privy-id-tok" },
            )

            val orders = api.listTechtreeUpliftOrders()
            assertEquals(1, orders.size)
            assertEquals("Base x402", orders[0].paymentRailLabel)
            assertTrue(orders[0].packageReady)

            val listReq = server.takeRequest()
            assertEquals("/api/v1/account/techtree/orders", listReq.target)
            assertEquals("Bearer privy-access-tok", listReq.headers["Authorization"])
            assertEquals("privy-id-tok", listReq.headers["Privy-Id-Token"])

            val downloaded = api.downloadTechtreeOrderPackage(
                orderId = orders[0].id,
                expectedSha256 = orders[0].packageSha256,
                preferredFilename = orders[0].packageFilename,
            )
            assertEquals(sha, downloaded.sha256)
            assertEquals("base-x402-skill.tar.gz", downloaded.filename)
            assertArrayEquals(payload, downloaded.bytes)

            val dlReq = server.takeRequest()
            assertEquals("/api/v1/account/techtree/orders/$orderId/package", dlReq.target)
            assertEquals("Bearer privy-access-tok", dlReq.headers["Authorization"])
            assertEquals("privy-id-tok", dlReq.headers["Privy-Id-Token"])
        } finally {
            server.close()
        }
    }

    @Test
    fun `rejects tampered X-Package-SHA256 and path-traversal order ids`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-Package-SHA256", "0".repeat(64))
                    .body("corrupted-bytes")
                    .build(),
            )
            val baseUrl = server.url("").toString().trimEnd('/')
            val api = RegentsApiClient(
                baseUrl = baseUrl,
                writingOrderBaseUrl = baseUrl,
                client = RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true, followRedirects = false),
                accessTokenProvider = { "privy-access-tok" },
                idTokenProvider = { "privy-id-tok" },
            )

            try {
                api.downloadTechtreeOrderPackage("66666666-6666-4666-8666-666666666666")
                fail("Expected SHA-256 mismatch error")
            } catch (err: RegentsApiException) {
                assertEquals(502, err.statusCode)
            }

            try {
                api.downloadTechtreeOrderPackage("../etc/passwd")
                fail("Expected invalid order id error")
            } catch (err: RegentsApiException) {
                assertEquals(400, err.statusCode)
            }
        } finally {
            server.close()
        }
    }
}
