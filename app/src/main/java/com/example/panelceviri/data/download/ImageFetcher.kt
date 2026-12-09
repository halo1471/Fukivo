package com.example.panelceviri.data.download

import com.example.panelceviri.data.files.ImageFormat
import com.example.panelceviri.data.files.ImageTypeDetector
import com.example.panelceviri.domain.capture.CaptureImage
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface FetchResult {
    data class Success(val bytes: ByteArray, val format: ImageFormat) : FetchResult
    data class Failure(
        val reason: String,
        val cloudflare: Boolean = false,
    ) : FetchResult
}

/**
 * Tek bir görseli indirir. HTTP için Referer/Cookie/User-Agent kurallarını uygular,
 * 401/403'te Referer'ı bir kez ters çevirir, diğer hatalarda 3 kez dener.
 */
class ImageFetcher(
    val client: OkHttpClient,
    private val cookieProvider: (String) -> String?,
) {

    suspend fun fetch(
        image: CaptureImage,
        pageUrl: String,
        userAgent: String,
    ): FetchResult = withContext(Dispatchers.IO) {
        when (image.type) {
            com.example.panelceviri.domain.capture.CaptureImageType.DATA ->
                decodeDataUri(image.url)
            com.example.panelceviri.domain.capture.CaptureImageType.BLOB ->
                FetchResult.Failure("Blob çözülemedi")
            com.example.panelceviri.domain.capture.CaptureImageType.HTTP ->
                fetchHttp(image, pageUrl, userAgent)
        }
    }

    private fun decodeDataUri(dataUri: String): FetchResult {
        val comma = dataUri.indexOf(',')
        if (comma <= 5) return FetchResult.Failure("Geçersiz data URL")
        val metadata = dataUri.substring(5, comma)
        val payload = dataUri.substring(comma + 1)
        val bytes = runCatching {
            if (metadata.contains(";base64", ignoreCase = true)) {
                Base64.getMimeDecoder().decode(payload)
            } else {
                java.net.URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
            }
        }.getOrElse { return FetchResult.Failure("Data URL çözülemedi") }
        if (bytes.isEmpty()) return FetchResult.Failure("Boş data URL")
        val format = ImageTypeDetector.detect(bytes)
            ?: return FetchResult.Failure("Görsel biçimi tanınmadı")
        return FetchResult.Success(bytes, format)
    }

    private suspend fun fetchHttp(
        image: CaptureImage,
        pageUrl: String,
        userAgent: String,
    ): FetchResult {
        var plan = DownloadHeaders.initial(image.noReferrer)
        var authFlipped = false
        var attempt = 0

        while (true) {
            val cookie = cookieProvider(image.url)
            val headers = DownloadHeaders.build(plan, pageUrl, userAgent, cookie)
            val request = Request.Builder()
                .url(image.url)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .build()

            val response = try {
                client.newCall(request).execute()
            } catch (error: IOException) {
                if (attempt >= MAX_ATTEMPTS - 1) {
                    return FetchResult.Failure("Bağlantı hatası: ${error.message ?: "bilinmiyor"}")
                }
                delay(backoffMillis(attempt))
                attempt += 1
                continue
            }

            val code = response.code
            if (code == 401 || code == 403) {
                response.close()
                if (!authFlipped) {
                    authFlipped = true
                    plan = DownloadHeaders.afterAuthFailure(plan)
                    continue
                }
                return FetchResult.Failure("HTTP $code")
            }

            if (!response.isSuccessful) {
                response.close()
                if (attempt >= MAX_ATTEMPTS - 1) {
                    return FetchResult.Failure("HTTP $code")
                }
                delay(backoffMillis(attempt))
                attempt += 1
                continue
            }

            val contentType = response.header("Content-Type")
            val bytes = try {
                response.body?.bytes()
            } catch (error: IOException) {
                null
            }
            response.close()

            if (bytes == null) {
                if (attempt >= MAX_ATTEMPTS - 1) {
                    return FetchResult.Failure("Boş yanıt")
                }
                delay(backoffMillis(attempt))
                attempt += 1
                continue
            }
            if (bytes.isEmpty()) {
                return FetchResult.Failure("Boş yanıt")
            }
            // Gerçek tip magic number ile belirlenir; Content-Type yalnızca
            // ipucudur ve görsel dışı içerik reddedilir.
            val format = ImageTypeDetector.detect(bytes)
                ?: return FetchResult.Failure("Görsel olmayan içerik")
            if (ImageFormat.fromContentType(contentType) == null &&
                !contentType.isNullOrBlank() &&
                contentType.startsWith("text/", ignoreCase = true)
            ) {
                return FetchResult.Failure("Görsel olmayan içerik")
            }
            return FetchResult.Success(bytes, format)
        }
    }

    private fun backoffMillis(attempt: Int): Long = 1_000L shl attempt.coerceIn(0, 2)

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
