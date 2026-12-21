package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.RegentFundingWaterfallPolicy
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.SpendPolicyDecision
import com.regentslabs.mobile.core.security.LanHostValidator
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.qr.RegentsAppLink
import com.regentslabs.mobile.core.security.RegentsModelPathGuard
import com.regentslabs.mobile.core.security.SecretTripwire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.nio.file.Files

class AdversarialAuditRegressionTest {

    // --- Overflow & Financial Boundary Guards ---

    @Test
    fun fundingWaterfallNeverOverflowsNearMaxBaseUsdc() {
        val maxPlan = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC.MAX,
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        )
        assertTrue(maxPlan is RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp)
        val onramp = maxPlan as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp
        assertEquals(BaseUSDC.MAX, onramp.shortfall)
        assertEquals(BaseUSDC.MAX, onramp.suggestedTopUpAmount)

        // Exact boundary where legacy `(shortfall + 4_999_999L)` overflowed signed Long to negative:
        val boundaryShortfall = BaseUSDC(Long.MAX_VALUE - 4_999_998L)
        val expectedMaxMultiple = BaseUSDC((Long.MAX_VALUE / 5_000_000L) * 5_000_000L)
        val boundaryPlan = RegentFundingWaterfallPolicy.evaluate(
            required = boundaryShortfall,
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        ) as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp
        assertEquals(expectedMaxMultiple, boundaryPlan.suggestedTopUpAmount)

        // Shortfall strictly above the largest $5 multiple saturates safely to BaseUSDC.MAX
        val aboveMaxMultiple = BaseUSDC(expectedMaxMultiple.microUnits + 1L)
        val saturatedPlan = RegentFundingWaterfallPolicy.evaluate(
            required = aboveMaxMultiple,
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        ) as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp
        assertEquals(BaseUSDC.MAX, saturatedPlan.suggestedTopUpAmount)

