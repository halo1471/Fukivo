package com.example.panelceviri.data.download

import com.example.panelceviri.domain.capture.CaptureImage
import eu.kanade.tachiyomi.source.model.Page
import okhttp3.OkHttpClient

/** Indirme kuyruguna giren tek bir sayfa. */
sealed interface DownloadPage {
    /** WebView'den yakalanmis sayfa (data/blob/http). */
    data class Capture(val image: CaptureImage) : DownloadPage

    /** Uzanti kaynagindan gelen sayfa. */
    data class Extension(val page: Page) : DownloadPage
}

/**
 * Bir bolumun sayfalarini cozer ve indirir.
 *
 * - [CapturePageSource]: yakalama ekraninin mevcut görsel hattini kullanir.
 * - [ExtensionPageSource]: uzanti kaynagini kullanir; sayfa listesi
 *   `getPageList`, `imageUrl` bos ise `getImageUrl`, indirme ise
 *   `source.getImage(page)` (= `source.client` + `imageRequest(page)`) uzerinden.
 */
interface PageSource {

    /** Bu kaynagin isteklerinde kullanilan istemci. */
    val client: OkHttpClient

    suspend fun getPageList(): List<DownloadPage>

    suspend fun fetch(page: DownloadPage): FetchResult
}
