package com.example.panelceviri.data.download

import com.example.panelceviri.domain.capture.CaptureImage
import okhttp3.OkHttpClient

/** Yakalama ekranindan gelen sayfalari mevcut görsel indirme hattina verir. */
class CapturePageSource(
    private val fetcher: ImageFetcher,
    private val images: List<CaptureImage>,
    private val pageUrl: String,
    private val userAgent: String,
) : PageSource {

    override val client: OkHttpClient get() = fetcher.client

    override suspend fun getPageList(): List<DownloadPage> =
        images.map { DownloadPage.Capture(it) }

    override suspend fun fetch(page: DownloadPage): FetchResult =
        when (page) {
            is DownloadPage.Capture -> fetcher.fetch(page.image, pageUrl, userAgent)
            is DownloadPage.Extension -> FetchResult.Failure("Sayfa türü uyuşmuyor")
        }
}
