package com.example.panelceviri.data.download

import com.example.panelceviri.data.files.ChapterCacheKey
import com.example.panelceviri.data.files.ImageFormat
import com.example.panelceviri.data.files.StreamPageCache
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedStreamPageSourceTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val cacheKey = ChapterCacheKey("pkg.test", "https://x.test/chapter/1")
    private val chapter = SChapter.create().apply {
        url = "/chapter/1"
        name = "Bolum 1"
    }

    @Test
    fun `cache hit hic source imageUrl veya getImage cagirmaz bytes kopyalanir`() = runBlocking {
        val cache = StreamPageCache(temporaryFolder.newFolder("cache"))
        val bytes = pngBytes + ByteArray(8) { 1 }
        cache.store(cacheKey, pageIndex = 0, bytes = bytes, format = ImageFormat.PNG)
        val source = FakeHttpSource(pages = listOf(Page(0)))
        val pageSource = CachedStreamPageSource(
            delegate = ExtensionPageSource(source, chapter),
            cache = cache,
            cacheKey = cacheKey,
        )

        val result = pageSource.fetch(DownloadPage.Extension(Page(0, imageUrl = "https://remote.test/x")))

        assertTrue(result is FetchResult.Success)
        result as FetchResult.Success
        assertTrue(result.bytes.contentEquals(bytes))
        assertEquals(ImageFormat.PNG, result.format)
        assertEquals(0, source.imageUrlCalls)
        // `getImage` testi cache miss ExtensionPageSource testleriyle; cache hit'te source fetch cagrilmadi.
    }

    @Test
    fun `cachedPageList verilirse getPageList network acilmaz full cached chapter kullanilir`() = runBlocking {
        val cache = StreamPageCache(temporaryFolder.newFolder("cache"))
        val source = FakeHttpSource(pages = listOf(Page(0)))
        val cached = syntheticCachedPageList(3)
        val pageSource = CachedStreamPageSource(
            delegate = ExtensionPageSource(source, chapter),
            cache = cache,
            cacheKey = cacheKey,
            cachedPageList = cached,
        )

        assertEquals(3, pageSource.getPageList().size)
        assertEquals(listOf(0, 1, 2), pageSource.getPageList().map { (it as DownloadPage.Extension).page.index })
    }

    private companion object {
        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 0,
        )
    }
}
