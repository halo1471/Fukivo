package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.panelceviri.data.local.entity.ReadingProgressEntity

@Dao
interface ReadingProgressDao {

    @Query("SELECT lastIndex FROM reading_progress WHERE chapterId = :chapterId LIMIT 1")
    suspend fun getLastIndex(chapterId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ReadingProgressEntity)
}
