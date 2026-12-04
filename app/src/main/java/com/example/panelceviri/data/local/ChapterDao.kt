package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.ChapterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChapterDao {

    @Query("SELECT * FROM chapters WHERE folderId = :folderId ORDER BY title COLLATE NOCASE")
    fun observeByFolder(folderId: Long): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE folderId = :folderId ORDER BY title COLLATE NOCASE")
    suspend fun getByFolder(folderId: Long): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE sourceUrl = :sourceUrl LIMIT 1")
    suspend fun getBySourceUrl(sourceUrl: String): ChapterEntity?

    @Insert
    suspend fun insert(chapter: ChapterEntity): Long

    @Insert
    suspend fun insertAll(chapters: List<ChapterEntity>): List<Long>

    @Update
    suspend fun update(chapter: ChapterEntity)

    @Delete
    suspend fun delete(chapter: ChapterEntity)

    @Query("DELETE FROM chapters WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM chapters WHERE folderId = :folderId")
    suspend fun deleteByFolder(folderId: Long)
}
