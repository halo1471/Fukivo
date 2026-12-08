package com.example.panelceviri.ui.mangadetail

import android.util.Log
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource

/** Yuklenen bir bolum: UI modeli + eklentiye geri verilecek orijinal nesne. */
data class LoadedChapter(
    val ui: ChapterUi,
    val chapter: SChapter,
)

data class LoadedDetail(
    val manga: SManga,
    /** Kaydedilecek/izlenecek mutlak seri adresi. */
    val mangaUrl: String,
    val info: MangaInfoUi,
    val chapters: List<LoadedChapter>,
)

/**
 * Seri detayini ve bolum listesini `:source-api`'nin gercek toplu metodu
 * `getMangaUpdate` ile yukler.
 *
 * Bazi eklentiler detay donusunde `url`, `title` veya `thumbnail_url`
 * alanlarini bos birakabilir; bu durumda navigasyondan gelen baslangic
 * degerleri korunur.
 */
object MangaDetailLoader {

    private const val DIAG_TAG = "MangaDetailDiag"

    suspend fun load(
        source: Source,
        mangaUrl: String,
        initialTitle: String,
        initialThumbnailUrl: String?,
    ): LoadedDetail {
        val seed = SManga.create().apply {
            url = mangaUrl
            title = initialTitle
            thumbnail_url = initialThumbnailUrl
        }

        val update = source.getMangaUpdate(
            manga = seed,
            chapters = emptyList(),
            fetchDetails = true,
            fetchChapters = true,
        )
        logChapterDiagnostics(update.chapters)

        val details = update.manga

        // Bazi eklentiler alanlari bos birakabilir; `url`/`title` lateinit
        // oldugu icin dogrudan okumak istisna atabilir. Guvenli okuyup
        // baslangic degerleriyle tamamliyoruz.
        val resolvedUrl = details.safeUrl().takeIf { it.isNotBlank() } ?: mangaUrl
        val resolvedTitle = details.safeTitle().takeIf { it.isNotBlank() }
            ?: initialTitle.ifBlank { mangaUrl }
        details.url = resolvedUrl
        details.title = resolvedTitle
        if (details.thumbnail_url.isNullOrBlank()) details.thumbnail_url = initialThumbnailUrl

        val httpSource = source as? HttpSource
        val absoluteMangaUrl = httpSource?.absoluteMangaUrl(details) ?: resolvedUrl

        val chapters = update.chapters.map { chapter ->
            val relativeUrl = runCatching { chapter.url }.getOrNull().orEmpty()
            val name = runCatching { chapter.name }.getOrNull().orEmpty()
            LoadedChapter(
                ui = ChapterUi(
                    relativeUrl = relativeUrl,
                    absoluteUrl = httpSource?.absoluteChapterUrl(chapter) ?: relativeUrl,
                    name = name.ifBlank { "Bölüm" },
                    dateUpload = chapter.date_upload,
                    scanlator = chapter.scanlator?.takeIf { it.isNotBlank() },
                    chapterNumber = chapter.chapter_number,
                ),
                chapter = chapter,
            )
        }

        val info = MangaInfoUi(
            title = resolvedTitle,
            author = details.author?.takeIf { it.isNotBlank() },
            artist = details.artist?.takeIf { it.isNotBlank() },
            statusLabel = mangaStatusLabel(details.status),
            description = details.description?.takeIf { it.isNotBlank() },
            genres = runCatching { details.getGenres() }.getOrNull().orEmpty(),
            thumbnailUrl = details.thumbnail_url?.takeIf { it.isNotBlank() },
        )

        return LoadedDetail(
            manga = details,
            mangaUrl = absoluteMangaUrl,
            info = info,
            chapters = chapters,
        )
    }

    /** Yalnizca sayisal bolum listesi ozeti; URL/baslik/seri verisi loglanmaz. */
    private fun logChapterDiagnostics(chapters: List<SChapter>) {
        val rawCount = chapters.size
        val uniqueUrlCount = chapters.mapNotNull { chapter ->
            runCatching { chapter.url }.getOrNull()
        }.toSet().size
        val validNumbers = chapters.mapNotNull { chapter ->
            runCatching { chapter.chapter_number }.getOrNull()
                ?.takeIf { number -> number >= 0f && !number.isNaN() }
        }
        val minNumber = validNumbers.minOrNull()?.toString() ?: "-"
        val maxNumber = validNumbers.maxOrNull()?.toString() ?: "-"

        runCatching {
            Log.d(
                DIAG_TAG,
                "rawCount=$rawCount uniqueUrlCount=$uniqueUrlCount " +
                    "minNumber=$minNumber maxNumber=$maxNumber",
            )
        }
    }
}

private fun HttpSource.absoluteMangaUrl(manga: SManga): String =
    runCatching { getMangaUrl(manga) }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: resolveUrl(baseUrl, manga.safeUrl())

private fun HttpSource.absoluteChapterUrl(chapter: SChapter): String =
    runCatching { getChapterUrl(chapter) }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: resolveUrl(baseUrl, runCatching { chapter.url }.getOrNull().orEmpty())

private fun SManga.safeUrl(): String = runCatching { url }.getOrNull().orEmpty()

private fun SManga.safeTitle(): String = runCatching { title }.getOrNull().orEmpty()

private fun resolveUrl(baseUrl: String, value: String): String =
    if (value.startsWith("http://") || value.startsWith("https://")) {
        value
    } else {
        baseUrl.trimEnd('/') + "/" + value.trimStart('/')
    }
