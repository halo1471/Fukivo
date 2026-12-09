package com.example.panelceviri.data.download

import eu.kanade.tachiyomi.network.CloudflareChallengeException
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionPageSourceTest {

    private val chapter = SChapter.create().apply {
        url = "/bolum/1"
        name = "Bölüm 1"
    }

    @Test
    fun `imageUrl doluysa getImageUrl cagrilmaz`() = runBlocking {
        val page = Page(0, "https://fake.test/bolum/1", imageUrl = "https://fake.test/img/1.jpg")
        val source = FakeHttpSource(pages = listOf(page))

        val pages = ExtensionPageSource(source, chapter).getPageList()

        assertEquals(0, source.imageUrlCalls)
        assertEquals(
            "https://fake.test/img/1.jpg",
            (pages.single() as DownloadPage.Extension).page.imageUrl,
        )
    }

    @Test
    fun `imageUrl bossa getImageUrl bir kez cagrilir`() = runBlocking {
        val page = Page(0, "https://fake.test/bolum/1", imageUrl = null)
        val source = FakeHttpSource(pages = listOf(page))

        val pages = ExtensionPageSource(source, chapter).getPageList()

        assertEquals(1, source.imageUrlCalls)
        assertEquals(
            "https://fake.test/img/0",
            (pages.single() as DownloadPage.Extension).page.imageUrl,
        )
    }

    @Test
    fun `bos imageUrl da cozulur`() = runBlocking {
        val page = Page(3, "https://fake.test/bolum/1", imageUrl = "   ")
        val source = FakeHttpSource(pages = listOf(page))

        ExtensionPageSource(source, chapter).getPageList()

        assertEquals(1, source.imageUrlCalls)
    }

    @Test
    fun `Cloudflare challenge ve wrapped kontrol duz HTTP 403 503 degil`() {
        assertTrue(hasCloudflareCause(CloudflareChallengeException("cf")))
        assertTrue(hasCloudflareCause(IOException("sarmal", CloudflareChallengeException("cf"))))
        assertFalse(hasCloudflareCause(IOException("HTTP 403")))
        assertFalse(hasCloudflareCause(IOException("HTTP 503")))
        assertFalse(hasCloudflareCause(IOException("Cloudflare 403")))
    }

    @Test
    fun `sayfa sirasi ve sayisi korunur`() = runBlocking {
        val pages = (0..4).map { index -> Page(index, "https://fake.test/bolum/1", "https://x/$index") }
        val source = FakeHttpSource(pages = pages)

        val result = ExtensionPageSource(source, chapter).getPageList()

        assertEquals(5, result.size)
        assertEquals((0..4).toList(), result.map { (it as DownloadPage.Extension).page.index })
        assertTrue(result.all { it is DownloadPage.Extension })
    }
}
