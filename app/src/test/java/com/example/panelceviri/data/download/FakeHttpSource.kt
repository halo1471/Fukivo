package com.example.panelceviri.data.download

import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource

/**
 * Ag yapmadan calisan sahte kaynak. Yalnizca cagrilan metotlari izler;
 * `HttpSource`'in ag gerektiren varsayilanlari kullanilmaz.
 */
class FakeHttpSource(
    override val name: String = "Fake",
    override val lang: String = "en",
    override val baseUrl: String = "https://fake.test",
    private val pages: List<Page> = emptyList(),
) : HttpSource() {

    override val supportsLatest: Boolean = true

    var imageUrlCalls: Int = 0
        private set

    override suspend fun getPageList(chapter: SChapter): List<Page> = pages

    override suspend fun getImageUrl(page: Page): String {
        imageUrlCalls += 1
        return "$baseUrl/img/${page.index}"
    }

    override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url

    override fun getMangaUrl(manga: SManga): String = baseUrl + manga.url
}
