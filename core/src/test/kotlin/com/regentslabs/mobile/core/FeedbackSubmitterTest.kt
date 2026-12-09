package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.RegentHelpTopic
import com.regentslabs.mobile.core.network.FeedbackKind
import com.regentslabs.mobile.core.network.FeedbackSubmissionRequest
import com.regentslabs.mobile.core.network.FeedbackSubmitException
import com.regentslabs.mobile.core.network.FeedbackSubmitter
import com.regentslabs.mobile.core.network.PreparedFeedbackImage
import com.regentslabs.mobile.core.security.SecretTripwire
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FeedbackSubmitterTest {

    private val minimalPng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    @Test
    fun `submit sends expected multipart payload and parses Sentinel receipt`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse.Builder()
                .code(201)
                .addHeader("Content-Type", "application/json")
                .body(
                    """
                    {
                      "ok": true,
                      "id": "fb_android_1234",
                      "risk_level": "low",
                      "attachment_count": 1,
                      "secrets_redacted": false,
                      "message": "Stored for owner review."
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        server.start()
        try {
            val submitter = FeedbackSubmitter(
                endpointUrl = server.url("/api/feedback").toString(),
                userAgentRelease = "Android 15",
                httpClient = OkHttpClient.Builder().followRedirects(false).build(),
            )
            val receipt = submitter.submit(
                submission = FeedbackSubmissionRequest(
                    kind = FeedbackKind.BUG_REPORT,
                    message = "Model picker pill slightly clipped on compact width.",
                    appVersion = "3.0.0-beta.2",
                    activeView = RegentHelpTopic.CHAT.activeViewTag,
                    attachments = listOf(
                        PreparedFeedbackImage(
                            filename = "../my screen.png",
                            contentType = "image/png",
                            bytes = minimalPng,
                            isCurrentScreen = true,
                        ),
                    ),
                ),
                connectionsPolicy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
            )

            assertTrue(receipt.ok)
            assertEquals("fb_android_1234", receipt.id)
            assertEquals(1, receipt.attachmentCount)

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("/api/feedback", recorded.target)
            assertTrue(recorded.headers["Content-Type"]!!.startsWith("multipart/form-data"))
            val body = recorded.body?.utf8().orEmpty()
            assertTrue(body.contains("name=\"kind\"\r\n\r\nbug_report"))
            assertTrue(body.contains("name=\"platform\"\r\n\r\nandroid"))
            assertTrue(body.contains("name=\"app_version\"\r\n\r\n3.0.0-beta.2"))
            assertTrue(body.contains("name=\"active_view\"\r\n\r\nAndroid · Chat"))
            assertTrue(body.contains("\"is_current_screen\":true"))
            assertTrue(body.contains("name=\"images[]\"; filename=\"my_screen.png\""))
            assertTrue(body.contains("Content-Type: image/png"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `local only policy hard-blocks submission before network`() = runTest {
        val submitter = FeedbackSubmitter(endpointUrl = "https://sentinel.regents.sh/api/feedback")
        try {
            submitter.submit(
                submission = FeedbackSubmissionRequest(
                    kind = FeedbackKind.FEEDBACK,
                    message = "Offline feedback test",
                    appVersion = "3.0.0-beta.2",
                ),
                connectionsPolicy = AllowedConnectionsPolicy.LOCAL_ONLY,
            )
            fail("Expected BlockedByLocalOnly")
        } catch (_: FeedbackSubmitException.BlockedByLocalOnly) {
            // expected
        }
    }

    @Test
    fun `secret tripwire blocks leaked keys and scrub makes text safe to send`() {
        val submitter = FeedbackSubmitter(endpointUrl = "https://sentinel.regents.sh/api/feedback")
        val raw = "Bug with my key sk-ant-api03-abcdefghijklmnopqrstuvwxyz123456 on Chat"
        try {
            submitter.buildRequest(
                submission = FeedbackSubmissionRequest(
                    kind = FeedbackKind.BUG_REPORT,
                    message = raw,
                    appVersion = "3.0.0-beta.2",
                ),
                connectionsPolicy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
            )
            fail("Expected SecretsDetected")
        } catch (e: FeedbackSubmitException.SecretsDetected) {
            assertTrue(e.secretKinds.contains("Anthropic API key"))
        }

        val scrubbed = SecretTripwire.scrub(raw)
        assertEquals(1, scrubbed.scrubbedCount)
        assertFalse(SecretTripwire.hasSecrets(scrubbed.scrubbedText))
        assertTrue(scrubbed.scrubbedText.contains("[REDACTED_ANTHROPIC_KEY]"))

        val req = submitter.buildRequest(
            submission = FeedbackSubmissionRequest(
                kind = FeedbackKind.BUG_REPORT,
                message = scrubbed.scrubbedText,
                appVersion = "3.0.0-beta.2",
            ),
            connectionsPolicy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
        )
        assertEquals("POST", req.method)
    }

    @Test
    fun `rejects empty submissions, invalid image magic bytes, and oversized attachment counts`() {
        val submitter = FeedbackSubmitter(endpointUrl = "https://sentinel.regents.sh/api/feedback")

        try {
            submitter.buildRequest(
                FeedbackSubmissionRequest(FeedbackKind.FEEDBACK, "   ", "3.0.0-beta.2"),
                AllowedConnectionsPolicy.CLOUD_ALLOWED,
            )
            fail("Expected EmptySubmission")
        } catch (_: FeedbackSubmitException.EmptySubmission) {
            // expected
        }

        try {
            submitter.buildRequest(
                FeedbackSubmissionRequest(
                    kind = FeedbackKind.SCREENSHOT,
                    message = "",
                    appVersion = "3.0.0-beta.2",
                    attachments = listOf(
                        PreparedFeedbackImage("evil.png", "image/png", "<html>not png</html>".toByteArray()),
                    ),
                ),
                AllowedConnectionsPolicy.CLOUD_ALLOWED,
            )
            fail("Expected InvalidImage")
        } catch (_: FeedbackSubmitException.InvalidImage) {
            // expected
        }

        try {
            val five = List(5) { idx ->
                PreparedFeedbackImage("s$idx.png", "image/png", minimalPng)
            }
            submitter.buildRequest(
                FeedbackSubmissionRequest(FeedbackKind.FEEDBACK, "5 shots", "3.0.0-beta.2", attachments = five),
                AllowedConnectionsPolicy.CLOUD_ALLOWED,
            )
            fail("Expected TooManyImages")
        } catch (e: FeedbackSubmitException.TooManyImages) {
            assertEquals(4, e.maxImages)
        }
    }

    @Test
    fun `parses 429 rate limit Retry-After and 422 server error envelope`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "45").build())
        server.enqueue(
            MockResponse.Builder()
                .code(422)
                .body("""{"error":{"message":"Image failed sanitization."}}""")
                .build(),
        )
        server.start()
        try {
            val submitter = FeedbackSubmitter(
                endpointUrl = server.url("/api/feedback").toString(),
                httpClient = OkHttpClient(),
            )
            val req = FeedbackSubmissionRequest(FeedbackKind.FEEDBACK, "Hello", "3.0.0-beta.2")

            try {
                submitter.submit(req, AllowedConnectionsPolicy.CLOUD_ALLOWED)
                fail("Expected RateLimited")
            } catch (e: FeedbackSubmitException.RateLimited) {
                assertEquals(45, e.retryAfterSeconds)
            }

            try {
                submitter.submit(req, AllowedConnectionsPolicy.CLOUD_ALLOWED)
                fail("Expected ServerRejected")
            } catch (e: FeedbackSubmitException.ServerRejected) {
                assertEquals(422, e.statusCode)
                assertEquals("Image failed sanitization.", e.detail)
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun `all 19 screen and sheet help topics have complete contextual content within Sentinel limits`() {
        assertEquals(19, RegentHelpTopic.entries.size)
        for (topic in RegentHelpTopic.entries) {
            assertTrue(topic.screenTitle.isNotBlank())
            assertTrue(topic.activeViewTag.length <= FeedbackSubmitter.MAX_ACTIVE_VIEW_CHARACTERS)
            assertTrue(topic.summary.isNotBlank())
            assertTrue(topic.privacyNote.isNotBlank())
            assertTrue(topic.offlineNote.isNotBlank())
            assertTrue("Expected >= 2 help tips for ${topic.name}", topic.tips.size >= 2)
        }
    }
}
