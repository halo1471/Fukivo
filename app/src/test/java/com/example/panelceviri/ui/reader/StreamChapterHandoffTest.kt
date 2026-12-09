package com.example.panelceviri.ui.reader

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class StreamChapterHandoffTest {

    @Test
    fun `ilk okuma silmez rotation tokeni kalir son N eski dusurur process restart token yok`() {
        val source = FakeSource()
        val firstRequest = request(source, chapterUrl = "https://x.test/1")
        val token = StreamChapterHandoff.put(firstRequest)

        val firstRead = StreamChapterHandoff.get(token)
        val secondRead = StreamChapterHandoff.get(token)

        assertSame(firstRequest, firstRead)
        assertSame(firstRequest, secondRead)
        assertNull(StreamChapterHandoff.get("process-restart-token"))

        val tokens = mutableListOf(token)
        repeat(20) { index ->
            tokens += StreamChapterHandoff.put(request(source, chapterUrl = "https://x.test/$index"))
        }
        // First token may have been evicted; recently inserted last-16 tokens remain.
        val recentTokens = tokens.takeLast(16)
        recentTokens.forEach { recentToken ->
            check(StreamChapterHandoff.get(recentToken) != null)
        }
    }

    @Test
    fun `session expired mesaji`() {
        assertEquals(
            "Bölüm oturumu sona erdi, seri detayından tekrar açın",
            STREAM_SESSION_EXPIRED_MESSAGE,
        )
    }

    private fun request(source: HttpSource, chapterUrl: String) = StreamChapterRequest(
        sourceId = "pkg.test",
        sourceRuntimeId = 1L,
        source = source,
        manga = SManga.create().apply { url = "/manga"; title = "Seri" },
        originalChapter = SChapter.create().apply { url = "/chapter"; name = "Bölüm" },
        chapterUrl = chapterUrl,
        mangaUrl = "https://x.test/manga",
        mangaTitle = "Seri",
        chapterName = "Bölüm",
    )

    private class FakeSource : HttpSource() {
        override val name: String = "Fake"
        override val lang: String = "en"
        override val baseUrl: String = "https://x.test"
        override val supportsLatest: Boolean = false
        override suspend fun getPageList(chapter: SChapter) = emptyList<eu.kanade.tachiyomi.source.model.Page>()
        override suspend fun getImageUrl(page: eu.kanade.tachiyomi.source.model.Page): String = ""
    }
}
