package com.example.panelceviri.ui.mangadetail

import com.example.panelceviri.data.download.ExtensionDownloadQueue
import com.example.panelceviri.data.download.ExtensionPageSource
import com.example.panelceviri.domain.download.ChapterDownloadRequest
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import java.util.UUID

data class PlannedDownload(
    val request: ChapterDownloadRequest,
    val pageSource: ExtensionPageSource,
)

/**
 * Secili bolumleri mevcut indirme hattina cevirir.
 *
 * Filtreleme mutlak chapter URL'leri uzerinden yapilir; kaydedilen
 * `chapterUrl` ile birebir ayni bicim kullanilir.
 */
object MangaDownloadPlanner {

    fun pending(
        chapters: List<LoadedChapter>,
        selectedUrls: Set<String>,
        downloadedUrls: Set<String>,
        queuedUrls: Set<String>,
    ): List<LoadedChapter> = chapters.filter { loaded ->
        val url = loaded.ui.absoluteUrl
        url in selectedUrls && url !in downloadedUrls && url !in queuedUrls
    }

    fun plan(
        source: HttpSource,
        manga: SManga,
        chapters: List<LoadedChapter>,
        folderId: Long,
        sourceId: String,
        userAgent: String,
        idFactory: () -> String = { UUID.randomUUID().toString() },
    ): List<PlannedDownload> = chapters.map { loaded ->
        PlannedDownload(
            request = ExtensionDownloadQueue.createRequest(
                id = idFactory(),
                sourceId = sourceId,
                source = source,
                manga = manga,
                chapter = loaded.chapter,
                folderId = folderId,
                userAgent = userAgent,
            ),
            pageSource = ExtensionPageSource(source, loaded.chapter),
        )
    }
}
