package com.example.panelceviri.data.download

import com.example.panelceviri.domain.download.ChapterDownloadRequest
import com.example.panelceviri.domain.download.DownloadQueueKind
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource

/**
 * Uzanti bolumlerini mevcut indirme hattina baglar.
 *
 * Saf fonksiyonlar: birim testinde Fake Source ile dogrulanir.
 */
object ExtensionDownloadQueue {

    /** Uzanti bolumu icin kuyruk istegi olusturur. */
    fun createRequest(
        id: String,
        sourceId: String,
        source: HttpSource,
        manga: SManga,
        chapter: SChapter,
        folderId: Long,
        userAgent: String,
    ): ChapterDownloadRequest {
        val chapterUrl = source.getChapterUrl(chapter)

        val relativeUrl = runCatching { chapter.url }.getOrDefault("")

        return ChapterDownloadRequest(
            id = id,
            chapterName = chapter.name,
            folderId = folderId,
            pageUrl = chapterUrl,
            pageTitle = manga.title,
            userAgent = userAgent,
            sourceId = sourceId,
            mangaUrl = source.getMangaUrl(manga),
            chapterUrl = chapterUrl,
            kind = DownloadQueueKind.EXTENSION,
            sourceRuntimeId = runCatching { source.id }.getOrNull(),
            chapterRelativeUrl = relativeUrl.ifBlank { null },
            chapterMemo = runCatching { chapter.memo.toString() }.getOrNull(),
        )
    }

    /** Zaten indirilmemis veya kuyrukta olmayan bolumleri dondurur. */
    fun pending(
        chapters: List<SChapter>,
        downloadedUrls: Set<String>,
        queuedUrls: Set<String>,
    ): List<SChapter> = chapters.filter { chapter ->
        chapter.url !in downloadedUrls && chapter.url !in queuedUrls
    }
}
