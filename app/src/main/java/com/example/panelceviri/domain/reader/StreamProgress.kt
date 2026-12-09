package com.example.panelceviri.domain.reader

/** Stream bolumu okuma ilerlemesi; key sourceId + chapterUrl. */
data class StreamProgress(
    val sourceId: String,
    val chapterUrl: String,
    val mangaUrl: String,
    val lastPageIndex: Int,
    val pageCount: Int,
    val completed: Boolean,
    val updatedAt: Long,
)

data class StreamProgressKey(
    val sourceId: String,
    val chapterUrl: String,
)

interface StreamProgressStore {
    suspend fun get(sourceId: String, chapterUrl: String): StreamProgress?
    suspend fun save(progress: StreamProgress)
    fun observeAll(): kotlinx.coroutines.flow.Flow<List<StreamProgress>>
}
