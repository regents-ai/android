package com.regentslabs.mobile

import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.viewmodel.stores.PendingPaymentLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CancellationException

class PendingPaymentLedgerTest {

    private val alice = EvmAddress.require("0xAaAaaAAAaAaAaaaaAaaAaaaaAaAaAAaAAaaAAAaA")
    private val bob = EvmAddress.require("0xbBbBBBbbBbbbBBbbBbbbbbBBbbBBbBbBbbbBbbBB")

    private fun refusal(status: Int, code: String) =
        Result.failure<Unit>(RegentsApiException(statusCode = status, message = "refused", errorCode = code))

    @Test
    fun `two payments for one request are both kept and the newest is shown`() {
        val ledger = PendingPaymentLedger()
        ledger.record(txHash = "0xfirst", requestId = "req_1", payer = alice)
        ledger.record(txHash = "0xsecond", requestId = "req_1", payer = alice)

        assertEquals(mapOf("0xfirst" to "req_1", "0xsecond" to "req_1"), ledger.pending(alice))
        assertEquals("0xsecond", ledger.newestTxHash("req_1", alice))
    }

    @Test
    fun `the server taking one payment keeps the other`() {
        val ledger = PendingPaymentLedger()
        ledger.record(txHash = "0xfirst", requestId = "req_1", payer = alice)
        ledger.record(txHash = "0xsecond", requestId = "req_1", payer = alice)

        ledger.settle("0xsecond", Result.success(Unit), signedIn = alice)

        assertEquals(mapOf("0xfirst" to "req_1"), ledger.pending(alice))
        assertEquals("0xfirst", ledger.newestTxHash("req_1", alice))

        ledger.settle("0xfirst", Result.success(Unit), signedIn = alice)

        assertEquals(emptyMap<String, String>(), ledger.pending(alice))
        assertNull(ledger.newestTxHash("req_1", alice))
    }

    @Test
    fun `a final refusal clears only that payment`() {
        listOf("PaymentAlreadyUsed", "PaymentDoesNotMatch", "PaymentRequestNotFound").forEach { code ->
            val ledger = PendingPaymentLedger()
            ledger.record(txHash = "0xfirst", requestId = "req_1", payer = alice)
            ledger.record(txHash = "0xsecond", requestId = "req_1", payer = alice)
            ledger.record(txHash = "0xother", requestId = "req_2", payer = alice)

            ledger.settle("0xfirst", refusal(409, code), signedIn = alice)

            assertEquals(code, mapOf("0xsecond" to "req_1", "0xother" to "req_2"), ledger.pending(alice))
        }
    }

    @Test
    fun `a transient failure keeps the payment for the next refresh`() {
        val ledger = PendingPaymentLedger()
        ledger.record(txHash = "0xfirst", requestId = "req_1", payer = alice)

        ledger.settle("0xfirst", refusal(409, "PaymentNotFound"), signedIn = alice)
        ledger.settle("0xfirst", refusal(502, "BaseRpcError"), signedIn = alice)
        ledger.settle("0xfirst", refusal(403, "WalletSignInEnded"), signedIn = alice)
        ledger.settle("0xfirst", Result.failure<Unit>(RegentsApiException(statusCode = 500, message = "no code")), signedIn = alice)
        ledger.settle("0xfirst", Result.failure<Unit>(IOException("offline")), signedIn = alice)
        // A report cut short by cancellation says nothing about the payment.
        ledger.settle("0xfirst", Result.failure<Unit>(CancellationException("stopped")), signedIn = alice)

        assertEquals(mapOf("0xfirst" to "req_1"), ledger.pending(alice))
        assertEquals("0xfirst", ledger.newestTxHash("req_1", alice))
    }

    @Test
    fun `another account's payments are neither reported nor cleared`() {
        val ledger = PendingPaymentLedger()
        ledger.record(txHash = "0xalice", requestId = "req_1", payer = alice)
        ledger.record(txHash = "0xbob", requestId = "req_1", payer = bob)

        assertEquals(mapOf("0xbob" to "req_1"), ledger.pending(bob))
        assertEquals("0xbob", ledger.newestTxHash("req_1", bob))

        // Answers read back while Bob, or nobody, is signed in never clear Alice's payment.
        ledger.settle("0xalice", refusal(404, "PaymentRequestNotFound"), signedIn = bob)
        ledger.settle("0xalice", Result.success(Unit), signedIn = bob)
        ledger.settle("0xalice", Result.success(Unit), signedIn = null)

        assertEquals(mapOf("0xalice" to "req_1"), ledger.pending(alice))
        assertEquals("0xalice", ledger.newestTxHash("req_1", alice))

        // The same wallet in another letter case is still Alice.
        ledger.settle("0xalice", Result.success(Unit), signedIn = EvmAddress.require(alice.canonical))

        assertEquals(emptyMap<String, String>(), ledger.pending(alice))
        assertEquals(mapOf("0xbob" to "req_1"), ledger.pending(bob))
    }

    @Test
    fun `ledger enforces explicit maxEntries cap by evicting oldest entries`() {
        val ledger = PendingPaymentLedger(maxEntries = 3)
        ledger.record("0x1", "req_1", alice)
        ledger.record("0x2", "req_2", alice)
        ledger.record("0x3", "req_3", alice)
        ledger.record("0x4", "req_4", alice)

        assertEquals(3, ledger.size())
        assertNull(ledger.newestTxHash("req_1", alice))
        assertEquals("0x2", ledger.newestTxHash("req_2", alice))
        assertEquals("0x4", ledger.newestTxHash("req_4", alice))
    }
}
