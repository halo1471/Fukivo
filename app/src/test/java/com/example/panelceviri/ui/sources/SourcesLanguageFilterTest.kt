package com.example.panelceviri.ui.sources

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.extension.ExtensionContentWarning
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.HostExtension
import com.example.panelceviri.extension.LibVersion
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourcesLanguageFilterTest {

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
        warning: ExtensionContentWarning = ExtensionContentWarning.SAFE,
        sources: List<Source>,
    ): HostExtension = HostExtension(
        name = pkg,
        pkgName = pkg,
        versionName = "1.0",
        versionCode = 1,
        libVersion = LibVersion(1, 6),
        contentWarning = warning,
        signatureHash = "hash",
        apkPath = "/tmp/a.apk",
        sources = sources,
    )

    private fun catalogWithLanguages(): List<HostExtension> = listOf(
        extension(
            "pkg.one",
            sources = listOf(
                source(1, "English", "en"),
                source(2, "Turkce", "tr"),
            ),
        ),
        extension(
            "pkg.two",
            sources = listOf(source(3, "Espanol", "es")),
        ),
        extension(
            "pkg.nsfw",
            warning = ExtensionContentWarning.NSFW,
            sources = listOf(source(4, "Yetiskin", "ja")),
        ),
    )

    private fun filter(
        extensions: List<HostExtension>,
        languageFilter: String? = null,
        showNsfw: Boolean = false,
    ): SourcesContent = SourceCatalog.filter(
        extensions = extensions,
        selectedLanguages = emptyMap(),
        favorites = emptySet(),
        showNsfw = showNsfw,
        query = "",
        favoritesOnly = false,
        languageFilter = languageFilter,
    )

    @Test
    fun `kullanilabilir diller NSFW sonrasi turetilir ve Tumude hepsi gorunur`() {
        val content = filter(catalogWithLanguages())
        // Varsayilan dil secimi yalniz en+tr uretir; es uzanti-secinine takilmadan
        // en azindan en ve tr listede olmali, ja NSFW gizliyken olmamali.
        assertTrue("en" in content.availableLanguages)
        assertTrue("tr" in content.availableLanguages)
        assertTrue("ja" !in content.availableLanguages)
        assertNull(content.selectedLanguage)
    }

    @Test
    fun `secili dil yalniz o dilin kaynaklarini gosterir`() {
        val content = filter(catalogWithLanguages(), languageFilter = "tr")
        assertEquals("tr", content.selectedLanguage)
        assertEquals(listOf("tr"), content.groups.map { it.language })
        assertEquals(listOf(2L), content.groups.flatMap { it.sources }.map { it.source.id })
    }

    @Test
    fun `bilinmeyen kayitli dil Tumune duser`() {
        val content = filter(catalogWithLanguages(), languageFilter = "xx")
        assertNull(content.selectedLanguage)
        assertEquals(
            listOf("en", "es", "tr"),
            content.groups.map { it.language },
        )
    }

    @Test
    fun `resolveLanguageFilter bos ve bilinmeyen degerleri Tumune cevirir`() {
        assertNull(resolveLanguageFilter(null, listOf("en")))
        assertNull(resolveLanguageFilter("  ", listOf("en")))
        assertNull(resolveLanguageFilter("de", listOf("en")))
        assertEquals("en", resolveLanguageFilter("en", listOf("en", "tr")))
    }

    @Test
    fun `dil filtresi kalici olarak saklanir ve temizlenebilir`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ExtensionSettingsStore(context)
        store.setSourcesLanguageFilter(null)
        assertNull(store.sourcesLanguageFilter.first())

        store.setSourcesLanguageFilter("tr")
        assertEquals("tr", store.sourcesLanguageFilter.first())

        store.setSourcesLanguageFilter(null)
        assertNull(store.sourcesLanguageFilter.first())
    }
}
