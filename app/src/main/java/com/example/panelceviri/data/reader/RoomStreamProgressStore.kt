package com.example.panelceviri.data.reader

import com.example.panelceviri.data.local.StreamProgressDao
import com.example.panelceviri.data.local.entity.StreamProgressEntity
import com.example.panelceviri.domain.reader.StreamProgress
import com.example.panelceviri.domain.reader.StreamProgressStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class RoomStreamProgressStore(
    private val dao: StreamProgressDao,
) : StreamProgressStore {

    override suspend fun get(sourceId: String, chapterUrl: String): StreamProgress? = withContext(Dispatchers.IO) {
        dao.get(sourceId, chapterUrl)?.toDomain()
    }

    override suspend fun save(progress: StreamProgress) = withContext(Dispatchers.IO) {
        dao.upsert(progress.toEntity())
    }

    override fun observeAll(): Flow<List<StreamProgress>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }
}

private fun StreamProgressEntity.toDomain() = StreamProgress(
    sourceId = sourceId,
    chapterUrl = chapterUrl,
    mangaUrl = mangaUrl,
    lastPageIndex = lastPageIndex,
    pageCount = pageCount,
    completed = completed,
    updatedAt = updatedAt,
)

private fun StreamProgress.toEntity() = StreamProgressEntity(
    sourceId = sourceId,
    chapterUrl = chapterUrl,
    mangaUrl = mangaUrl,
    lastPageIndex = lastPageIndex,
    pageCount = pageCount,
    completed = completed,
    updatedAt = updatedAt,
)
