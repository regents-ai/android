package com.regentslabs.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TechtreeUpliftOrder(
    val id: String,
    val title: String,
    val lane: String = "skills",
    val offer: String? = null,
    val state: String,
    val active: Boolean = false,
    @SerialName("payment_rail") val paymentRail: String? = null,
    @SerialName("payer_wallet") val payerWallet: String? = null,
    @SerialName("payment_transaction_hash") val paymentTransactionHash: String? = null,
    @SerialName("preferred_model") val preferredModel: String? = null,
    val stage: String? = null,
    @SerialName("progress_percent") val progressPercent: Int? = null,
    val verdict: String? = null,
    @SerialName("requested_at") val requestedAt: String? = null,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("package_ready") val packageReady: Boolean = false,
    @SerialName("package_filename") val packageFilename: String? = null,
    @SerialName("package_sha256") val packageSha256: String? = null,
    @SerialName("download_url") val downloadUrl: String? = null,
    @SerialName("web_download_path") val webDownloadPath: String? = null,
    @SerialName("order_url") val orderUrl: String? = null,
    @SerialName("fileverse_input_url") val fileverseInputUrl: String? = null,
    @SerialName("fileverse_output_url") val fileverseOutputUrl: String? = null,
) {
    val paymentRailLabel: String
        get() = when (paymentRail) {
            "base_x402" -> "Base x402"
            "tempo_mpp" -> "Tempo MPP"
            "arc_direct" -> "Arc USDC"
            "stripe_checkout" -> "Card"
            null, "" -> "Techtree"
            else -> paymentRail
        }

    val statusSummary: String
        get() = when {
            !stage.isNullOrBlank() && state == "delivered" && !verdict.isNullOrBlank() -> "$stage · $verdict"
            !stage.isNullOrBlank() -> stage
            else -> state.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
}

@Serializable
data class TechtreeUpliftOrdersResponse(
    val orders: List<TechtreeUpliftOrder> = emptyList(),
)

data class TechtreeUpliftDownloadedPackage(
    val orderId: String,
    val filename: String,
    val sha256: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TechtreeUpliftDownloadedPackage) return false
        return orderId == other.orderId &&
            filename == other.filename &&
            sha256 == other.sha256 &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = orderId.hashCode()
        result = 31 * result + filename.hashCode()
        result = 31 * result + sha256.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}
