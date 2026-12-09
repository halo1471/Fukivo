package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.panelceviri.data.local.entity.StreamProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StreamProgressDao {

    @Query("SELECT * FROM stream_progress WHERE sourceId = :sourceId AND chapterUrl = :chapterUrl LIMIT 1")
    suspend fun get(sourceId: String, chapterUrl: String): StreamProgressEntity?

    @Query("SELECT * FROM stream_progress ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<StreamProgressEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: StreamProgressEntity)
}
