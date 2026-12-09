package com.example.panelceviri.domain.reader

import com.example.panelceviri.domain.model.Chapter

/**
 * Seri bazlı okuyucu ayarı anahtarı.
 *
 * - [Source]: eklenti/stream ve aynı kaynağa ait yerel bölümler için ortak
 *   `(sourceId, mangaUrl)` kimliği.
 * - [LocalFolder]: kaynak bilgisi olmayan yerel bölümler için seri klasörü.
 */
sealed interface ReaderSeriesKey {
    /** DataStore JSON haritasında kullanılacak kararlı, çarpışmasız metin anahtar. */
    val storageKey: String

    data class Source(
        val sourceId: String,
        val mangaUrl: String,
    ) : ReaderSeriesKey {
        init {
            require(sourceId.isNotBlank()) { "sourceId bos olamaz" }
            require(mangaUrl.isNotBlank()) { "mangaUrl bos olamaz" }
        }

        override val storageKey: String =
            "s|${sourceId.length}|$sourceId|$mangaUrl"
    }

    data class LocalFolder(
        val folderId: Long,
    ) : ReaderSeriesKey {
        init {
            require(folderId > 0L) { "folderId pozitif olmali" }
        }

        override val storageKey: String = "f|$folderId"
    }
}

/** Stream isteğinden seri anahtarı; eksik alanlarda null (seri ayarı pasif). */
fun readerSeriesKeyForSource(sourceId: String?, mangaUrl: String?): ReaderSeriesKey.Source? {
    val cleanSource = sourceId?.trim().orEmpty()
    val cleanUrl = mangaUrl?.trim().orEmpty()
    if (cleanSource.isEmpty() || cleanUrl.isEmpty()) return null
    return ReaderSeriesKey.Source(cleanSource, cleanUrl)
}

/**
 * Yerel bölüm için seri anahtarı. Öncelik: Source > LocalFolder.
 * İndirilmiş bölümün `sourceId`+`mangaUrl` alanı doluysa stream ile ortak anahtar kullanılır.
 */
fun readerSeriesKeyForLocalChapter(chapter: Chapter): ReaderSeriesKey? {
    readerSeriesKeyForSource(chapter.sourceId, chapter.mangaUrl)?.let { return it }
    if (chapter.folderId <= 0L) return null
    return ReaderSeriesKey.LocalFolder(chapter.folderId)
}
