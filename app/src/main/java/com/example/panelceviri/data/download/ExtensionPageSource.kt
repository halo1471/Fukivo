package com.example.panelceviri.data.download

import com.example.panelceviri.data.files.ImageTypeDetector
import eu.kanade.tachiyomi.network.CloudflareChallengeException
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlin.coroutines.cancellation.CancellationException
import okhttp3.OkHttpClient

/**
 * Uzanti kaynagindan bolum sayfalarini cozer ve indirir.
 *
 * `HttpSource.imageRequest(page)` `:source-api` icinde `protected` oldugu icin
 * host tarafindan dogrudan cagrilamaz; onun yerine ayni yolu izleyen
 * `HttpSource.getImage(page)` kullanilir (istemci `source.client`).
 */
class ExtensionPageSource(
    private val source: HttpSource,
    private val chapter: SChapter,
) : PageSource {

    override val client: OkHttpClient get() = source.client

    override suspend fun getPageList(): List<DownloadPage> =
        source.getPageList(chapter).map { page ->
            if (page.imageUrl.isNullOrBlank()) {
                page.imageUrl = source.getImageUrl(page)
            }
            DownloadPage.Extension(page)
        }

    override suspend fun fetch(page: DownloadPage): FetchResult {
        val extensionPage = (page as? DownloadPage.Extension)?.page
            ?: return FetchResult.Failure("Sayfa türü uyuşmuyor")

        return try {
            source.getImage(extensionPage).use { response ->
                if (!response.isSuccessful) {
                    return FetchResult.Failure("HTTP ${response.code}")
                }
                val bytes = response.body.bytes()
                if (bytes.isEmpty()) {
                    return FetchResult.Failure("Boş yanıt")
                }
                val format = ImageTypeDetector.detect(bytes)
                    ?: return FetchResult.Failure("Görsel olmayan içerik")
                FetchResult.Success(bytes, format)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            FetchResult.Failure(
                reason = error.message ?: "Bilinmeyen hata",
                cloudflare = hasCloudflareCause(error),
            )
        }
    }
}

/** Yalnizca gercek Cloudflare challenge; duz HTTP 403/503 cloudflare sayilmaz. */
fun hasCloudflareCause(error: Throwable): Boolean {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 10) {
        if (current is CloudflareChallengeException) return true
        current = current.cause
        depth += 1
    }
    return false
}
