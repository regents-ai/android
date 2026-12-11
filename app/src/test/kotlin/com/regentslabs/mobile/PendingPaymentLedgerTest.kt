package com.regentslabs.mobile

import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.viewmodel.stores.PendingPaymentLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class PendingPaymentLedgerTest {

    private fun refusal(status: Int, code: String) =
        Result.failure<Unit>(RegentsApiException(statusCode = status, message = "refused", errorCode = code))

    @Test
    fun `two payments for one request are both kept and the newest is shown`() {
        val ledger = PendingPaymentLedger()
        ledger.record(txHash = "0xfirst", requestId = "req_1")
        ledger.record(txHash = "0xsecond", requestId = "req_1")

        assertEquals(mapOf("0xfirst" to "req_1", "0xsecond" to "req_1"), ledger.pending())
        assertEquals("0xsecond", ledger.newestTxHash("req_1"))
    }

    @Test
    fun `the server taking one payment keeps the other`() {
        val ledger = PendingPaymentLedger()
        ledger.record(txHash = "0xfirst", requestId = "req_1")
        ledger.record(txHash = "0xsecond", requestId = "req_1")

        ledger.settle("0xsecond", Result.success(Unit))

        assertEquals(mapOf("0xfirst" to "req_1"), ledger.pending())
        assertEquals("0xfirst", ledger.newestTxHash("req_1"))

        ledger.settle("0xfirst", Result.success(Unit))

        assertEquals(emptyMap<String, String>(), ledger.pending())
        assertNull(ledger.newestTxHash("req_1"))
    }

    @Test
    fun `a final refusal clears only that payment`() {
        listOf("PaymentAlreadyUsed", "PaymentDoesNotMatch", "PaymentRequestNotFound").forEach { code ->
            val ledger = PendingPaymentLedger()
            ledger.record(txHash = "0xfirst", requestId = "req_1")
            ledger.record(txHash = "0xsecond", requestId = "req_1")
            ledger.record(txHash = "0xother", requestId = "req_2")

            ledger.settle("0xfirst", refusal(409, code))

            assertEquals(code, mapOf("0xsecond" to "req_1", "0xother" to "req_2"), ledger.pending())
        }
    }

    @Test
    fun `a transient failure keeps the payment for the next refresh`() {
        val ledger = PendingPaymentLedger()
        ledger.record(txHash = "0xfirst", requestId = "req_1")

        ledger.settle("0xfirst", refusal(409, "PaymentNotFound"))
        ledger.settle("0xfirst", refusal(502, "BaseRpcError"))
        ledger.settle("0xfirst", refusal(403, "WalletSignInEnded"))
        ledger.settle("0xfirst", Result.failure<Unit>(RegentsApiException(statusCode = 500, message = "no code")))
        ledger.settle("0xfirst", Result.failure<Unit>(IOException("offline")))

        assertEquals(mapOf("0xfirst" to "req_1"), ledger.pending())
        assertEquals("0xfirst", ledger.newestTxHash("req_1"))
    }
}
