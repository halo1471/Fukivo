package com.example.panelceviri.ui.library

import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.ChapterStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkChapterPolicyTest {

    private fun chapter(id: Long, status: String) = Chapter(
        id = id,
        folderId = 1L,
        title = "Bölüm $id",
        sourceUrl = null,
        pageCount = 10,
        status = status,
        createdAt = 0L,
    )

    private val chapters = listOf(
        chapter(1, ChapterStatus.RAW),
        chapter(2, ChapterStatus.ERROR),
        chapter(3, ChapterStatus.ANALYZED),
        chapter(4, ChapterStatus.TRANSLATED),
        chapter(5, ChapterStatus.ANALYZING),
        chapter(6, ChapterStatus.TRANSLATING),
    )
    private val allIds = chapters.map { it.id }.toSet()

    @Test
    fun `bulkScan ANALYZED ve TRANSLATED bolumleri atlar`() {
        val result = partitionBulkScan(chapters, allIds)
        assertEquals(listOf(1L, 2L), result.toQueue)
        assertEquals(4, result.skippedCount)
    }

    @Test
    fun `bulkScan hepsi taranmissa kuyruk bos olur`() {
        val done = listOf(
            chapter(1, ChapterStatus.ANALYZED),
            chapter(2, ChapterStatus.TRANSLATED),
        )
        val result = partitionBulkScan(done, setOf(1L, 2L))
        assertTrue(result.toQueue.isEmpty())
        assertEquals(2, result.skippedCount)
    }

    @Test
    fun `bulkTranslate TRANSLATED bolumleri atlar, ANALYZED dogrudan kuyruga gider`() {
        val result = partitionBulkTranslate(chapters, allIds)
        assertEquals(listOf(1L, 2L, 3L, 5L), result.toQueue)
        assertEquals(2, result.skippedCount)
    }

    @Test
    fun `secili olmayan bolumler hesaba katilmaz`() {
        val scan = partitionBulkScan(chapters, setOf(3L, 4L))
        assertTrue(scan.toQueue.isEmpty())
        assertEquals(2, scan.skippedCount)

        val translate = partitionBulkTranslate(chapters, setOf(3L, 4L))
        assertEquals(listOf(3L), translate.toQueue)
        assertEquals(1, translate.skippedCount)
    }

    @Test
    fun `bos secim bos sonuc uretir`() {
        assertEquals(BulkChapterPartition(emptyList(), 0), partitionBulkScan(chapters, emptySet()))
        assertEquals(
            BulkChapterPartition(emptyList(), 0),
            partitionBulkTranslate(chapters, emptySet()),
        )
    }
}
