package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.panelceviri.data.local.entity.TranslationCacheEntity

@Dao
interface TranslationCacheDao {

    @Query("SELECT * FROM translation_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun get(cacheKey: String): TranslationCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: TranslationCacheEntity)

    @Query("DELETE FROM translation_cache WHERE pageHash = :pageHash")
    suspend fun deleteByPageHash(pageHash: String)

    @Query("DELETE FROM translation_cache")
    suspend fun clearAll()
}
