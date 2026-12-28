package com.fukivo.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.fukivo.app.data.local.entity.ChapterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChapterDao {

    @Query("SELECT * FROM chapters WHERE folderId = :folderId ORDER BY title COLLATE NOCASE")
    fun observeByFolder(folderId: Long): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE folderId = :folderId ORDER BY title COLLATE NOCASE")
    suspend fun getByFolder(folderId: Long): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE status IN (:statuses)")
    suspend fun getByStatuses(statuses: List<String>): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE sourceUrl = :sourceUrl LIMIT 1")
    suspend fun getBySourceUrl(sourceUrl: String): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE chapterUrl = :chapterUrl LIMIT 1")
    suspend fun getByChapterUrl(chapterUrl: String): ChapterEntity?

    @Query("SELECT chapterUrl FROM chapters WHERE mangaUrl = :mangaUrl AND chapterUrl IS NOT NULL")
    fun observeChapterUrlsByManga(mangaUrl: String): Flow<List<String>>

    /** Seri detayinda indirilmis bolumleri (sourceId + chapterUrl) icin izler. */
    @Query("SELECT * FROM chapters WHERE mangaUrl = :mangaUrl AND chapterUrl IS NOT NULL")
    fun observeByMangaUrl(mangaUrl: String): Flow<List<ChapterEntity>>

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

    @Query("SELECT * FROM chapters WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<ChapterEntity?>

    @Query("UPDATE chapters SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)
}
