package com.example.panelceviri.extension

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionLanguagesTest {

    private fun source(lang: String, id: Long = lang.hashCode().toLong()): Source =
        object : Source {
            override val id: Long = id
            override val name: String = "Kaynak $lang"
            override val lang: String = lang
            override val supportsLatest: Boolean = false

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
            ): SMangaUpdate = throw UnsupportedOperationException()

            override suspend fun getPageList(chapter: SChapter): List<Page> =
                throw UnsupportedOperationException()
        }

    @Test
    fun `diller normalize edilir ve tekillestirilir`() {
        val sources = listOf(
            source("en"),
            source(" EN "),
            source(""),
            source("tr"),
        )

        assertEquals(listOf("en", "all", "tr"), ExtensionLanguages.languagesOf(sources))
    }

    @Test
    fun `dil basina kaynak sayisi sayilir`() {
        val sources = listOf(source("en"), source("EN"), source("tr"), source(""))

        assertEquals(
            mapOf("en" to 2, "tr" to 1, "all" to 1),
            ExtensionLanguages.sourceCounts(sources),
        )
    }

    @Test
    fun `varsayilan secim tr ve en birlikte`() {
        assertEquals(
            setOf("tr", "en"),
            ExtensionLanguages.defaultSelection(listOf("all", "en", "es", "tr")),
        )
    }

    @Test
    fun `varsayilan secim yalniz en`() {
        assertEquals(setOf("en"), ExtensionLanguages.defaultSelection(listOf("all", "en", "es")))
    }

    @Test
    fun `varsayilan secim yalniz tr`() {
        assertEquals(setOf("tr"), ExtensionLanguages.defaultSelection(listOf("tr", "es")))
    }

    @Test
    fun `tr ve en yoksa all secilir`() {
        assertEquals(setOf("all"), ExtensionLanguages.defaultSelection(listOf("es", "all", "fr")))
    }

    @Test
    fun `all da yoksa ilk dil secilir`() {
        assertEquals(setOf("es"), ExtensionLanguages.defaultSelection(listOf("es", "fr")))
    }

    @Test
    fun `bos dil listesinde secim bostur`() {
        assertTrue(ExtensionLanguages.defaultSelection(emptyList()).isEmpty())
        assertTrue(ExtensionLanguages.resolveSelection(setOf("en"), emptyList()).isEmpty())
    }

    @Test
    fun `kayit yoksa varsayilan kullanilir`() {
        assertEquals(
            setOf("tr", "en"),
            ExtensionLanguages.resolveSelection(null, listOf("en", "tr", "es")),
        )
    }

    @Test
    fun `gecerli kayitli secim korunur`() {
        assertEquals(
            setOf("es"),
            ExtensionLanguages.resolveSelection(setOf("es"), listOf("es", "fr")),
        )
    }

    @Test
    fun `gecersiz kayitli diller ayiklanir`() {
        assertEquals(
            setOf("en"),
            ExtensionLanguages.resolveSelection(setOf("en", "es"), listOf("en", "tr")),
        )
    }

    @Test
    fun `tum kayitli diller gecersizse varsayilana donulur`() {
        assertEquals(
            setOf("tr", "en"),
            ExtensionLanguages.resolveSelection(setOf("xx"), listOf("en", "tr")),
        )
    }

    @Test
    fun `kayitli dil buyuk harf olsa da eslesir`() {
        assertEquals(
            setOf("en"),
            ExtensionLanguages.resolveSelection(setOf("EN"), listOf("en", "tr")),
        )
    }

    @Test
    fun `yalniz secili dillerin kaynaklari doner ve sira korunur`() {
        val sources = listOf(
            source("en", id = 1),
            source("tr", id = 2),
            source("en", id = 3),
            source("all", id = 4),
        )

        val filtered = ExtensionLanguages.filterSources(sources, setOf("en"))

        assertEquals(listOf(1L, 3L), filtered.map { it.id })
    }

    @Test
    fun `all secilince yalniz all kaynagi doner`() {
        val sources = listOf(source("en", id = 1), source("all", id = 4))

        val filtered = ExtensionLanguages.filterSources(sources, setOf("all"))

        assertEquals(listOf(4L), filtered.map { it.id })
    }

    @Test
    fun `secim bos ise filtre uygulanmaz`() {
        val sources = listOf(source("en", id = 1), source("tr", id = 2))

        assertEquals(sources, ExtensionLanguages.filterSources(sources, emptySet()))
    }

    @Test
    fun `filtre buyuk harf duyarsizdir`() {
        val sources = listOf(source("EN", id = 1))

        assertEquals(
            listOf(1L),
            ExtensionLanguages.filterSources(sources, setOf("en")).map { it.id },
        )
    }

    @Test
    fun `dil eklenir ve cikarilir`() {
        assertEquals(
            setOf("en", "tr"),
            ExtensionLanguages.toggle(setOf("en"), "tr"),
        )
        assertEquals(
            setOf("en"),
            ExtensionLanguages.toggle(setOf("en", "tr"), "tr"),
        )
    }

    @Test
    fun `son secili dil kaldirilamaz`() {
        assertEquals(
            setOf("en"),
            ExtensionLanguages.toggle(setOf("en"), "en"),
        )
    }

    @Test
    fun `toggle giris degerini normalize eder`() {
        assertEquals(
            setOf("en", "tr"),
            ExtensionLanguages.toggle(setOf("en"), " TR "),
        )
    }
}
