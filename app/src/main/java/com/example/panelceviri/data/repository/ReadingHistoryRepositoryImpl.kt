package com.example.panelceviri.data.repository

import com.example.panelceviri.data.local.ReadingHistoryDao
import com.example.panelceviri.data.local.entity.ReadingHistoryEntity
import com.example.panelceviri.domain.model.ReadingHistory
import com.example.panelceviri.domain.repository.ReadingHistoryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class ReadingHistoryRepositoryImpl(
    private val dao: ReadingHistoryDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReadingHistoryRepository {

    override fun observeAll(): Flow<List<ReadingHistory>> =
        dao.observeAll().map { entries -> entries.map { it.toDomain() } }

    override suspend fun getAllOnce(): List<ReadingHistory> = withContext(ioDispatcher) {
        dao.getAllOnce().map { it.toDomain() }
    }

    override suspend fun record(entry: ReadingHistory) = withContext(ioDispatcher) {
        dao.upsert(entry.toEntity())
    }

    override suspend fun delete(id: Long) = withContext(ioDispatcher) {
        dao.deleteById(id)
    }

    override suspend fun clear() = withContext(ioDispatcher) {
        dao.clear()
    }

    private fun ReadingHistoryEntity.toDomain(): ReadingHistory = ReadingHistory(
        id = id,
        entryKey = entryKey,
        isLocal = isLocal,
        chapterId = chapterId,
        sourceId = sourceId,
        sourceRuntimeId = sourceRuntimeId,
        mangaUrl = mangaUrl,
        chapterUrl = chapterUrl,
        relativeUrl = relativeUrl,
        mangaTitle = mangaTitle,
        chapterName = chapterName,
        coverUrl = coverUrl,
        chapterNumber = chapterNumber,
        dateUpload = dateUpload,
        scanlator = scanlator,
        chapterMemo = chapterMemo,
        lastPageIndex = lastPageIndex,
        pageCount = pageCount,
        readAt = readAt,
    )

    private fun ReadingHistory.toEntity(): ReadingHistoryEntity = ReadingHistoryEntity(
        id = id,
        entryKey = entryKey,
        isLocal = isLocal,
        chapterId = chapterId,
        sourceId = sourceId,
        sourceRuntimeId = sourceRuntimeId,
        mangaUrl = mangaUrl,
        chapterUrl = chapterUrl,
        relativeUrl = relativeUrl,
        mangaTitle = mangaTitle,
        chapterName = chapterName,
        coverUrl = coverUrl,
        chapterNumber = chapterNumber,
        dateUpload = dateUpload,
        scanlator = scanlator,
        chapterMemo = chapterMemo,
        lastPageIndex = lastPageIndex,
        pageCount = pageCount,
        readAt = readAt,
    )
}
