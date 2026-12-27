package eu.kanade.tachiyomi.network

/**
 * Cloudflare dogrulamasi icin gereken istek bilgisi.
 *
 * Cerez degeri tasinmaz; dogrulama ekrani `cf_clearance` bilgisini
 * `CookieManager` uzerinden kendisi okur.
 */
data class CloudflareVerificationRequest(
    val url: String,
    val method: String,
    val userAgent: String,
    val headers: Map<String, String>,
)

enum class CloudflareVerificationReason {
    /** Dogrulama tamamlandi, taze `cf_clearance` alindi. */
    COMPLETED,

    /** Kullanici geri tusuna veya Iptal'e basti. */
    CANCELLED,

    /** Kullanici verilen sure icinde dogrulamayi tamamlamadi. */
    TIMEOUT,

    /** Dogrulama ekrani acilamadi (WebView yok, Activity baslatilamadi vb.). */
    UNAVAILABLE,

    /** Ekran acildi ancak `cf_clearance` alinamadi. */
    NOT_SOLVED,
}

data class CloudflareVerification(
    val success: Boolean,
    val reason: CloudflareVerificationReason,
) {
    companion object {
        fun completed() = CloudflareVerification(true, CloudflareVerificationReason.COMPLETED)
        fun cancelled() = CloudflareVerification(false, CloudflareVerificationReason.CANCELLED)
        fun timeout() = CloudflareVerification(false, CloudflareVerificationReason.TIMEOUT)
        fun unavailable() = CloudflareVerification(false, CloudflareVerificationReason.UNAVAILABLE)
        fun notSolved() = CloudflareVerification(false, CloudflareVerificationReason.NOT_SOLVED)
    }
}

/**
 * Cloudflare dogrulamasini gosterecek uygulama tarafi. `core-common` Android
 * katmanindan Activity baslatamadigi icin uygulama bu arayuzu kaydeder.
 */
fun interface CloudflareVerifier {
    fun verify(request: CloudflareVerificationRequest): CloudflareVerification
}

object CloudflareVerifierHolder {
    @Volatile
    var verifier: CloudflareVerifier? = null
}
