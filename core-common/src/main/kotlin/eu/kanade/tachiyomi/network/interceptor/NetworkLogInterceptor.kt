package eu.kanade.tachiyomi.network.interceptor

import eu.kanade.tachiyomi.network.NetworkLogEntry
import eu.kanade.tachiyomi.network.NetworkLogStore
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Log icin URL'yi sadeleştirir: kullanici bilgisi ve parca atilir, sorgu
 * parametreleri degerleriyle birlikte `?***` olarak maskelenir.
 */
internal fun maskUrlForLog(url: HttpUrl): String = buildString {
    append(url.scheme).append("://")
    val host = if (':' in url.host) "[${url.host}]" else url.host
    append(host)
    val defaultPort = when (url.scheme) {
        "http" -> 80
        "https" -> 443
        else -> url.port
    }
    if (url.port != defaultPort) append(':').append(url.port)
    append(url.encodedPath)
    if (url.encodedQuery != null) append("?***")
}

/**
 * Ag gunlugu acikken istek ozetlerini kaydeder. Cerez ve govde kaydedilmez.
 */
class NetworkLogInterceptor(
    private val store: NetworkLogStore = NetworkLogStore,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        if (!store.isEnabled()) return chain.proceed(chain.request())

        val startedAt = System.nanoTime()
        val response = chain.proceed(chain.request())
        val durationMs = (System.nanoTime() - startedAt) / 1_000_000L

        store.add(
            NetworkLogEntry(
                id = 0L,
                url = maskUrlForLog(response.request.url),
                code = response.code,
                server = response.header("Server"),
                cfMitigated = response.header("cf-mitigated"),
                durationMs = durationMs,
            ),
        )
        return response
    }
}
