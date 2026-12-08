package com.example.panelceviri.ui.mangadetail

import com.example.panelceviri.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadedChapterIndexTest {

    private fun chapter(
        id: Long,
        sourceId: String?,
        chapterUrl: String?,
    ) = Chapter(
        id = id,
        folderId = 1L,
        title = "Bölüm",
        sourceUrl = null,
        pageCount = 1,
        status = "RAW",
        createdAt = 0L,
        sourceId = sourceId,
        mangaUrl = "https://fake.test/seri/1",
        chapterUrl = chapterUrl,
    )

    @Test
    fun `sourceId ve chapterUrl ikilisiyle eslesir`() {
        val index = DownloadedChapterIndex(
            listOf(chapter(7L, "pkg.test", "https://fake.test/bolum/1")),
        )

        assertEquals(7L, index.chapterId("pkg.test", "https://fake.test/bolum/1"))
        assertTrue(index.contains("pkg.test", "https://fake.test/bolum/1"))
    }

    @Test
    fun `ayni chapterUrl farkli sourceId ile eslesmez`() {
        val index = DownloadedChapterIndex(
            listOf(chapter(7L, "pkg.a", "https://fake.test/bolum/1")),
        )

        assertNull(index.chapterId("pkg.b", "https://fake.test/bolum/1"))
        assertFalse(index.contains("pkg.b", "https://fake.test/bolum/1"))
    }

    @Test
    fun `bos sourceId veya chapterUrl indekslenmez`() {
        val index = DownloadedChapterIndex(
            listOf(
                chapter(1L, null, "https://fake.test/bolum/1"),
                chapter(2L, "pkg.test", null),
                chapter(3L, "", "https://fake.test/bolum/3"),
                chapter(4L, "pkg.test", "   "),
            ),
        )

        assertEquals(0, index.size)
        assertFalse(index.contains("pkg.test", "https://fake.test/bolum/1"))
        assertFalse(index.contains("pkg.test", "https://fake.test/bolum/3"))
    }
}
