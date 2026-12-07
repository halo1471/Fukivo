package com.example.panelceviri.ui.sources

import com.example.panelceviri.extension.ExtensionContentWarning
import com.example.panelceviri.extension.ExtensionFailureReason
import com.example.panelceviri.extension.HostExtension
import com.example.panelceviri.extension.LibVersion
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

class SourceCatalogTest {

    private fun source(id: Long, name: String, lang: String): Source =
        object : Source {
            override val id: Long = id
            override val name: String = name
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

    private fun extension(
        pkg: String,
        name: String = pkg,
        warning: ExtensionContentWarning = ExtensionContentWarning.SAFE,
        sources: List<Source>,
        failureReason: ExtensionFailureReason? = null,
    ): HostExtension = HostExtension(
        name = name,
        pkgName = pkg,
        versionName = "1.0",
        versionCode = 1,
        libVersion = LibVersion(1, 6),
        contentWarning = warning,
        signatureHash = "hash",
        apkPath = "/tmp/a.apk",
        sources = sources,
        failureReason = failureReason,
    )

    private fun filter(
        extensions: List<HostExtension>,
        selectedLanguages: Map<String, Set<String>> = emptyMap(),
        favorites: Set<String> = emptySet(),
        showNsfw: Boolean = false,
        query: String = "",
        favoritesOnly: Boolean = false,
    ): SourcesContent = SourceCatalog.filter(
        extensions = extensions,
        selectedLanguages = selectedLanguages,
        favorites = favorites,
        showNsfw = showNsfw,
        query = query,
        favoritesOnly = favoritesOnly,
    )

    @Test
    fun `varsayilan dil secimi tr ve en uygulanir`() {
        val extension = extension(
            "pkg.one",
            sources = listOf(
                source(1, "English", "en"),
                source(2, "Turkce", "tr"),
                source(3, "Espanol", "es"),
            ),
        )

        val content = filter(listOf(extension))

        assertEquals(listOf("en", "tr"), content.groups.map { it.language })
        assertEquals(2, content.groups.sumOf { it.sources.size })
    }

    @Test
    fun `eklenti icin kayitli dil secimi kullanilir`() {
        val extension = extension(
            "pkg.one",
            sources = listOf(
                source(1, "English", "en"),
                source(3, "Espanol", "es"),
            ),
        )

        val content = filter(listOf(extension), selectedLanguages = mapOf("pkg.one" to setOf("es")))

        assertEquals(listOf("es"), content.groups.map { it.language })
    }

    @Test
    fun `nsfw varsayilan gizli ve sayilir`() {
        val nsfw = extension(
            "pkg.nsfw",
            warning = ExtensionContentWarning.NSFW,
            sources = listOf(source(10, "NSFW Kaynak", "en")),
        )
        val safe = extension("pkg.safe", sources = listOf(source(11, "Safe", "en")))

        val content = filter(listOf(nsfw, safe))

        assertEquals(1, content.hiddenByNsfw)
        assertEquals(listOf(11L), content.groups.flatMap { it.sources }.map { it.source.id })
    }

    @Test
    fun `nsfw anahtari acilinca gizli kaynak gorunur`() {
        val nsfw = extension(
            "pkg.nsfw",
            warning = ExtensionContentWarning.NSFW,
            sources = listOf(source(10, "NSFW Kaynak", "en")),
        )

        val content = filter(listOf(nsfw), showNsfw = true)

        assertEquals(0, content.hiddenByNsfw)
        assertEquals(1, content.groups.sumOf { it.sources.size })
    }

    @Test
    fun `mixed varsayilan olarak gorunur`() {
        val mixed = extension(
            "pkg.mixed",
            warning = ExtensionContentWarning.MIXED,
            sources = listOf(source(12, "Mixed", "en")),
        )

        val content = filter(listOf(mixed))

        assertEquals(0, content.hiddenByNsfw)
        assertEquals(1, content.groups.sumOf { it.sources.size })
    }

    @Test
    fun `arama kaynak adi uzanti adi ve dilde eslesir`() {
        val extension = extension(
            "pkg.one",
            name = "Manhwa Deposu",
            sources = listOf(
                source(1, "Cool Kaynak", "en"),
                source(2, "Baska", "tr"),
            ),
        )

        assertEquals(1, filter(listOf(extension), query = "cool").groups.sumOf { it.sources.size })
        // Uzanti adi eslesmesi eklentinin tum kaynaklarini getirir.
        assertEquals(2, filter(listOf(extension), query = "deposu").groups.sumOf { it.sources.size })
        assertEquals(1, filter(listOf(extension), query = "tr").groups.sumOf { it.sources.size })
    }

    @Test
    fun `favori filtresi yalniz favorileri gosterir`() {
        val extension = extension(
            "pkg.one",
            sources = listOf(source(1, "Bir", "en"), source(2, "Iki", "en")),
        )

        val content = filter(
            listOf(extension),
            favorites = setOf("pkg.one#2"),
            favoritesOnly = true,
        )

        assertEquals(listOf(2L), content.groups.flatMap { it.sources }.map { it.source.id })
    }

    @Test
    fun `kaynaklar dile gore gruplanir ve uzanti sirasi korunur`() {
        val first = extension("pkg.a", sources = listOf(source(1, "A1", "en"), source(2, "A2", "tr")))
        val second = extension("pkg.b", sources = listOf(source(3, "B1", "en")))

        val content = filter(listOf(first, second))

        assertEquals(listOf("en", "tr"), content.groups.map { it.language })
        assertEquals(listOf(1L, 3L), content.groups.first().sources.map { it.source.id })
    }

    @Test
    fun `yuklenemeyen uzantinin kaynaklari listelenmez`() {
        val broken = extension(
            "pkg.broken",
            sources = listOf(source(1, "Kaynak", "en")),
            failureReason = ExtensionFailureReason.LOAD_ERROR,
        )

        val content = filter(listOf(broken))

        assertTrue(content.isEmpty)
    }
}
