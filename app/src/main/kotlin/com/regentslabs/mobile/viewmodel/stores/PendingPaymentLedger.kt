package com.regentslabs.mobile.viewmodel.stores

import com.regentslabs.mobile.core.network.RegentsApiException

/**
 * Payments the wallet broadcast for agent payment requests that the server has not taken yet. Each is keyed
 * by its own transaction hash, so two payments for one request are two records, and each is reported and
 * counted. A record leaves only when the server took that payment or refused it for good.
 */
class PendingPaymentLedger {
    // Transaction hash → payment request id, in broadcast order.
    private val requestIdByTxHash = LinkedHashMap<String, String>()

    @Synchronized
    fun record(txHash: String, requestId: String) {
        requestIdByTxHash[txHash] = requestId
    }

    /** Every payment the server has not taken yet, as transaction hash → payment request id. */
    @Synchronized
    fun pending(): Map<String, String> = LinkedHashMap(requestIdByTxHash)

    /** The newest payment on [requestId] that the server has not taken yet. */
    @Synchronized
    fun newestTxHash(requestId: String): String? =
        requestIdByTxHash.entries.lastOrNull { it.value == requestId }?.key

    /** Applies the server's [answer] for [txHash]: kept unless the server took the payment or refused it for good. */
    @Synchronized
    fun settle(txHash: String, answer: Result<*>) {
        val refusal = answer.exceptionOrNull()
        if (refusal == null || (refusal as? RegentsApiException)?.errorCode in FINAL_REFUSALS) {
            requestIdByTxHash.remove(txHash)
        }
    }

    private companion object {
        // The server will never count the payment: it paid another request, does not pay this one, or the request is gone.
        val FINAL_REFUSALS = setOf("PaymentAlreadyUsed", "PaymentDoesNotMatch", "PaymentRequestNotFound")
    }
}
