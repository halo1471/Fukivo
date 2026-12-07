package com.example.panelceviri.data.download

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import org.junit.Assert.assertEquals
import org.junit.Test

class ExtensionDownloadQueueTest {

    private val source = FakeHttpSource(baseUrl = "https://fake.test")

    private fun chapter(url: String, name: String = "Bölüm") = SChapter.create().apply {
        this.url = url
        this.name = name
    }

    @Test
    fun `kuyruk istegi kaynak adreslerini ve bolum bilgisini tasir`() {
        val manga = SManga.create().apply {
            url = "/seri/1"
            title = "Seri"
        }

        val request = ExtensionDownloadQueue.createRequest(
            id = "req-1",
            sourceId = "pkg.test",
            source = source,
            manga = manga,
            chapter = chapter("/bolum/2", name = "Bölüm 2"),
            folderId = 5,
            userAgent = "ua",
        )

        assertEquals("req-1", request.id)
        assertEquals("Bölüm 2", request.chapterName)
        assertEquals(5L, request.folderId)
        assertEquals("pkg.test", request.sourceId)
        assertEquals("https://fake.test/seri/1", request.mangaUrl)
        assertEquals("https://fake.test/bolum/2", request.chapterUrl)
        assertEquals(request.chapterUrl, request.pageUrl)
        assertEquals("ua", request.userAgent)
    }

    @Test
    fun `indirilmis ve kuyruktaki bolumler tekrar planlanmaz`() {
        val a = chapter("/a")
        val b = chapter("/b")
        val c = chapter("/c")

        val pending = ExtensionDownloadQueue.pending(
            chapters = listOf(a, b, c),
            downloadedUrls = setOf("/b"),
            queuedUrls = setOf("/c"),
        )

        assertEquals(listOf("/a"), pending.map { it.url })
    }

    @Test
    fun `hicbir bolum disarida degilse hepsi planlanir`() {
        val chapters = listOf(chapter("/a"), chapter("/b"))

        assertEquals(
            chapters,
            ExtensionDownloadQueue.pending(chapters, emptySet(), emptySet()),
        )
    }
}
