package com.example.panelceviri.ui.reader

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import java.util.LinkedHashMap
import java.util.UUID

/** Stream acilan bolumun original extension objectlerini ve source keyini tasir. */
data class StreamChapterRequest(
    val sourceId: String,
    val sourceRuntimeId: Long,
    val source: HttpSource,
    val manga: SManga,
    val originalChapter: SChapter,
    val chapterUrl: String,
    val mangaUrl: String,
    val mangaTitle: String,
    val chapterName: String,
)

sealed interface ReaderTarget {
    data class Local(val chapterId: Long) : ReaderTarget
    data class Stream(val request: StreamChapterRequest) : ReaderTarget
    data object SessionExpired : ReaderTarget
}

/** Process restart token yok; rotation token map'te durur. Ilk okuma silmez. */
object StreamChapterHandoff {
    private const val MAX_ENTRIES = 16
    private val lock = Any()
    private val requests = LinkedHashMap<String, StreamChapterRequest>()

    fun put(request: StreamChapterRequest): String {
        val token = UUID.randomUUID().toString()
        synchronized(lock) {
            requests[token] = request
            while (requests.size > MAX_ENTRIES) {
                val eldest = requests.entries.iterator()
                if (!eldest.hasNext()) break
                eldest.next()
                eldest.remove()
            }
        }
        return token
    }

    fun get(token: String): StreamChapterRequest? = synchronized(lock) { requests[token] }
}

const val STREAM_SESSION_EXPIRED_MESSAGE =
    "Bölüm oturumu sona erdi, seri detayından tekrar açın"

/** Aktif sayfa once, ardindan ileriye en fazla [prefetchAhead] sayfa. */
fun streamPrefetchRenderPositions(
    renderPosition: Int,
    pageCount: Int,
    prefetchAhead: Int = 3,
): List<Int> {
    if (pageCount <= 0 || renderPosition !in 0 until pageCount || prefetchAhead < 0) return emptyList()
    val forward = (renderPosition + 1..renderPosition + prefetchAhead)
        .filter { it in 0 until pageCount }
    return listOf(renderPosition) + forward
}
