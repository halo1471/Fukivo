package com.example.panelceviri.domain.reader

import com.example.panelceviri.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterNavigatorTest {

    private fun chapter(id: Long, folderId: Long, title: String): Chapter = Chapter(
        id = id,
        folderId = folderId,
        title = title,
        sourceUrl = null,
        pageCount = 0,
        status = "RAW",
        createdAt = 0L,
    )

    private val chapters = listOf(
        chapter(1, 10, "Bölüm 1"),
        chapter(2, 10, "Bölüm 2"),
        chapter(3, 10, "Bölüm 3"),
        chapter(4, 20, "Diğer klasör"),
    )

    @Test
    fun `findNext returns next chapter in same folder`() {
        val next = ChapterNavigator.findNext(chapters, currentChapterId = 2)
        assertEquals(3L, next?.id)
    }

    @Test
    fun `findNext returns null at end of folder`() {
        assertNull(ChapterNavigator.findNext(chapters, currentChapterId = 3))
    }

    @Test
    fun `findPrevious returns previous chapter in same folder`() {
        val previous = ChapterNavigator.findPrevious(chapters, currentChapterId = 2)
        assertEquals(1L, previous?.id)
    }

    @Test
    fun `findPrevious returns null at start`() {
        assertNull(ChapterNavigator.findPrevious(chapters, currentChapterId = 1))
    }

    @Test
    fun `findNext ignores chapters in other folders`() {
        // Bölüm 3'ten sonra başka klasördeki bölüm gelse de yalnızca aynı klasör sıralaması kullanılır.
        val ordered = ChapterNavigator.siblings(chapters, currentChapterId = 3)
        assertEquals(listOf(1L, 2L, 3L), ordered.map { it.id })
        assertNull(ChapterNavigator.findNext(ordered, currentChapterId = 3))
    }

    @Test
    fun `siblings filters same folder`() {
        val ordered = ChapterNavigator.siblings(chapters, currentChapterId = 2)
        assertEquals(3, ordered.size)
        assertEquals(10, ordered.first().folderId)
    }

    @Test
    fun `findNext returns null for unknown current chapter`() {
        assertNull(ChapterNavigator.findNext(chapters, currentChapterId = 999))
    }
}
