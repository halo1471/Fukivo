package eu.kanade.tachiyomi.network

import android.content.Context
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.NetworkLogInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import okhttp3.Cache
import okhttp3.CompressionInterceptor
import okhttp3.Gzip
import okhttp3.OkHttpClient
import okhttp3.brotli.Brotli
import okhttp3.zstd.Zstd
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Uzantilarin kullandigi ag istemcisi. Mihon'un NetworkHelper API'sini korur.
 */
class NetworkHelper(
    private val context: Context,
    private val userAgentProvider: () -> String,
) {

    constructor(context: Context, userAgent: String) : this(context, { userAgent })

    val cookieJar = AndroidCookieJar()

    // Iki istemci de ayni Cache nesnesini kullanir; ayni dizine iki Cache
    // olusturmak kilit cakismasina yol acar.
    private val cache: Cache by lazy {
        Cache(
            directory = File(context.cacheDir, "network_cache"),
            maxSize = 5L * 1024 * 1024,
        )
    }

    private fun baseBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.MINUTES)
        .cache(cache)
        .addInterceptor(UncaughtExceptionInterceptor())
        .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))
        // Accept-Encoding: zstd, br, gzip; yanit cozme de ayni sirayi izler.
        .addInterceptor(CompressionInterceptor(Zstd, Brotli, Gzip))
        .addInterceptor(NetworkLogInterceptor())

    val client: OkHttpClient by lazy {
        baseBuilder()
            .addInterceptor(CloudflareInterceptor(cookieJar, ::defaultUserAgentProvider))
            .build()
    }

    /**
     * Cloudflare dogrulamasi baslatmayan istemci. Yalnizca tanilama icin:
     * gercek HTTP kodunu ve `cf-mitigated` basligini dogrulama ekrani acmadan
     * gosterir. Uzanti istekleri bu istemciyi kullanmaz.
     */
    val diagnosticClient: OkHttpClient by lazy {
        baseBuilder().build()
    }

    /**
     * @deprecated Since extension-lib 1.5
     */
    @Deprecated("The regular client handles Cloudflare by default")
    @Suppress("UNUSED")
    val cloudflareClient: OkHttpClient get() = client

    fun defaultUserAgentProvider(): String = userAgentProvider()
}
