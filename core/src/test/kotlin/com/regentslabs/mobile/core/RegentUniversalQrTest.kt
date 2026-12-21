package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.security.LanHostValidator
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegentUniversalQrTest {

    @Test
    fun `parses Regents web sign-in and Desktop Cloak link QR payloads`() {
        val webAuth = RegentUniversalQR.parse("https://regents.sh/qr-auth?challengeId=chl_abc123")
        assertTrue(webAuth is RegentUniversalQR.Payload.RegentsAuth)
        assertEquals("chl_abc123", (webAuth as RegentUniversalQR.Payload.RegentsAuth).challengeId)
        assertFalse(webAuth.isCloakDeviceLink)

        // Desktop Cloak uses `/link?id=...`
        val cloakLink = RegentUniversalQR.parse("https://regents.sh/link?id=clk_998877")
        assertTrue(cloakLink is RegentUniversalQR.Payload.RegentsAuth)
        val linkPayload = cloakLink as RegentUniversalQR.Payload.RegentsAuth
        assertEquals("clk_998877", linkPayload.challengeId)
        assertTrue(linkPayload.isCloakDeviceLink)
    }

    @Test
    fun `parses Cloak LAN and Tailscale pairing and blocks public HTTP endpoints`() {
        val v2Url = RegentUniversalQR.parse(
            "regentsmobile://cloak-pair?v=2&invite=INV_9988&lan=http%3A%2F%2F192.168.1.24%3A17654&server=https%3A%2F%2Fmac.tail9a.ts.net&name=Sean%20Mac&fp=a1b2c3d4e5f60718"
        )
        assertTrue(v2Url is RegentUniversalQR.Payload.CloakPairing)
        val pairing = v2Url as RegentUniversalQR.Payload.CloakPairing
        assertEquals("INV_9988", pairing.pairingCode)
        assertEquals("http://192.168.1.24:17654", pairing.endpointUrl)
        assertEquals("https://mac.tail9a.ts.net", pairing.tailscaleUrl)
        assertEquals("Sean Mac", pairing.deviceName)
        assertEquals("a1b2c3d4e5f60718", pairing.fingerprint)

        val rejectedPublic = RegentUniversalQR.parse(
            "cloak://pair?code=PAIR9988&endpoint=http://evil.example.com:17654"
        )
        assertTrue(rejectedPublic is RegentUniversalQR.Payload.Unsupported)
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("http://8.8.8.8:17654"))
        // Build 22 parity: CGNAT 100.64.0.0/10 is blocked from cleartext HTTP; Tailscale must use HTTPS *.ts.net
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("http://100.88.12.5:17654"))
        assertTrue(LanHostValidator.isAllowedCloakEndpoint("https://studio.tail1234.ts.net"))
    }

    @Test
    fun `parses SIWA agent pairing in all supported formats`() {
        val bare = RegentUniversalQR.parse("ab12-cd34")
        assertEquals("AB12-CD34", (bare as RegentUniversalQR.Payload.AgentPairing).code)

        val scheme = RegentUniversalQR.parse("siwa:XY78-PQ90?label=Research%20Bot")
        val schemePayload = scheme as RegentUniversalQR.Payload.AgentPairing
        assertEquals("XY78-PQ90", schemePayload.code)
        assertEquals("Research Bot", schemePayload.label)

        val web = RegentUniversalQR.parse("https://regents.sh/mobile/pair-agent?code=MN12-KL34")
        assertEquals("MN12-KL34", (web as RegentUniversalQR.Payload.AgentPairing).code)
    }

    @Test
    fun `parses Base USDC payments including EIP-681 scientific notation`() {
        val recipient = "0x2222222222222222222222222222222222222222"
        val eip681 = RegentUniversalQR.parse(
            "ethereum:pay-${BaseChain.USDC_CONTRACT}@8453/transfer?address=$recipient&uint256=1.5e6&memo=Coffee"
        )
        assertTrue(eip681 is RegentUniversalQR.Payload.BasePayment)
        val payment = eip681 as RegentUniversalQR.Payload.BasePayment
        assertTrue(payment.recipient.equalsIgnoreCase(recipient))
        assertEquals(BaseUSDC(1_500_000L), payment.amount)
        assertEquals("Coffee", payment.memo)

        // Wrong chainId must be rejected
        val wrongChain = RegentUniversalQR.parse(
            "ethereum:${BaseChain.USDC_CONTRACT}@1/transfer?address=$recipient&uint256=1000000"
        )
        assertTrue(wrongChain is RegentUniversalQR.Payload.Unsupported)

        // Bare 0x address
        val bare = RegentUniversalQR.parse(recipient)
        assertTrue(bare is RegentUniversalQR.Payload.BasePayment)
        assertTrue((bare as RegentUniversalQR.Payload.BasePayment).recipient.equalsIgnoreCase(recipient))
    }
}
