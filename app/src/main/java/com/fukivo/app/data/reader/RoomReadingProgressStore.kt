package com.fukivo.app.data.reader

import com.fukivo.app.data.local.ReadingProgressDao
import com.fukivo.app.data.local.entity.ReadingProgressEntity
import com.fukivo.app.domain.reader.ReadingProgressStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Room tabanlı [ReadingProgressStore]. */
class RoomReadingProgressStore(
    private val dao: ReadingProgressDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReadingProgressStore {

    override suspend fun lastIndex(chapterId: Long): Int? = withContext(ioDispatcher) {
        dao.getLastIndex(chapterId)
    }

    override suspend fun saveLastIndex(chapterId: Long, lastIndex: Int) =
        withContext(ioDispatcher) {
            dao.upsert(
                ReadingProgressEntity(
                    chapterId = chapterId,
                    lastIndex = lastIndex.coerceAtLeast(0),
                ),
            )
        }
}
