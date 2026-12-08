package com.example.panelceviri.ui.mangadetail

import com.example.panelceviri.domain.model.Chapter
import eu.kanade.tachiyomi.source.model.SManga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaDetailReducerTest {

    private fun chapter(
        absoluteUrl: String,
        name: String = absoluteUrl,
        dateUpload: Long = 0L,
        chapterNumber: Float = -1f,
    ) = ChapterUi(
        relativeUrl = absoluteUrl,
        absoluteUrl = absoluteUrl,
        name = name,
        dateUpload = dateUpload,
        scanlator = null,
        chapterNumber = chapterNumber,
    )

    private fun loadedState(
        chapters: List<ChapterUi>,
        sourceId: String = "pkg.test",
    ): MangaDetailState = MangaDetailReducer.chaptersLoaded(
        state = MangaDetailState(initialTitle = "Seri"),
        info = MangaInfoUi(title = "Seri"),
        chapters = chapters,
        downloadedIndex = DownloadedChapterIndex(emptyList()),
        sourceId = sourceId,
        canDownload = true,
    )

    @Test
    fun `gecerli tarihler yeniden eskiye siralanir`() {
        val state = loadedState(
            listOf(
                chapter("a", dateUpload = 100L),
                chapter("b", dateUpload = 300L),
                chapter("c", dateUpload = 200L),
            ),
        )

        assertEquals(listOf("b", "c", "a"), state.chapters.map { it.absoluteUrl })
        assertEquals(MangaDetailStatus.READY, state.status)
        assertTrue(state.canDownload)
    }

    @Test
    fun `tarih ve numara yoksa eklenti sirasi korunur`() {
        val original = listOf(
            chapter("Chapter 10"),
            chapter("Chapter 2"),
            chapter("Chapter 1"),
        )
        val state = loadedState(original)

        assertEquals(
            listOf("Chapter 10", "Chapter 2", "Chapter 1"),
            state.chapters.map { it.absoluteUrl },
        )

        val toggled = MangaDetailReducer.toggleSort(state)
        assertFalse(toggled.sortDescending)
        assertEquals(
            listOf("Chapter 10", "Chapter 2", "Chapter 1"),
            toggled.chapters.map { it.absoluteUrl },
        )
    }

    @Test
    fun `gecerli chapter numarasi tarih esitse siralar`() {
        val state = loadedState(
            listOf(
                chapter("a", chapterNumber = 10f),
                chapter("b", chapterNumber = 2f),
                chapter("c", chapterNumber = 1f),
            ),
        )

        assertEquals(listOf("a", "b", "c"), state.chapters.map { it.absoluteUrl })
    }

    @Test
    fun `secim ekle cikar tumunu sec ve temizle`() {
        var state = loadedState(listOf(chapter("a"), chapter("b")))
        state = MangaDetailReducer.toggleSelection(state, "a")
        assertEquals(setOf("a"), state.selectedUrls)

        state = MangaDetailReducer.toggleSelection(state, "a")
        assertTrue(state.selectedUrls.isEmpty())

        state = MangaDetailReducer.selectAll(state)
        assertEquals(setOf("a", "b"), state.selectedUrls)

        state = MangaDetailReducer.clearSelection(state)
        assertTrue(state.selectedUrls.isEmpty())
    }

    @Test
    fun `siralama degisince secim korunur`() {
        var state = loadedState(listOf(chapter("a"), chapter("b")))
        state = MangaDetailReducer.toggleSelection(state, "b")
        state = MangaDetailReducer.toggleSort(state)

        assertEquals(setOf("b"), state.selectedUrls)
    }

    @Test
    fun `indirildi rozeti sourceId ve chapterUrl ikilisiyle eslesir`() {
        val downloaded = Chapter(
            id = 42L,
            folderId = 1L,
            title = "Bölüm",
            sourceUrl = null,
            pageCount = 1,
            status = "RAW",
            createdAt = 0L,
            sourceId = "pkg.a",
            mangaUrl = "https://fake.test/seri/1",
            chapterUrl = "https://fake.test/bolum/1",
        )
        val index = DownloadedChapterIndex(listOf(downloaded))

        val sameSource = MangaDetailReducer.chaptersLoaded(
            state = MangaDetailState(),
            info = MangaInfoUi(),
            chapters = listOf(chapter("https://fake.test/bolum/1")),
            downloadedIndex = index,
            sourceId = "pkg.a",
            canDownload = true,
        )
        assertEquals(42L, sameSource.chapters.single().downloadedChapterId)

        val otherSource = MangaDetailReducer.chaptersLoaded(
            state = MangaDetailState(),
            info = MangaInfoUi(),
            chapters = listOf(chapter("https://fake.test/bolum/1")),
            downloadedIndex = index,
            sourceId = "pkg.b",
            canDownload = true,
        )
        assertNull(otherSource.chapters.single().downloadedChapterId)
    }

    @Test
    fun `indirme tamamlaninca rozet guncellenir ve secim korunur`() {
        var state = loadedState(listOf(chapter("https://fake.test/bolum/1")))
        state = MangaDetailReducer.toggleSelection(state, "https://fake.test/bolum/1")

        val index = DownloadedChapterIndex(
            listOf(
                Chapter(
                    id = 9L,
                    folderId = 1L,
                    title = "Bölüm",
                    sourceUrl = null,
                    pageCount = 1,
                    status = "RAW",
                    createdAt = 0L,
                    sourceId = "pkg.test",
                    mangaUrl = "https://fake.test/seri/1",
                    chapterUrl = "https://fake.test/bolum/1",
                ),
            ),
        )
        state = MangaDetailReducer.downloadedChanged(state, index, "pkg.test")

        assertEquals(9L, state.chapters.single().downloadedChapterId)
        assertEquals(setOf("https://fake.test/bolum/1"), state.selectedUrls)
    }

    @Test
    fun `hata durumu tekrar denemeye hazirlanir`() {
        val failed = MangaDetailReducer.loadFailed(
            MangaDetailState(),
            com.example.panelceviri.ui.sourcebrowse.SourceBrowseError("HTTP 500"),
        )
        assertEquals(MangaDetailStatus.ERROR, failed.status)

        val retried = MangaDetailReducer.loadStarted(failed)
        assertEquals(MangaDetailStatus.LOADING, retried.status)
        assertNull(retried.error)
    }

    @Test
    fun `gecersiz tarih gosterilmez`() {
        assertNull(chapterDateText(0L))
        assertNull(chapterDateText(-5L))
        assertTrue(chapterDateText(1_700_000_000_000L) != null)
    }

    @Test
    fun `durum kodlari turkce etikete donusur`() {
        assertEquals("Devam ediyor", mangaStatusLabel(SManga.ONGOING))
        assertEquals("Tamamlandı", mangaStatusLabel(SManga.COMPLETED))
        assertEquals("Lisanslı", mangaStatusLabel(SManga.LICENSED))
        assertEquals("Yayını bitti", mangaStatusLabel(SManga.PUBLISHING_FINISHED))
        assertEquals("İptal edildi", mangaStatusLabel(SManga.CANCELLED))
        assertEquals("Ara verildi", mangaStatusLabel(SManga.ON_HIATUS))
        assertEquals("Bilinmiyor", mangaStatusLabel(SManga.UNKNOWN))
    }
}
