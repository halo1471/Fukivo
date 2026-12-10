package com.example.panelceviri.data.translation

import com.example.panelceviri.domain.translation.TranslationUrlValidator
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Ceviri istemcisinde genel internete duz `http://` cikisini engeller.
 * `http://` yalnizca ozel LAN/localhost icin serbesttir.
 */
class PrivateNetworkCleartextInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.scheme == "http" && !TranslationUrlValidator.isPrivateHost(url.host)) {
            throw IOException(
                "Guvenlik: genel internete http:// ile ceviri istegi yapilamaz (${url.host}).",
            )
        }
        return chain.proceed(request)
    }

    /** Testlerde kullanilan yardimci. */
    fun isAllowed(url: HttpUrl): Boolean =
        url.scheme != "http" || TranslationUrlValidator.isPrivateHost(url.host)
}
