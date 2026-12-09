package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.SourceChapterEntity
import kotlinx.coroutines.flow.Flow

data class MangaUnreadCount(
    val mangaId: Long,
    val unread: Int,
)

@Dao
interface SourceChapterDao {

    @Query("SELECT * FROM source_chapters WHERE mangaId = :mangaId ORDER BY chapterNumber DESC, id DESC")
    fun observeByManga(mangaId: Long): Flow<List<SourceChapterEntity>>

    @Query("SELECT * FROM source_chapters WHERE mangaId = :mangaId ORDER BY chapterNumber DESC, id DESC")
    suspend fun getByManga(mangaId: Long): List<SourceChapterEntity>

    @Query("SELECT * FROM source_chapters ORDER BY discoveredAt DESC, id DESC")
    fun observeAll(): Flow<List<SourceChapterEntity>>

    @Query("SELECT * FROM source_chapters WHERE mangaId = :mangaId AND chapterUrl = :chapterUrl LIMIT 1")
    suspend fun getByUrl(mangaId: Long, chapterUrl: String): SourceChapterEntity?

    @Query("SELECT * FROM source_chapters WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SourceChapterEntity?

    @Query("SELECT mangaId, COUNT(*) AS unread FROM source_chapters WHERE `read` = 0 GROUP BY mangaId")
    fun observeUnreadCounts(): Flow<List<MangaUnreadCount>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(chapters: List<SourceChapterEntity>): List<Long>

    @Update
    suspend fun update(chapter: SourceChapterEntity)

    @Update
    suspend fun updateAll(chapters: List<SourceChapterEntity>)

    @Query("UPDATE source_chapters SET `read` = :read, lastPageRead = CASE WHEN :read = 1 THEN lastPageRead ELSE 0 END WHERE id = :id")
    suspend fun setRead(id: Long, read: Boolean)

    @Query("UPDATE source_chapters SET `read` = :read, lastPageRead = CASE WHEN :read = 1 THEN lastPageRead ELSE 0 END WHERE mangaId = :mangaId")
    suspend fun setReadForManga(mangaId: Long, read: Boolean)

    @Query(
        "UPDATE source_chapters SET `read` = :read, " +
            "lastPageRead = CASE WHEN :read = 1 THEN lastPageRead ELSE 0 END " +
            "WHERE mangaId = :mangaId AND chapterUrl IN (:chapterUrls)",
    )
    suspend fun setReadByUrls(mangaId: Long, chapterUrls: List<String>, read: Boolean)

    @Query("UPDATE source_chapters SET downloadedChapterId = :downloadedChapterId WHERE mangaId = :mangaId AND chapterUrl = :chapterUrl")
    suspend fun attachDownloaded(mangaId: Long, chapterUrl: String, downloadedChapterId: Long?)

    @Query("UPDATE source_chapters SET downloadedChapterId = NULL WHERE downloadedChapterId = :downloadedChapterId")
    suspend fun detachDownloaded(downloadedChapterId: Long)
}
