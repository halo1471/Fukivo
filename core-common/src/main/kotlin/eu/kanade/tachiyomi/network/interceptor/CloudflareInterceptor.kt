package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.network.CloudflareVerifierHolder
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Cloudflare challenge yanitlarinda gorunur dogrulama ekranini calistirir ve
 * ardindan istegi tekrar dener.
 *
 * Mihon'un interceptor'undan farki: dogrulama WebView'i `core-common` yerine
 * uygulama tarafindaki `CloudflareVerifier` tarafindan acilir.
 */
class CloudflareInterceptor(
    private val context: Context,
    private val cookieJar: AndroidCookieJar,
    private val userAgentProvider: () -> String,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!isCloudflareChallenge(response)) return response

        response.close()

        val verifier = CloudflareVerifierHolder.verifier
            ?: throw IOException("Cloudflare dogrulamasi icin uygulama arayuzu kayitli degil")

        val headers = request.headers.toMap()
        var verified = false
        var attempt = 0
        while (attempt < MAX_ATTEMPTS && !verified) {
            verified = try {
                verifier.verify(request.url.toString(), userAgentProvider(), headers)
            } catch (_: Exception) {
                false
            }
            attempt += 1
        }

        if (!verified) {
            throw IOException("Cloudflare dogrulamasi tamamlanamadi")
        }

        // Activity cerezleri CookieManager'a yazdi; ortak jar ayni kaynagi okur.
        return chain.proceed(request)
    }

    private fun isCloudflareChallenge(response: Response): Boolean {
        if (response.code != 403 && response.code != 503) return false

        if (!response.header("cf-mitigated").isNullOrBlank()) return true
        if (response.header("Server").orEmpty().contains("cloudflare", ignoreCase = true)) return true

        val body = try {
            response.peekBody(BODY_PEEK_BYTES).string()
        } catch (_: Exception) {
            ""
        }
        return body.contains("Just a moment", ignoreCase = true) ||
            body.contains("cf-chl", ignoreCase = true) ||
            body.contains("challenge-platform", ignoreCase = true)
    }

    private companion object {
        const val MAX_ATTEMPTS = 2
        const val BODY_PEEK_BYTES = 4096L
    }
}