        // Exact $5 multiple near Long.MAX_VALUE must remain exact without overflow
        val exactMultiple = BaseUSDC((Long.MAX_VALUE / 5_000_000L) * 5_000_000L)
        val exactPlan = RegentFundingWaterfallPolicy.evaluate(
            required = exactMultiple,
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        ) as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp
        assertEquals(exactMultiple, exactPlan.suggestedTopUpAmount)
    }

    @Test
    fun fundingWaterfallRoundsSmallShortfallsCorrectly() {
        val tiny = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC(1L),
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        ) as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp
        assertEquals(BaseUSDC.TEN_DOLLARS, tiny.suggestedTopUpAmount)

        val justOverTen = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC(10_000_001L),
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        ) as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp
        assertEquals(BaseUSDC(15_000_000L), justOverTen.suggestedTopUpAmount)

        val exactFifteen = RegentFundingWaterfallPolicy.evaluate(
            required = BaseUSDC(15_000_000L),
            smartAccountBalance = BaseUSDC.ZERO,
            connectedVaults = emptyList(),
        ) as RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp
        assertEquals(BaseUSDC(15_000_000L), exactFifteen.suggestedTopUpAmount)
    }

    @Test
    fun baseUsdcSaturatingPlusAccumulatesExtremeBalancesWithoutOverflow() {
        val balances = listOf(BaseUSDC.MAX, BaseUSDC.MAX, BaseUSDC.ONE_DOLLAR, BaseUSDC.MAX)
        val total = balances.fold(BaseUSDC.ZERO) { acc, item -> acc.saturatingPlus(item) }
        assertEquals(BaseUSDC.MAX, total)
    }

    @Test
    fun spendPolicyDailyOverflowAndPauseFailClosed() {
        val paused = RegentSpendPolicy(isPaused = true, dailyAutoApproveLimitMicroUsdc = 100_000_000L)
        val pausedDecision = paused.evaluate(BaseUSDC.ONE_CENT)
        assertEquals(SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.POLICY_PAUSED), pausedDecision)

        val overflowing = RegentSpendPolicy(
            dailyAutoApproveLimitMicroUsdc = Long.MAX_VALUE,
            biometricThresholdMicroUsdc = Long.MAX_VALUE,
            spentTodayMicroUsdc = Long.MAX_VALUE - 500L,
            isPaused = false,
        )
        val overflowDecision = overflowing.evaluate(BaseUSDC(1_000L))
        assertEquals(SpendPolicyDecision.Deny(SpendPolicyDecision.DenialReason.DAILY_OVERFLOW), overflowDecision)
    }

    // --- LAN / Tailscale Host Validator & Deep-Link / QR Anti-Spoofing ---

    @Test
    fun lanHostValidatorBlocksCgnatPublicHostsAndSmugglingAttempts() {
        // Tailscale CGNAT (100.64.0.0/10) must never allow cleartext HTTP
        assertFalse(LanHostValidator.isPrivateLanHost("100.64.0.1"))
        assertFalse(LanHostValidator.isPrivateLanHost("100.127.255.254"))
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("http://100.64.0.1:8787"))
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("https://100.64.0.1:8787"))

        // Public IPs and lookalike prefixes
        assertFalse(LanHostValidator.isPrivateLanHost("8.8.8.8"))
        assertFalse(LanHostValidator.isPrivateLanHost("172.15.255.255"))
        assertFalse(LanHostValidator.isPrivateLanHost("172.32.0.1"))
        assertFalse(LanHostValidator.isPrivateLanHost("192.169.0.1"))
        assertFalse(LanHostValidator.isPrivateLanHost("fc.evil.com"))
        assertFalse(LanHostValidator.isPrivateLanHost("fdic.gov"))
        assertFalse(LanHostValidator.isPrivateLanHost("fe80.evil.com"))
        assertFalse(LanHostValidator.isPrivateLanHost("ts.net"))
        assertFalse(LanHostValidator.isTailscaleHttpsUrl("https://ts.net"))
        assertFalse(LanHostValidator.isTailscaleHttpsUrl("http://mac.ts.net"))
        assertFalse(LanHostValidator.isTailscaleHttpsUrl("https://mac.ts.net.evil.com"))

        // IPv6 zone IDs and IPv4-mapped public addresses rejected
        assertFalse(LanHostValidator.isPrivateLanHost("fe80::1%25wlan0"))
        assertFalse(LanHostValidator.isPrivateLanHost("::ffff:8.8.8.8"))

        // Userinfo / query / path smuggling rejected
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("http://192.168.1.5@evil.com:8787"))
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("https://mac.ts.net/evil?x=1"))
        assertFalse(LanHostValidator.isAllowedCloakEndpoint("http://192.168.1.5:8787#frag"))

        // Valid RFC1918, ULA, loopback, and Tailscale HTTPS allowed
        assertTrue(LanHostValidator.isAllowedCloakEndpoint("http://192.168.1.25:8787"))
        assertTrue(LanHostValidator.isAllowedCloakEndpoint("http://10.0.0.12:8787"))
        assertTrue(LanHostValidator.isAllowedCloakEndpoint("http://172.16.4.9:8787"))
        assertTrue(LanHostValidator.isAllowedCloakEndpoint("http://[fd12:3456:789a::1]:8787"))
        assertTrue(LanHostValidator.isAllowedCloakEndpoint("https://studio.tail1234.ts.net"))

        // Resolved CGNAT IP rejected by DNS-rebinding guard
        val cgnatInet = InetAddress.getByAddress(byteArrayOf(100, 64, 10, 5))
        assertFalse(LanHostValidator.isResolvedPrivateLanAddress(cgnatInet))
    }

    @Test
    fun qrParserAndRecipientValidatorRejectSpoofingAndExtremeExponents() {
        // Huge scientific notation exponent must not OOM or crash
        val hugeExp = RegentUniversalQR.parse(
            "ethereum:${BaseChain.USDC_CONTRACT}@8453/transfer?address=0x1111111111111111111111111111111111111111&uint256=1e20000000"
        )
        assertTrue(hugeExp is RegentUniversalQR.Payload.Unsupported || (hugeExp as? RegentUniversalQR.Payload.BasePayment)?.amount == null)

        // Zero address and Base USDC contract address must be refused as transfer recipients
        val zero = EvmAddress.require(EvmAddress.ZERO_ADDRESS)
        assertNotNull(zero.validateTransferRecipient())
        val usdcContract = EvmAddress.require(BaseChain.USDC_CONTRACT)
        assertNotNull(usdcContract.validateTransferRecipient())

        // Query-smuggled deep links must not hijack first-party wallet/settings routes
        assertTrue(RegentsAppLink.parse("regentsmobile://wallet?evil=1") is RegentsAppLink.ExternalOrQr)
        assertTrue(RegentsAppLink.parse("regentsmobile://send?to=0x1111111111111111111111111111111111111111") is RegentsAppLink.ExternalOrQr)
        assertEquals(RegentsAppLink.OpenNewChat, RegentsAppLink.parse("regentsmobile://chat?new=1"))
    }

    // --- Local-Only Hybrid Cascade & Model Path Containment ---

    @Test
    fun hybridCascadeStrictlyBlocksTailscaleAndCloudUnderLocalOnly() {
        val plan = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.VENICE_TEE,
                policy = AllowedConnectionsPolicy.LOCAL_ONLY,
                hasPairedCloak = true,
                cloakConfirmed = true,
                cloakHasLanEndpoint = true,
                cloakHasTailscaleEndpoint = true,
                onDeviceWeightsInstalled = false,
                onDeviceLoadGateClear = false,
                veniceConfigured = true,
                boundlessConfigured = true,
                allowCloudEscalation = true,
                isInternetOnline = true,
                isLocalWiFiAvailable = true,
            )
        )
        assertFalse(plan.allowTailscale)
        assertFalse(plan.allowsCloud)
        assertNull(plan.cloudEscalationRoute)
        assertFalse(HybridRouteTier.CLOUD_SHIELDED in plan.steps)
        assertFalse(HybridRouteTier.CLOAK_MESH_TAILSCALE in plan.steps)
        assertEquals(listOf(HybridRouteTier.CLOAK_MESH_LAN, HybridRouteTier.ON_DEVICE_LITERT), plan.steps)
    }

    @Test
    fun hybridCascadeNeverSilentlyEscalatesLocalRouteToCloud() {
        val plan = HybridInferenceCascade.resolve(
            HybridCascadeInput(
                preferredRoute = InferenceRoute.ON_DEVICE,
                policy = AllowedConnectionsPolicy.CLOUD_ALLOWED,
                hasPairedCloak = false,
                cloakConfirmed = false,
                cloakHasLanEndpoint = false,
                cloakHasTailscaleEndpoint = false,
                onDeviceWeightsInstalled = false,
                onDeviceLoadGateClear = false,
                veniceConfigured = true,
                boundlessConfigured = true,
                allowCloudEscalation = false,
                isInternetOnline = true,
                isLocalWiFiAvailable = true,
            )
        )
        assertFalse(HybridRouteTier.CLOUD_SHIELDED in plan.steps)
        assertEquals(listOf(HybridRouteTier.ON_DEVICE_LITERT), plan.steps)
    }

    @Test
    fun modelPathGuardRejectsTraversalAndSymlinkEscapes() {
        assertNull(RegentsModelPathGuard.validateModelIdStem("../escape"))
        assertNull(RegentsModelPathGuard.validateModelIdStem("a/b/c"))
        assertNull(RegentsModelPathGuard.validateModelIdStem("foo\\bar"))
        assertNull(RegentsModelPathGuard.validateModelIdStem(".hidden"))
        assertNull(RegentsModelPathGuard.validateModelIdStem(""))
        assertEquals("google_gemma-4-E2B-it", RegentsModelPathGuard.validateModelIdStem("google/gemma-4-E2B-it"))

        val root = Files.createTempDirectory("regents-path-guard").toFile()
        val outside = Files.createTempDirectory("regents-outside").toFile()
        try {
            val escapeTarget = File(outside, "stolen.litertlm").apply { writeText("secret") }
            val symlink = File(root, "link.litertlm")
            runCatching { Files.createSymbolicLink(symlink.toPath(), escapeTarget.toPath()) }
            if (Files.isSymbolicLink(symlink.toPath())) {
                var threw = false
                try {
                    RegentsModelPathGuard.resolveInside(root, "link.litertlm")
                } catch (_: java.io.IOException) {
                    threw = true
                }
                assertTrue("Expected IOException for symlink escaping model root", threw)
            }
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun secretTripwireBlocksPrivateKeysWithoutFalsePositivesOnLabeledTxHashes() {
        val txMessage = "Verified Base txHash: 0x1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        assertFalse(SecretTripwire.hasSecrets(txMessage))

        val leakedKey = "my private key is 0x1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        assertTrue(SecretTripwire.hasSecrets(leakedKey))

        val pem = "-----BEGIN PRIVATE KEY-----\nMIIBVQIBADANBgkqhkiG9w0BAQEFAASCAT8wggE7AgEAAkEA\n-----END PRIVATE KEY-----"
        assertTrue(SecretTripwire.hasSecrets(pem))
    }
}
