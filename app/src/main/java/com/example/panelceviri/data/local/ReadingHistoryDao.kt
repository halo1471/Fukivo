package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.panelceviri.data.local.entity.ReadingHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingHistoryDao {

    @Query("SELECT * FROM reading_history ORDER BY readAt DESC")
    fun observeAll(): Flow<List<ReadingHistoryEntity>>

    @Query("SELECT * FROM reading_history ORDER BY readAt DESC")
    suspend fun getAllOnce(): List<ReadingHistoryEntity>

    @Query("SELECT * FROM reading_history WHERE entryKey = :entryKey LIMIT 1")
    suspend fun getByKey(entryKey: String): ReadingHistoryEntity?

    @Query("SELECT * FROM reading_history WHERE chapterId = :chapterId LIMIT 1")
    suspend fun getByChapterId(chapterId: Long): ReadingHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ReadingHistoryEntity)

    @Query("DELETE FROM reading_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM reading_history")
    suspend fun clear()
}
