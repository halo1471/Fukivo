package com.example.panelceviri.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.domain.model.ReadingHistory
import com.example.panelceviri.domain.model.SourceChapterDraft
import com.example.panelceviri.domain.model.TrackedMangaDraft
import com.example.panelceviri.domain.repository.ReadingHistoryKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 8A repository entegrasyonu: gercek Room bellek ici DB uzerinde kategori
 * korumasi, yetim seri tasi ma, okunmamis sayisi, taban cizgisi bolumleri ve
 * gecmis tekille stirme/silme/temizleme.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrackedLibraryRepositoryTest {

    private lateinit var db: PanelCeviriDatabase
    private lateinit var tracked: TrackedLibraryRepositoryImpl
    private lateinit var history: ReadingHistoryRepositoryImpl

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tracked = TrackedLibraryRepositoryImpl(
            database = db,
            mangaDao = db.libraryMangaDao(),
            categoryDao = db.libraryCategoryDao(),
            chapterDao = db.sourceChapterDao(),
            historyDao = db.readingHistoryDao(),
        )
        history = ReadingHistoryRepositoryImpl(db.readingHistoryDao())
    }

    @After
    fun tearDown() = db.close()

    private fun draft(title: String = "Seri") = TrackedMangaDraft(
        sourceId = "pkg.test",
        sourceRuntimeId = 42L,
        mangaUrl = "https://x.test/manga",
        relativeUrl = "/manga",
        title = title,
    )

    private fun chapterDraft(n: Int) = SourceChapterDraft(
        chapterUrl = "https://x.test/ch/$n",
        relativeUrl = "/ch/$n",
        name = "Bölüm $n",
        chapterNumber = n.toFloat(),
        chapterMemo = """{"k":"v$n"}""",
    )

    @Test
    fun `ensureDefaultCategory Varsayilani olusturur ve tekrarinda ayni satiri doner`() = runBlocking {
        val first = tracked.ensureDefaultCategory()
        assertEquals("Varsayılan", first.name)
        assertTrue(first.isDefault)
        val second = tracked.ensureDefaultCategory()
        assertEquals(first.id, second.id)
        assertEquals(1, tracked.observeCategories().first().size)
    }

    @Test
    fun `Varsayilan kategori silinemez ve yeniden adlandirilamaz`() = runBlocking {
        val default = tracked.ensureDefaultCategory()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { tracked.deleteCategory(default.id) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { tracked.renameCategory(default.id, "Yeni") }
        }
        // Hala var.
        val categories = tracked.observeCategories().first()
        assertEquals(listOf("Varsayılan"), categories.map { it.name })
    }

    @Test
    fun `kategori silinince yetim seri ayni islemde Varsayilana tasinir`() = runBlocking {
        val default = tracked.ensureDefaultCategory()
        val favs = tracked.createCategory("Favoriler")
        val mangaId = tracked.addManga(draft(), setOf(favs.id))
        var card = tracked.getCardOnce(mangaId)
        assertNotNull(card)
        assertEquals(setOf(favs.id), card!!.categoryIds)

        tracked.deleteCategory(favs.id)

        card = tracked.getCardOnce(mangaId)
        assertNotNull(card)
        assertEquals(setOf(default.id), card!!.categoryIds)
        // Kategori artik yok.
        assertTrue(tracked.observeCategories().first().none { it.id == favs.id })
    }

    @Test
    fun `kategori secilmeden eklenirse Varsayilan atanir ve coklu kategori korunur`() = runBlocking {
        val default = tracked.ensureDefaultCategory()
        val mangaId = tracked.addManga(draft(), emptySet())
        assertEquals(setOf(default.id), tracked.getCardOnce(mangaId)!!.categoryIds)

        val a = tracked.createCategory("A")
        val b = tracked.createCategory("B")
        tracked.setCategories(mangaId, setOf(a.id, b.id))
        assertEquals(setOf(a.id, b.id), tracked.getCardOnce(mangaId)!!.categoryIds)

        // Bos secim tekrar Varsayilana dondurur.
        tracked.setCategories(mangaId, emptySet())
        assertEquals(setOf(default.id), tracked.getCardOnce(mangaId)!!.categoryIds)
    }

    @Test
    fun `okunmamis sayisi ve okunduye cevirme rozet degerini gunceller`() = runBlocking {
        tracked.ensureDefaultCategory()
        val mangaId = tracked.addManga(draft(), emptySet())
        val added = tracked.syncChapters(mangaId, listOf(chapterDraft(1), chapterDraft(2), chapterDraft(3)), discoveredAt = 0L)
        assertEquals(3, added)
        // Ayni bolumler tekrar senkronize edilince tekillik korunur, okundu durumu bozulmaz.
        assertEquals(0, tracked.syncChapters(mangaId, listOf(chapterDraft(1)), discoveredAt = 0L))

        var card = tracked.observeCards().first().single()
        assertEquals(3, card.unreadCount)

        tracked.setReadByUrls(mangaId, setOf("https://x.test/ch/1", "https://x.test/ch/2"), read = true)
        card = tracked.observeCards().first().single()
        assertEquals(1, card.unreadCount)

        val chapters = tracked.getChaptersOnce(mangaId)
        assertEquals("""{"k":"v1"}""", chapters.first { it.chapterUrl.endsWith("/1") }.chapterMemo)
        assertEquals(0L, chapters.first().discoveredAt)

        tracked.setReadForManga(mangaId, read = true)
        assertEquals(0, tracked.observeCards().first().single().unreadCount)
    }

    @Test
    fun `taban cizgisi bolumler guncelleme sayilmaz yeni kesfedilen sayilir`() = runBlocking {
        // addedAt = now() (impl icinde). Elle ileri tarihli kesif guncelleme olmali.
        tracked.ensureDefaultCategory()
        val mangaId = tracked.addManga(draft(), emptySet())
        tracked.syncChapters(mangaId, listOf(chapterDraft(1)), discoveredAt = 0L)
        assertTrue(tracked.observeUpdates().first().isEmpty())

        tracked.syncChapters(mangaId, listOf(chapterDraft(2)), discoveredAt = System.currentTimeMillis() + 60_000L)
        val updates = tracked.observeUpdates().first()
        assertEquals(1, updates.size)
        assertEquals("Bölüm 2", updates.single().chapter.name)
    }

    @Test
    fun `gecmis ayni bolum icin tek satir tutar silme ve temizleme calisir`() = runBlocking {
        val key = ReadingHistoryKey.forChapter("pkg.test", "https://x.test/ch/1", null)
        val base = ReadingHistory(
            id = 0,
            entryKey = key,
            isLocal = false,
            sourceId = "pkg.test",
            sourceRuntimeId = 42L,
            mangaUrl = "https://x.test/manga",
            chapterUrl = "https://x.test/ch/1",
            relativeUrl = "/ch/1",
            mangaTitle = "Seri",
            chapterName = "Bölüm 1",
            chapterMemo = """{"k":"v"}""",
            lastPageIndex = 2,
            pageCount = 10,
            readAt = 100L,
        )
        history.record(base)
        // Ayni bolumun yerel okumasi ayni anahtarla tek satira indirgenir.
        history.record(base.copy(isLocal = true, chapterId = null, lastPageIndex = 7, readAt = 200L))
        val all = history.getAllOnce()
        assertEquals(1, all.size)
        assertEquals(7, all.single().lastPageIndex)
        assertEquals(200L, all.single().readAt)

        val secondKey = ReadingHistoryKey.forChapter("pkg.test", "https://x.test/ch/2", null)
        history.record(base.copy(entryKey = secondKey, chapterUrl = "https://x.test/ch/2", chapterName = "Bölüm 2", readAt = 300L))
        assertEquals(2, history.getAllOnce().size)

        val firstId = history.getAllOnce().single { it.chapterName == "Bölüm 1" }.id
        history.delete(firstId)
        val remaining = history.getAllOnce()
        assertEquals(1, remaining.size)
        assertEquals("Bölüm 2", remaining.single().chapterName)

        history.clear()
        assertTrue(history.getAllOnce().isEmpty())
        assertFalse(history.observeAll().first().any())
    }
}
