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
        scanlator: String? = null,
    ) = ChapterUi(
        relativeUrl = absoluteUrl,
        absoluteUrl = absoluteUrl,
        name = name,
        dateUpload = dateUpload,
        scanlator = scanlator,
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
    fun `65 66 67 68 karisik tarih ve numara numara onceligine gore siralanir`() {
        val chapters = listOf(
            chapter("c67", chapterNumber = 67f, dateUpload = 4_000L),
            chapter("c68", chapterNumber = 68f, dateUpload = 1_000L),
            chapter("c65-a", chapterNumber = 65f, dateUpload = 3_500L),
            chapter("c65-b", chapterNumber = 65f, dateUpload = 3_000L),
            chapter("c66", chapterNumber = 66f, dateUpload = 2_000L),
        )

        val descending = sortChapters(chapters, descending = true).map { it.absoluteUrl }
        val ascending = sortChapters(chapters, descending = false).map { it.absoluteUrl }

        assertEquals(listOf("c68", "c67", "c66", "c65-a", "c65-b"), descending)
        assertEquals(listOf("c65-b", "c65-a", "c66", "c67", "c68"), ascending)
    }

    @Test
    fun `chapter numarasi tarihten oncelikli`() {
        val state = loadedState(
            listOf(
                chapter("numara-1-yeni-tarih", chapterNumber = 1f, dateUpload = 10_000L),
                chapter("numara-2-eski-tarih", chapterNumber = 2f, dateUpload = 1L),
            ),
        )

        assertEquals(listOf("numara-2-eski-tarih", "numara-1-yeni-tarih"), state.chapters.map { it.absoluteUrl })
    }

    @Test
    fun `122 bolum hicbiri atilmadan siralanir`() {
        val chapters = (1..122).map { number ->
            chapter(
                absoluteUrl = "c$number",
                chapterNumber = number.toFloat(),
                dateUpload = if (number % 3 == 0) 0L else number.toLong(),
                scanlator = if (number % 4 == 0) null else "G${number % 3}",
            )
        }

        val state = loadedState(chapters.shuffled(java.util.Random(42)))

        assertEquals(122, state.chapters.size)
        assertEquals(chapters.map { it.absoluteUrl }.toSet(), state.chapters.map { it.absoluteUrl }.toSet())
        val restored = MangaDetailReducer.toggleSort(state)
        assertEquals(122, restored.chapters.size)
        assertEquals(chapters.map { it.absoluteUrl }.toSet(), restored.chapters.map { it.absoluteUrl }.toSet())
    }

    @Test
    fun `numarali ve numarasiz karisik TimSort kesin toplam sira ile calisir`() {
        val chapters = (0 until 512).map { index ->
            chapter(
                absoluteUrl = "c$index",
                dateUpload = when (index % 5) {
                    0 -> 0L
                    1 -> 1L
                    else -> ((index * 17) % 997 + 1).toLong()
                },
                chapterNumber = when {
                    index % 3 == 0 -> -1f
                    index % 17 == 0 -> Float.NaN
                    else -> (index % 50 + 1).toFloat()
                },
            )
        }.shuffled(java.util.Random(42))

        val sortedAscending = sortChapters(chapters, descending = false)
        val sortedDescending = sortChapters(chapters, descending = true)

        assertEquals(chapters.size, sortedAscending.size)
        assertEquals(chapters.map { it.absoluteUrl }.toSet(), sortedAscending.map { it.absoluteUrl }.toSet())
        assertEquals(chapters.size, sortedDescending.size)
        assertEquals(chapters.map { it.absoluteUrl }.toSet(), sortedDescending.map { it.absoluteUrl }.toSet())
    }

    @Test
    fun `numarali grup once numarasizda gecerli tarih olanlar once gelir`() {
        val chapters = listOf(
            chapter("numarasiz-gecersiz-once", dateUpload = 0L),
            chapter("numarasiz-gecerli", dateUpload = 100L),
            chapter("numarasiz-gecerli-daha-yeni", dateUpload = 200L),
            chapter("numarali", chapterNumber = 1f, dateUpload = 0L),
        )

        val ascending = sortChapters(chapters, descending = false).map { it.absoluteUrl }
        val descending = sortChapters(chapters, descending = true).map { it.absoluteUrl }

        assertEquals(
            listOf(
                "numarali",
                "numarasiz-gecerli",
                "numarasiz-gecerli-daha-yeni",
                "numarasiz-gecersiz-once",
            ),
            ascending,
        )
        assertEquals(listOf("numarali"), descending.take(1))
    }

    @Test
    fun `orijinal sira esit siralama anahtarlarinda korunur`() {
        val chapters = listOf(
            chapter("ilk", chapterNumber = 1f, dateUpload = 100L),
            chapter("ikinci", chapterNumber = 1f, dateUpload = 100L),
            chapter("ucuncu", chapterNumber = 1f, dateUpload = 100L),
        )

        val ascending = sortChapters(chapters, descending = false).map { it.absoluteUrl }
        val descending = sortChapters(chapters, descending = true).map { it.absoluteUrl }

        assertEquals(listOf("ilk", "ikinci", "ucuncu"), ascending)
        assertEquals(listOf("ilk", "ikinci", "ucuncu"), descending)
    }

    @Test
    fun `fansub scanlator gruplari trim case insensitive sayi ve Belirtilmemis`() {
        val chapters = listOf(
            chapter("fansuba-1", scanlator = "FansubA"),
            chapter("fansuba-2", scanlator = " fansuba "),
            chapter("fansubb-1", scanlator = "FansubB"),
            chapter("fansubb-2", scanlator = "FANSUBB"),
            chapter("unknown", scanlator = "Unknown"),
            chapter("blank", scanlator = ""),
            chapter("space", scanlator = "   "),
            chapter("null", scanlator = null),
        )

        val options = scanlatorOptions(chapters)
        val byKey = options.associateBy { it.key }

        assertEquals(
            listOf("fansuba", "fansubb", "unknown", UNSPECIFIED_SCANLATOR_KEY),
            options.map { it.key },
        )
        assertEquals(2, byKey.getValue("fansuba").count)
        assertEquals(2, byKey.getValue("fansubb").count)
        assertEquals(1, byKey.getValue("unknown").count)
        assertEquals(3, byKey.getValue(UNSPECIFIED_SCANLATOR_KEY).count)
        assertEquals("FansubA", byKey.getValue("fansuba").label)
        assertEquals("FansubB", byKey.getValue("fansubb").label)
        assertEquals("Unknown", byKey.getValue("unknown").label)
        assertEquals(UNSPECIFIED_SCANLATOR, byKey.getValue(UNSPECIFIED_SCANLATOR_KEY).label)
        assertEquals(UNSPECIFIED_SCANLATOR_KEY, options.last().key)
        assertTrue(UNSPECIFIED_SCANLATOR_KEY != "unknown")
    }

    @Test
    fun `scanlatorKey trim buyuk kucuk harf ve Belirtilmemiş`() {
        assertEquals("fansubb", scanlatorKey(" FansubB "))
        assertEquals("fansubb", scanlatorKey("FANSUBB"))
        assertEquals("fansubb", scanlatorKey("fansubb"))
        assertEquals("unknown", scanlatorKey("Unknown"))
        assertEquals(UNSPECIFIED_SCANLATOR_KEY, scanlatorKey(null))
        assertEquals(UNSPECIFIED_SCANLATOR_KEY, scanlatorKey(""))
        assertEquals(UNSPECIFIED_SCANLATOR_KEY, scanlatorKey("   "))
    }

    @Test
    fun `fansub multi secim filtreler ve Belirtilmemiş ayrilir`() {
        val chapters = listOf(
            chapter("a", scanlator = "FansubA"),
            chapter("b", scanlator = "FansubB"),
            chapter("c", scanlator = "FansubB"),
            chapter("d", scanlator = null),
            chapter("e", scanlator = "   "),
        )
        val state = loadedState(chapters)

        val selected = MangaDetailReducer.scanlatorFilterChanged(
            state,
            setOf(scanlatorKey("FansubB"), UNSPECIFIED_SCANLATOR_KEY),
        )
        assertEquals(setOf("b", "c", "d", "e"), visibleChapters(selected).map { it.absoluteUrl }.toSet())
        assertEquals(4, visibleChapters(selected).size)

        val addedFansubA = MangaDetailReducer.toggleScanlator(selected, scanlatorKey("FansubA"))
        assertEquals(setOf("a", "b", "c", "d", "e"), visibleChapters(addedFansubA).map { it.absoluteUrl }.toSet())
        val removedFansubB = MangaDetailReducer.toggleScanlator(addedFansubA, scanlatorKey("FansubB"))
        assertEquals(setOf("a", "d", "e"), visibleChapters(removedFansubB).map { it.absoluteUrl }.toSet())

        val cleared = MangaDetailReducer.clearScanlatorFilter(addedFansubA)
        assertEquals(5, visibleChapters(cleared).size)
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
    fun `tumunu sec yalnizca gorunur filtrelenmis bolumleri replace eder`() {
        val chapters = listOf(
            chapter("a1", scanlator = "FansubA"),
            chapter("a2", scanlator = "FansubA"),
            chapter("b1", scanlator = "FansubB"),
            chapter("b2", scanlator = "FansubB"),
            chapter("x", scanlator = null),
        )
        val state = loadedState(chapters)
        val fansubA = scanlatorKey("FansubA")
        val filtered = MangaDetailReducer.scanlatorFilterChanged(state, setOf(fansubA))

        val selected = MangaDetailReducer.selectAll(filtered)

        assertEquals(setOf("a1", "a2"), selected.selectedUrls)
        assertEquals(setOf("a1", "a2"), visibleChapters(selected).map { it.absoluteUrl }.toSet())

        val replacement = MangaDetailReducer.selectAll(
            filtered.copy(selectedUrls = setOf("a1", "b1", "x")),
        )
        assertEquals(setOf("a1", "a2"), replacement.selectedUrls)
    }

    @Test
    fun `filtre degisimi gizlenen secili bolumleri selectedUrls ten cikarir`() {
        val chapters = listOf(
            chapter("a1", scanlator = "FansubA"),
            chapter("a2", scanlator = "FansubA"),
            chapter("b1", scanlator = "FansubB"),
            chapter("x", scanlator = null),
        )
        val state = loadedState(chapters)
        val allSelected = MangaDetailReducer.selectAll(state)
        assertEquals(4, allSelected.selectedUrls.size)

        val onlyFansubA = MangaDetailReducer.scanlatorFilterChanged(
            allSelected,
            setOf(scanlatorKey("FansubA")),
        )
        assertEquals(setOf("a1", "a2"), onlyFansubA.selectedUrls)

        val explicitlyFansubB = MangaDetailReducer.scanlatorFilterChanged(
            allSelected,
            setOf(scanlatorKey("FansubB")),
        )
        assertEquals(setOf("b1"), explicitlyFansubB.selectedUrls)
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

    @Test
    fun `indirilmemi sectir indirilmis bolumleri tutmaz`() {
        val state = MangaDetailReducer.chaptersLoaded(
            state = MangaDetailState(initialTitle = "Seri"),
            info = MangaInfoUi(title = "Seri"),
            chapters = listOf(
                chapter("https://fake.test/bolum/1", scanlator = "FansubA"),
                chapter("https://fake.test/bolum/2", scanlator = "FansubA"),
                chapter("https://fake.test/bolum/3", scanlator = "FansubB"),
            ),
            downloadedIndex = DownloadedChapterIndex(
                listOf(
                    Chapter(
                        id = 7L,
                        folderId = 1L,
                        title = "Bölüm 2",
                        sourceUrl = null,
                        pageCount = 1,
                        status = "RAW",
                        createdAt = 0L,
                        sourceId = "pkg.test",
                        mangaUrl = "https://fake.test/seri/2",
                        chapterUrl = "https://fake.test/bolum/2",
                    ),
                ),
            ),
            sourceId = "pkg.test",
            canDownload = true,
        )

        val fansubA = scanlatorKey("FansubA")
        val filtered = MangaDetailReducer.scanlatorFilterChanged(state, setOf(fansubA))
        val selected = MangaDetailReducer.selectUndownloaded(filtered)
        assertEquals(setOf("https://fake.test/bolum/1"), selected.selectedUrls)
    }
}
