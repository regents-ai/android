package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.PreparedUsdcTransfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BaseUsdcTest {

    private val smartAccount = EvmAddress.require("0x1111111111111111111111111111111111111111")
    private val recipient = EvmAddress.require("0xAbCdEf0123456789aBcDeF0123456789AbCdEf01")

    @Test
    fun `parses exact 6-decimal strings and rejects excess precision or negatives`() {
        assertEquals(BaseUSDC(12_500_000L), BaseUSDC.parse("12.50"))
        assertEquals(BaseUSDC(12_500_000L), BaseUSDC.parse("$12.50 USDC"))
        assertEquals(BaseUSDC(1_234_567_890L), BaseUSDC.parse("$1,234.567890"))
        assertEquals(BaseUSDC(500_000L), BaseUSDC.parse(".5"))
        assertEquals(BaseUSDC(1L), BaseUSDC.parse("0.000001"))

        assertNull(BaseUSDC.parse("-1.00"))
        assertNull(BaseUSDC.parse("0.0000001"))
        assertNull(BaseUSDC.parse("abc"))
        assertNull(BaseUSDC.parse(""))
    }

    @Test
    fun `parses atomic integers and EIP-681 scientific notation`() {
        assertEquals(BaseUSDC(1_500_000L), BaseUSDC.fromAtomicString("1500000"))
        assertEquals(BaseUSDC(1_500_000L), BaseUSDC.fromAtomicString("1.5e6"))
        assertEquals(BaseUSDC(2_000_000L), BaseUSDC.fromAtomicString("2E6"))
        assertNull(BaseUSDC.fromAtomicString("-100"))
        assertNull(BaseUSDC.fromAtomicString("1.5e-2"))
    }

    @Test
    fun `formats dollars preserving sub-cent non-zero precision`() {
        assertEquals("$0.00", BaseUSDC.ZERO.formattedDollars())
        assertEquals("$1,250.50", BaseUSDC(1_250_500_000L).formattedDollars())
        assertEquals("$0.0005", BaseUSDC(500L).formattedDollars())
        assertEquals("25.00 USDC", BaseUSDC.TWENTY_FIVE_DOLLARS.formattedWithTicker())
    }

    @Test
    fun `encodes and validates canonical ERC-20 transfer calldata`() {
        val amount = BaseUSDC(42_750_000L) // $42.75
        val calldata = amount.encodeErc20TransferCalldata(recipient)
        assertEquals(138, calldata.length)
        assertTrue(calldata.startsWith("0xa9059cbb"))

        val prepared = PreparedUsdcTransfer(
            action = "pay",
            chainId = BaseChain.CHAIN_ID,
            to = BaseChain.USDC_CONTRACT,
            value = "0",
            data = calldata,
            expectedSigner = smartAccount.value,
        )

        val result = prepared.validate(
            smartAccountAddress = smartAccount.value,
            expectedRecipient = recipient,
            expectedAmount = amount,
        )
        assertTrue(result is PreparedUsdcTransfer.ValidationResult.Valid)
        val valid = result as PreparedUsdcTransfer.ValidationResult.Valid
        assertTrue(valid.recipient.equalsIgnoreCase(recipient))
        assertEquals(amount, valid.amount)
    }

    @Test
    fun `rejects tampered prepared USDC calldata`() {
        val validCalldata = BaseUSDC.TEN_DOLLARS.encodeErc20TransferCalldata(recipient)
        val base = PreparedUsdcTransfer(
            action = "pay",
            chainId = BaseChain.CHAIN_ID,
            to = BaseChain.USDC_CONTRACT,
            value = "0",
            data = validCalldata,
            expectedSigner = smartAccount.value,
        )

        assertTrue(base.copy(action = "approve").validate(smartAccount.value) is PreparedUsdcTransfer.ValidationResult.Invalid)
        assertTrue(base.copy(chainId = 1L).validate(smartAccount.value) is PreparedUsdcTransfer.ValidationResult.Invalid)
        assertTrue(
            base.copy(to = "0x0000000000000000000000000000000000000001").validate(smartAccount.value)
                is PreparedUsdcTransfer.ValidationResult.Invalid
        )
        assertTrue(base.copy(value = "1").validate(smartAccount.value) is PreparedUsdcTransfer.ValidationResult.Invalid)
        assertTrue(
            base.copy(expectedSigner = recipient.value).validate(smartAccount.value)
                is PreparedUsdcTransfer.ValidationResult.Invalid
        )
        assertTrue(base.copy(data = validCalldata.dropLast(2)).validate(smartAccount.value) is PreparedUsdcTransfer.ValidationResult.Invalid)
        assertTrue(
            base.validate(smartAccount.value, expectedAmount = BaseUSDC.ONE_DOLLAR)
                is PreparedUsdcTransfer.ValidationResult.Invalid
        )
        assertNotNull(EvmAddress.parse(BaseChain.USDC_CONTRACT))
    }
}
