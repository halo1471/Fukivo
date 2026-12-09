package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.DownloadQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadQueueDao {

    @Query("SELECT * FROM download_queue_items ORDER BY queueOrder ASC, createdAt ASC, id ASC")
    fun observeAll(): Flow<List<DownloadQueueEntity>>

    @Query("SELECT * FROM download_queue_items ORDER BY queueOrder ASC, createdAt ASC, id ASC")
    suspend fun getAllOnce(): List<DownloadQueueEntity>

    @Query("SELECT * FROM download_queue_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadQueueEntity?

    @Query("SELECT * FROM download_queue_items WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<DownloadQueueEntity?>

    @Query(
        "SELECT * FROM download_queue_items WHERE sourceId = :sourceId AND chapterUrl = :chapterUrl " +
            "AND status IN (:statuses) ORDER BY queueOrder ASC LIMIT 1",
    )
    suspend fun getActiveBySourceChapter(
        sourceId: String,
        chapterUrl: String,
        statuses: List<String>,
    ): DownloadQueueEntity?

    @Query("SELECT COALESCE(MAX(queueOrder), 0) FROM download_queue_items")
    suspend fun getMaxQueueOrder(): Long

    @Insert
    suspend fun insert(item: DownloadQueueEntity): Long

    @Update
    suspend fun update(item: DownloadQueueEntity)

    @Query("UPDATE download_queue_items SET queueOrder = :order, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setQueueOrder(id: Long, order: Long, updatedAt: Long)

    @Query("UPDATE download_queue_items SET status = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, updatedAt: Long)

    @Query(
        "UPDATE download_queue_items SET status = :status, errorMessage = :errorMessage, " +
            "updatedAt = :updatedAt WHERE id = :id",
    )
    suspend fun setStatusWithError(
        id: Long,
        status: String,
        errorMessage: String?,
        updatedAt: Long,
    )

    @Query(
        "UPDATE download_queue_items SET downloadedPages = :downloadedPages, totalPages = :totalPages, " +
            "updatedAt = :updatedAt WHERE id = :id",
    )
    suspend fun setProgress(
        id: Long,
        downloadedPages: Int,
        totalPages: Int,
        updatedAt: Long,
    )

    @Query(
        "UPDATE download_queue_items SET status = :newStatus, updatedAt = :updatedAt " +
            "WHERE status IN (:statuses)",
    )
    suspend fun setStatusForStatuses(
        statuses: List<String>,
        newStatus: String,
        updatedAt: Long,
    )

    @Query(
        "UPDATE download_queue_items SET status = 'PENDING', downloadedPages = 0, totalPages = 0, " +
            "failedPagesJson = NULL, errorMessage = NULL, updatedAt = :updatedAt " +
            "WHERE status = 'DOWNLOADING'",
    )
    suspend fun resetDownloadingToPending(updatedAt: Long)

    @Query("DELETE FROM download_queue_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM download_queue_items WHERE status = 'COMPLETED'")
    suspend fun deleteCompleted()
}
