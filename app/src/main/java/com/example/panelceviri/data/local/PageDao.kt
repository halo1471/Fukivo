package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.PageEntity
import kotlinx.coroutines.flow.Flow

/** Bir bölümün kapak yolu ve bağlı olduğu klasör; kütüphane kapakları için. */
data class ChapterCoverPath(
    val chapterId: Long,
    val folderId: Long,
    val originalPath: String,
)

@Dao
interface PageDao {

    @Query("SELECT * FROM pages WHERE chapterId = :chapterId ORDER BY `index`")
    suspend fun getByChapter(chapterId: Long): List<PageEntity>

    @Query(
        """
        SELECT c.id AS chapterId, c.folderId AS folderId, p.originalPath AS originalPath
        FROM pages p
        INNER JOIN chapters c ON c.id = p.chapterId
        WHERE p.`index` = (
            SELECT MIN(p2.`index`) FROM pages p2 WHERE p2.chapterId = p.chapterId
        )
        ORDER BY c.title COLLATE NOCASE, c.id ASC
        """,
    )
    fun observeFirstPageCovers(): Flow<List<ChapterCoverPath>>

    @Insert
    suspend fun insertAll(pages: List<PageEntity>): List<Long>

    @Update
    suspend fun update(page: PageEntity)

    @Query("DELETE FROM pages WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: Long)
}
