package com.example.panelceviri.domain.repository

import com.example.panelceviri.domain.model.ReadingHistory
import kotlinx.coroutines.flow.Flow

/** Okuma gecmisi; her bolum icin tek satir. */
interface ReadingHistoryRepository {

    fun observeAll(): Flow<List<ReadingHistory>>

    suspend fun getAllOnce(): List<ReadingHistory>

    suspend fun record(entry: ReadingHistory)

    suspend fun delete(id: Long)

    /** Yalnizca gecmis satirlarini siler; indirilen dosyalara dokunmaz. */
    suspend fun clear()
}

/** Yerel/stream ayni bolumu tek satirda birlestiren anahtar. */
object ReadingHistoryKey {

    fun forChapter(sourceId: String?, chapterUrl: String?, chapterId: Long?): String {
        val cleanSource = sourceId?.trim().orEmpty()
        val cleanUrl = chapterUrl?.trim().orEmpty()
        if (cleanSource.isNotEmpty() && cleanUrl.isNotEmpty()) {
            return "chapter:$cleanSource:$cleanUrl"
        }
        if (chapterId != null && chapterId > 0L) return "local:$chapterId"
        return "stream:$cleanSource:$cleanUrl"
    }
}
