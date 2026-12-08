package com.example.panelceviri.ui.mangadetail

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaDetailLoaderTest {

    @Test
    fun `detay ve bolumler mutlak adreslerle yuklenir`() = runBlocking {
        val details = SManga.create().apply {
            url = "/seri/1"
            title = "Seri"
            author = "Yazar"
            artist = "Çizer"
            status = SManga.ONGOING
            description = "Açıklama"
            genre = "Aksiyon, Dram"
            thumbnail_url = "https://cdn.test/1.jpg"
        }
        val chapters = listOf(
            SChapter.create().apply {
                url = "/bolum/1"
                name = "Bölüm 1"
                date_upload = 100L
                scanlator = "Grup"
                chapter_number = 1f
            },
        )
        val source = FakeDetailHttpSource(SMangaUpdate(details, chapters))

        val loaded = MangaDetailLoader.load(
            source = source,
            mangaUrl = "/seri/1",
            initialTitle = "Başlangıç",
            initialThumbnailUrl = "https://cdn.test/thumb.jpg",
        )

        assertEquals("https://fake.test/seri/1", loaded.mangaUrl)
        assertEquals("Seri", loaded.info.title)
        assertEquals("Yazar", loaded.info.author)
        assertEquals("Çizer", loaded.info.artist)
        assertEquals(listOf("Aksiyon", "Dram"), loaded.info.genres)
        assertEquals("Devam ediyor", loaded.info.statusLabel)

        val chapter = loaded.chapters.single()
        assertEquals("https://fake.test/bolum/1", chapter.ui.absoluteUrl)
        assertEquals("/bolum/1", chapter.ui.relativeUrl)
        assertEquals("Grup", chapter.ui.scanlator)
        assertEquals(100L, chapter.ui.dateUpload)

        assertTrue(source.fetchDetails)
        assertTrue(source.fetchChapters)
    }

    @Test
    fun `bos detay alanlari baslangic degerlerini korur`() = runBlocking {
        val details = SManga.create()
        val source = FakePlainSource(SMangaUpdate(details, emptyList()))

        val loaded = MangaDetailLoader.load(
            source = source,
            mangaUrl = "/seri/1",
            initialTitle = "Başlangıç",
            initialThumbnailUrl = "https://cdn.test/t.jpg",
        )

        assertEquals("/seri/1", loaded.mangaUrl)
        assertEquals("Başlangıç", loaded.info.title)
        assertEquals("https://cdn.test/t.jpg", loaded.info.thumbnailUrl)
    }

    @Test
    fun `baslangic basligi bossa adres kullanilir`() = runBlocking {
        val details = SManga.create().apply { url = "/seri/1" }
        val source = FakePlainSource(SMangaUpdate(details, emptyList()))

        val loaded = MangaDetailLoader.load(
            source = source,
            mangaUrl = "/seri/1",
            initialTitle = "",
            initialThumbnailUrl = null,
        )

        assertEquals("/seri/1", loaded.info.title)
    }

    @Test
    fun `122 bolum hicbiri atilmadan loaderdan gecer`() = runBlocking {
        val details = SManga.create().apply {
            url = "/seri/1"
            title = "Seri"
        }
        val chapters = (1..122).map { number ->
            SChapter.create().apply {
                url = "/bolum/$number"
                name = "Chapter $number"
                chapter_number = number.toFloat()
                scanlator = if (number % 2 == 0) "FansubA" else "FansubB"
                date_upload = number.toLong()
            }
        }
        val source = FakeDetailHttpSource(SMangaUpdate(details, chapters))

        val loaded = MangaDetailLoader.load(
            source = source,
            mangaUrl = "/seri/1",
            initialTitle = "Başlangıç",
            initialThumbnailUrl = null,
        )

        assertEquals(122, loaded.chapters.size)
        assertEquals(chapters.size, loaded.chapters.map { it.ui.absoluteUrl }.toSet().size)
    }

    private class FakeDetailHttpSource(
        private val update: SMangaUpdate,
    ) : HttpSource() {
        override val name: String = "Fake"
        override val lang: String = "en"
        override val baseUrl: String = "https://fake.test"
        override val supportsLatest: Boolean = true

        var fetchDetails: Boolean = false
            private set
        var fetchChapters: Boolean = false
            private set

        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean,
        ): SMangaUpdate {
            this.fetchDetails = fetchDetails
            this.fetchChapters = fetchChapters
            return update
        }

        override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()

        override fun getMangaUrl(manga: SManga): String = baseUrl + manga.url

        override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url
    }

    private class FakePlainSource(
        private val update: SMangaUpdate,
    ) : Source {
        override val id: Long = 1L
        override val name: String = "Fake"
        override val lang: String = "en"
        override val supportsLatest: Boolean = false

        override fun getFilterList(): FilterList = FilterList()

        override suspend fun getPopularManga(page: Int): MangasPage =
            throw UnsupportedOperationException()

        override suspend fun getLatestUpdates(page: Int): MangasPage =
            throw UnsupportedOperationException()

        override suspend fun getSearchManga(
            page: Int,
            query: String,
            filters: FilterList,
        ): MangasPage = throw UnsupportedOperationException()

        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean,
        ): SMangaUpdate = update

        override suspend fun getPageList(chapter: SChapter): List<Page> =
            throw UnsupportedOperationException()
    }
}
