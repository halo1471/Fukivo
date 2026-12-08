package com.example.panelceviri.ui.mangadetail

import com.example.panelceviri.domain.model.Chapter

/** Indirilmis bolum eslestirmesinin anahtari: ayni URL farkli kaynakta karismaz. */
data class DownloadedKey(
    val sourceId: String,
    val chapterUrl: String,
)

/**
 * Room'dan gelen indirilmis bolumleri `(sourceId + chapterUrl)` ikilisiyle
 * indeksler. `chapterUrl` tek basina kullanilmaz; farkli kaynaklarda ayni
 * goreli adres bulunabilir.
 */
class DownloadedChapterIndex(chapters: List<Chapter>) {

    private val chapterIds: Map<DownloadedKey, Long> = buildMap {
        chapters.forEach { chapter ->
            val sourceId = chapter.sourceId?.takeIf { it.isNotBlank() } ?: return@forEach
            val chapterUrl = chapter.chapterUrl?.takeIf { it.isNotBlank() } ?: return@forEach
            val key = DownloadedKey(sourceId, chapterUrl)
            if (key !in this) put(key, chapter.id)
        }
    }

    fun chapterId(sourceId: String, chapterUrl: String): Long? =
        chapterIds[DownloadedKey(sourceId, chapterUrl)]

    fun contains(sourceId: String, chapterUrl: String): Boolean =
        chapterIds.containsKey(DownloadedKey(sourceId, chapterUrl))

    val size: Int get() = chapterIds.size
}
