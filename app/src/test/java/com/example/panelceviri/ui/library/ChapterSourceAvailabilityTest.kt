package com.example.panelceviri.ui.library

import com.example.panelceviri.domain.model.Chapter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterSourceAvailabilityTest {

    @Test
    fun `bos sourceId local bolum kaynak eklenti sayilmaz`() {
        listOf(null, "", "   ").forEach { sourceId ->
            val chapter = chapter(sourceId = sourceId)

            assertFalse(chapterExtensionSource(chapter))
            assertTrue(chapterSourceInstalled(chapter, emptySet()))
            assertTrue(chapterAvailability(chapter, emptySet()).canRead)
            assertTrue(chapterAvailability(chapter, emptySet()).canDownload)
            assertFalse(chapterSourceMissing(chapter, emptySet(), sourceScanReady = true))
        }
    }

    @Test
    fun `kurulu kaldirilmis ve bos paket ayrimi`() {
        val extensionChapter = chapter(sourceId = "eu.kanade.tachiyomi.extension.en.comix", pageCount = 12)

        val installed = chapterSourceInstalled(extensionChapter, setOf(extensionChapter.sourceId!!))
        val removed = chapterSourceInstalled(extensionChapter, emptySet())

        assertTrue(installed)
        assertFalse(removed)
        assertTrue(chapterAvailability(extensionChapter, setOf(extensionChapter.sourceId!!)).canDownload)
        assertFalse(chapterAvailability(extensionChapter, emptySet()).canDownload)
    }

    @Test
    fun `okuma indirme kapali olmadan devam eder`() {
        val chapter = chapter(sourceId = "removed.extension", pageCount = 8)

        val availability = chapterAvailability(chapter, emptySet())

        assertTrue(availability.canRead)
        assertFalse(availability.canDownload)
        assertTrue(chapterSourceMissing(chapter, emptySet(), sourceScanReady = true))
    }

    @Test
    fun `sayfa sayisi yoksa okuma kapali indirme kaynak kuruluysa acik`() {
        val chapter = chapter(sourceId = null, pageCount = 0)

        val availability = chapterAvailability(chapter, emptySet())

        assertFalse(availability.canRead)
        assertTrue(availability.canDownload)
    }

    @Test
    fun `source missing mesaji ilk tarama bitene kadar kapali`() {
        val chapter = chapter(sourceId = "removed.extension", pageCount = 3)

        assertFalse(chapterSourceMissing(chapter, emptySet(), sourceScanReady = false))
        assertTrue(chapterSourceMissing(chapter, emptySet(), sourceScanReady = true))
    }

    private fun chapter(
        sourceId: String?,
        pageCount: Int = 1,
    ) = Chapter(
        id = 1,
        folderId = 1,
        title = "Bölüm",
        sourceUrl = null,
        pageCount = pageCount,
        status = "RAW",
        createdAt = 0,
        sourceId = sourceId,
        mangaUrl = "manga",
        chapterUrl = "chapter",
    )
}
