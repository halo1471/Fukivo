package eu.kanade.tachiyomi.network

/**
 * Cloudflare dogrulamasini gosterecek uygulama tarafi. `core-common` Android
 * katmanindan Activity baslatamadigi icin uygulama bu arayuzu kaydeder.
 */
fun interface CloudflareVerifier {
    /**
     * @return dogrulama basarili olduysa true.
     */
    fun verify(url: String, userAgent: String, headers: Map<String, String>): Boolean
}

object CloudflareVerifierHolder {
    @Volatile
    var verifier: CloudflareVerifier? = null
}
