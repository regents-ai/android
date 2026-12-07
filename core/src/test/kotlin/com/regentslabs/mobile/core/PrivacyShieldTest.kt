package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.security.CloakRedactionGuard
import com.regentslabs.mobile.core.security.PrivacyShieldPolicy
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.SecretTripwire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyShieldTest {

    @Test
    fun `detects all 9 secret tripwire classes`() {
        val pemSample = listOf("-----BEGIN ", "EC PRIVATE KEY-----\nabc").joinToString("")
        val anthropicSample = "key is " + listOf("sk-", "ant-", "api03-abcdefghijklmnopqrstuvwxyz1234").joinToString("")
        val stripeSample = "stripe: " + listOf("sk_", "live_", "51AbCdEfGhIjKlMnOpQrStUvWx").joinToString("")
        val openaiSample = "openai " + listOf("sk-", "proj", "1234567890abcdefghijklmnop").joinToString("")
        val githubSample = "token " + listOf("ghp_", "1234567890", "abcdefghij1234567890").joinToString("")
        val awsSample = "aws " + listOf("AKIA", "IOSFODNN7EXAMPLE").joinToString("")

        val samples = listOf(
            pemSample to SecretTripwire.SecretRule.PEM_PRIVATE_KEY.id,
            anthropicSample to SecretTripwire.SecretRule.ANTHROPIC_KEY.id,
            stripeSample to SecretTripwire.SecretRule.STRIPE_LIVE_KEY.id,
            openaiSample to SecretTripwire.SecretRule.OPENAI_KEY.id,
            githubSample to SecretTripwire.SecretRule.GITHUB_TOKEN.id,
            awsSample to SecretTripwire.SecretRule.AWS_ACCESS_KEY.id,
            "private_key=0x${"ab".repeat(32)}" to SecretTripwire.SecretRule.HEX_PRIVATE_KEY.id,
            "seed phrase: abandon ability able about above absent absorb abstract absurd abuse access accident" to
                SecretTripwire.SecretRule.SEED_PHRASE.id,
            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc123def456ghi789" to
                SecretTripwire.SecretRule.JWT_BEARER.id,
        )

        for ((sample, expectedRule) in samples) {
            val hits = SecretTripwire.scan(sample)
            assertTrue("Expected $expectedRule for $sample", hits.any { it.ruleId == expectedRule })
        }
        assertTrue(SecretTripwire.scan("Please check my Base USDC balance for lunch.").isEmpty())
    }

    @Test
    fun `applies reversible redaction in canonical order and preserves loopback IPs`() {
        val map = RedactionMap()
        val input = "Email alice@regents.sh about 0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913 " +
            "and vitalik.eth from 192.168.1.44 (not 127.0.0.1 or 0.0.0.0) for Project Falcon Labs and Project Falcon."
        val result = map.redact(
            text = input,
            customEntities = listOf("Project Falcon", "Project Falcon Labs"),
        )

        assertTrue(result.redactedText.contains("[EMAIL_1]"))
        assertTrue(result.redactedText.contains("[ETH_1]"))
        assertTrue(result.redactedText.contains("[ENS_1]"))
        assertTrue(result.redactedText.contains("[IP_1]"))
        assertTrue(result.redactedText.contains("127.0.0.1"))
        assertTrue(result.redactedText.contains("0.0.0.0"))
        assertTrue(result.redactedText.contains("[ENTITY_1]"))
        assertTrue(result.redactedText.contains("[ENTITY_2]"))
        assertEquals(6, result.redactionCount)

        val assistantReply = "Confirmed transfer for [EMAIL_1] ([ENS_1]) at [ETH_1] from [IP_1] under [ENTITY_1] / [ENTITY_2]."
        val restored = map.restore(assistantReply)
        assertTrue(restored.contains("alice@regents.sh"))
        assertTrue(restored.contains("vitalik.eth"))
        assertTrue(restored.contains("0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913"))
        assertTrue(restored.contains("192.168.1.44"))
        assertTrue(restored.contains("Project Falcon Labs"))
        assertTrue(restored.contains("Project Falcon"))
    }

    @Test
    fun `blocks cloud prompts containing secrets unless explicitly overridden`() {
        val map = RedactionMap()
        val syntheticAws = "My key is " + listOf("AKIA", "IOSFODNN7EXAMPLE").joinToString("")
        val blocked = PrivacyShieldPolicy.prepareOutbound(
            rawText = syntheticAws,
            redactionMap = map,
            isCloudRoute = true,
            privacyShieldEnabled = true,
            allowTripwireOverride = false,
        )
        assertTrue(blocked is PrivacyShieldPolicy.OutboundDecision.BlockedByTripwire)

        val localAllowed = PrivacyShieldPolicy.prepareOutbound(
            rawText = syntheticAws,
            redactionMap = map,
            isCloudRoute = false,
            privacyShieldEnabled = true,
        )
        assertTrue(localAllowed is PrivacyShieldPolicy.OutboundDecision.Ready)
    }

    @Test
    fun `cloak redaction guard flags host paths and secrets`() {
        assertFalse(CloakRedactionGuard.isClean("Exported from /Users/sean/Documents/secret.txt"))
        assertFalse(CloakRedactionGuard.isClean("C:\\Users\\alice\\AppData\\Local\\cloak"))
        assertFalse(CloakRedactionGuard.isClean("file:///home/dev/vault"))
        assertTrue(CloakRedactionGuard.isClean("MacBook Pro — Cloak Vault v2"))
    }
}
