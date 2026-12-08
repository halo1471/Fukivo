package com.example.panelceviri.ui.mangadetail

import com.example.panelceviri.data.download.FakeHttpSource
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaDownloadPlannerTest {

    private val source = FakeHttpSource(baseUrl = "https://fake.test")

    private fun loaded(relativeUrl: String, name: String = "Bölüm"): LoadedChapter {
        val chapter = SChapter.create().apply {
            url = relativeUrl
            this.name = name
        }
        return LoadedChapter(
            ui = ChapterUi(
                relativeUrl = relativeUrl,
                absoluteUrl = source.getChapterUrl(chapter),
                name = name,
                dateUpload = 0L,
                scanlator = null,
                chapterNumber = -1f,
            ),
            chapter = chapter,
        )
    }

    @Test
    fun `indirilmis ve kuyruktaki bolumler plana girmez`() {
        val chapters = listOf(
            loaded("/bolum/1"),
            loaded("/bolum/2"),
            loaded("/bolum/3"),
        )
        val selected = chapters.mapTo(mutableSetOf()) { it.ui.absoluteUrl }

        val pending = MangaDownloadPlanner.pending(
            chapters = chapters,
            selectedUrls = selected,
            downloadedUrls = setOf("https://fake.test/bolum/1"),
            queuedUrls = setOf("https://fake.test/bolum/2"),
        )

        assertEquals(listOf("/bolum/3"), pending.map { it.ui.relativeUrl })
    }

    @Test
    fun `secili olmayan bolumler plana girmez`() {
        val chapters = listOf(loaded("/bolum/1"), loaded("/bolum/2"))

        val pending = MangaDownloadPlanner.pending(
            chapters = chapters,
            selectedUrls = setOf("https://fake.test/bolum/2"),
            downloadedUrls = emptySet(),
            queuedUrls = emptySet(),
        )

        assertEquals(listOf("/bolum/2"), pending.map { it.ui.relativeUrl })
    }

    @Test
    fun `plan kaynak adreslerini ve sourceId bilgisini tasir`() = runBlocking {
        val manga = SManga.create().apply {
            url = "/seri/1"
            title = "Seri"
        }
        val chapters = listOf(loaded("/bolum/2", name = "Bölüm 2"))

        val plan = MangaDownloadPlanner.plan(
            source = source,
            manga = manga,
            chapters = chapters,
            folderId = 5L,
            sourceId = "pkg.test",
            userAgent = "ua",
            idFactory = { "req-1" },
        )

        val planned = plan.single()
        val request = planned.request
        assertEquals("req-1", request.id)
        assertEquals("pkg.test", request.sourceId)
        assertEquals("https://fake.test/seri/1", request.mangaUrl)
        assertEquals("https://fake.test/bolum/2", request.chapterUrl)
        assertEquals(request.chapterUrl, request.pageUrl)
        assertEquals(5L, request.folderId)
        assertEquals("Bölüm 2", request.chapterName)

        assertTrue(planned.pageSource.getPageList().isEmpty())
    }
}
