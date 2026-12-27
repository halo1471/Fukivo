package eu.kanade.tachiyomi.network.interceptor

import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.network.CloudflareChallengeException
import eu.kanade.tachiyomi.network.CloudflareVerification
import eu.kanade.tachiyomi.network.CloudflareVerificationReason
import eu.kanade.tachiyomi.network.CloudflareVerificationRequest
import eu.kanade.tachiyomi.network.CloudflareVerifierHolder
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Cloudflare challenge yanitlarinda gorunur dogrulama ekranini calistirir ve
 * ardindan istegi tekrar dener.
 *
 * Mihon'un interceptor'undan farki: dogrulama WebView'i `core-common` yerine
 * uygulama tarafindaki `CloudflareVerifier` tarafindan acilir. Akis semantigi
 * aynidir:
 *
 * - yalnizca `cf-mitigated: challenge` yanitlari ele alinir, digerlerine
 *   dokunulmaz;
 * - ayni host'a giden istekler tek dogrulama ekranini bekler;
 * - cozumden once eski `cf_clearance` silinir ve yeni degerin farkli olmasi
 *   sarttir;
 * - istek tek kez yeniden denenir, hala challenge ise anlasilir hata verilir.
 */
class CloudflareInterceptor(
    private val cookieJar: AndroidCookieJar,
    private val userAgentProvider: () -> String,
) : Interceptor {

    private val hostLocks = ConcurrentHashMap<String, ReentrantReadWriteLock>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val lock = hostLocks.computeIfAbsent(request.url.host) { ReentrantReadWriteLock() }

        val challenge = lock.read {
            val response = chain.proceed(request)
            // Challenge degilse hicbir sey yapilmaz: yanit oldugu gibi doner.
            if (!response.isCloudflareChallenge()) return response

            Challenge(response, clearance(request.url))
        }

        // write, ayni host'a baska bir istegin actigi dogrulama bitene kadar bekler.
        lock.write {
            // Bu istek beklerken baska bir istek challenge'i cozmus olabilir.
            if (isCleared(request.url, challenge.clearance)) {
                challenge.response.close()
            } else {
                solve(request, challenge.response)
            }
        }

        val retried = chain.proceed(request)
        if (retried.isCloudflareChallenge()) {
            retried.close()
            throw CloudflareChallengeException(
                "Cloudflare doğrulaması alındı ancak site isteği yine reddetti " +
                    "(HTTP ${retried.code}). Site bu WebView'i kabul etmiyor olabilir.",
            )
        }
        return retried
    }

    private fun solve(request: Request, response: Response) {
        response.close()

        // Bayat cerezle tekrar denenirse site yine reddeder; once temizle.
        cookieJar.remove(request.url, COOKIE_NAMES, 0)

        val verifier = CloudflareVerifierHolder.verifier
            ?: throw CloudflareChallengeException(
                "Cloudflare doğrulama ekranı kullanılamıyor: uygulama arayüzü kayıtlı değil.",
            )

        val verification = try {
            verifier.verify(
                CloudflareVerificationRequest(
                    url = request.url.toString(),
                    method = request.method,
                    // Cerez ancak istegin gercek User-Agent degeriyle gecerlidir.
                    userAgent = request.header("User-Agent") ?: userAgentProvider(),
                    headers = request.headers
                        .toMap()
                        .filterKeys { it.lowercase() !in IGNORED_HEADERS },
                ),
            )
        } catch (_: Exception) {
            CloudflareVerification.unavailable()
        }

        if (!verification.success) {
            // Basarisiz dogrulamadan kalan cerez gelecekteki istekleri de bozar.
            cookieJar.remove(request.url, COOKIE_NAMES, 0)
            throw CloudflareChallengeException(failureMessage(verification.reason))
        }
    }

    private fun clearance(url: HttpUrl): String? =
        cookieJar.get(url).firstOrNull { it.name == CLEARANCE_COOKIE }?.value

    private fun isCleared(url: HttpUrl, previousClearance: String?): Boolean {
        val current = clearance(url)
        return !current.isNullOrBlank() && current != previousClearance
    }

    private fun failureMessage(reason: CloudflareVerificationReason): String = when (reason) {
        CloudflareVerificationReason.CANCELLED ->
            "Cloudflare doğrulaması iptal edildi. Sayfa doğrulanmadan istek gönderilmedi."

        CloudflareVerificationReason.TIMEOUT ->
            "Cloudflare doğrulaması zaman aşımına uğradı. \"Tarayıcıda doğrula\" ile sayfayı " +
                "açıp doğrulamayı tamamlayın, sonra testi yeniden çalıştırın."

        CloudflareVerificationReason.UNAVAILABLE ->
            "Cloudflare doğrulama ekranı açılamadı. Cihazdaki WebView kullanılabilir mi?"

        CloudflareVerificationReason.NOT_SOLVED ->
            "Cloudflare doğrulaması tamamlanamadı: site doğrulamayı kabul etmedi. " +
                "Eklenti bu cihazda/WebView'de çalışamıyor olabilir."

        CloudflareVerificationReason.COMPLETED ->
            "Cloudflare doğrulaması tamamlanamadı."
    }

    private class Challenge(
        val response: Response,
        val clearance: String?,
    )

    private companion object {
        const val CLEARANCE_COOKIE = "cf_clearance"

        val COOKIE_NAMES = listOf(CLEARANCE_COOKIE)

        /** WebView'e tasinmamasi gereken istek basliklari. */
        val IGNORED_HEADERS = setOf(
            "cookie",
            "host",
            "connection",
            "content-length",
            "content-type",
            "accept-encoding",
        )
    }
}
