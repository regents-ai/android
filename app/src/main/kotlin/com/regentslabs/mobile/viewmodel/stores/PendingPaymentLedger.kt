package com.regentslabs.mobile.viewmodel.stores

import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.network.RegentsApiException

/**
 * Payments the wallet broadcast for agent payment requests that the server has not taken yet. Each is keyed
 * by its own transaction hash, so two payments for one request are two records, and each is reported and
 * counted. Each keeps the wallet that paid it: only that account's sign-in reports it, and only an answer
 * given while that account is signed in settles it. A record leaves only when the server took that payment
 * or refused it for good.
 */
class PendingPaymentLedger(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private data class Payment(val requestId: String, val payer: String)

    // Transaction hash → payment, in broadcast order. Bounded to prevent unbounded RAM growth.
    private val paymentByTxHash = LinkedHashMap<String, Payment>()

    @Synchronized
    fun record(txHash: String, requestId: String, payer: EvmAddress) {
        paymentByTxHash[txHash] = Payment(requestId, payer.canonical)
        while (paymentByTxHash.size > maxEntries) {
            val oldestKey = paymentByTxHash.entries.firstOrNull()?.key ?: break
            paymentByTxHash.remove(oldestKey)
        }
    }

    @Synchronized
    fun size(): Int = paymentByTxHash.size

    /** [payer]'s payments the server has not taken yet, as transaction hash → payment request id. */
    @Synchronized
    fun pending(payer: EvmAddress): Map<String, String> =
        paymentByTxHash.filterValues { it.payer == payer.canonical }.mapValues { it.value.requestId }

    /** The newest payment by [payer] on [requestId] that the server has not taken yet. */
    @Synchronized
    fun newestTxHash(requestId: String, payer: EvmAddress): String? =
        paymentByTxHash.entries.lastOrNull { it.value.requestId == requestId && it.value.payer == payer.canonical }?.key

    /**
     * Applies the server's [answer] for [txHash], read back while [signedIn] is the signed-in wallet. Kept unless
     * the server took the payment or refused it for good, and kept whenever another account (or none) is signed
     * in, since that answer may be about the wrong account.
     */
    @Synchronized
    fun settle(txHash: String, answer: Result<*>, signedIn: EvmAddress?) {
        if (paymentByTxHash[txHash]?.payer != signedIn?.canonical) return
        val refusal = answer.exceptionOrNull()
        if (refusal == null || (refusal as? RegentsApiException)?.errorCode in FINAL_REFUSALS) {
            paymentByTxHash.remove(txHash)
        }
    }

    private companion object {
        const val DEFAULT_MAX_ENTRIES = 256
        // The server will never count the payment: it paid another request, does not pay this one, or the request is gone.
        val FINAL_REFUSALS = setOf("PaymentAlreadyUsed", "PaymentDoesNotMatch", "PaymentRequestNotFound")
    }
}
