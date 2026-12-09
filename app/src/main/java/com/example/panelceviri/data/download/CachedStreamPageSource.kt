package com.example.panelceviri.data.download

import com.example.panelceviri.data.files.ChapterCacheKey
import com.example.panelceviri.data.files.ImageFormat
import com.example.panelceviri.data.files.StreamPageCache
import java.io.File
import okhttp3.OkHttpClient

/** Cache-first [PageSource]; cache hit source.getImage/getImageUrl kullanmaz. */
class CachedStreamPageSource(
    private val delegate: ExtensionPageSource,
    private val cache: StreamPageCache,
    private val cacheKey: ChapterCacheKey,
    private val cachedPageList: List<DownloadPage>? = null,
) : PageSource {

    override val client: OkHttpClient get() = delegate.client

    override suspend fun getPageList(): List<DownloadPage> =
        cachedPageList ?: delegate.getPageList()

    override suspend fun fetch(page: DownloadPage): FetchResult {
        val extensionPage = (page as? DownloadPage.Extension)?.page
            ?: return FetchResult.Failure("Sayfa türü uyuşmuyor")
        val pageIndex = extensionPage.index
        if (pageIndex < 0) return FetchResult.Failure("Gecersiz sayfa index'i")

        cache.findCachedPage(cacheKey, pageIndex)?.let { file ->
            return readCached(file)
        }

        return when (val result = delegate.fetch(page)) {
            is FetchResult.Failure -> result
            is FetchResult.Success -> {
                val stored = cache.store(cacheKey, pageIndex, result.bytes, result.format)
                readCached(stored, result.format)
            }
        }
    }

    private suspend fun readCached(file: File, format: ImageFormat? = null): FetchResult {
        val resolvedFormat = format
            ?: formatFromCacheFileName(file.name)
            ?: return FetchResult.Failure("Onbellek gorsel bicimi okunamadi")
        return FetchResult.Success(file.readBytes(), resolvedFormat)
    }

    private fun formatFromCacheFileName(fileName: String): ImageFormat? {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return ImageFormat.entries.firstOrNull { it.extension == extension }
    }
}

fun syntheticCachedPageList(pageCount: Int): List<DownloadPage> =
    (0 until pageCount).map { index ->
        DownloadPage.Extension(
            eu.kanade.tachiyomi.source.model.Page(index = index),
        )
    }
