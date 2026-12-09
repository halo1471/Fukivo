package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.LibraryMangaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryMangaDao {

    @Query("SELECT * FROM library_manga ORDER BY title COLLATE NOCASE")
    fun observeAll(): Flow<List<LibraryMangaEntity>>

    @Query("SELECT * FROM library_manga WHERE sourceId = :sourceId AND mangaUrl = :mangaUrl LIMIT 1")
    fun observeByKey(sourceId: String, mangaUrl: String): Flow<LibraryMangaEntity?>

    @Query("SELECT * FROM library_manga WHERE sourceId = :sourceId AND mangaUrl = :mangaUrl LIMIT 1")
    suspend fun getByKey(sourceId: String, mangaUrl: String): LibraryMangaEntity?

    @Query("SELECT * FROM library_manga WHERE sourceRuntimeId = :runtimeId AND mangaUrl = :mangaUrl LIMIT 1")
    suspend fun getByRuntimeKey(runtimeId: Long, mangaUrl: String): LibraryMangaEntity?

    @Query("SELECT * FROM library_manga WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LibraryMangaEntity?

    @Query("SELECT * FROM library_manga ORDER BY COALESCE(lastCheckedAt, 0) ASC, addedAt ASC LIMIT :limit")
    suspend fun getForUpdate(limit: Int): List<LibraryMangaEntity>

    @Query("SELECT * FROM library_manga ORDER BY title COLLATE NOCASE")
    suspend fun getAllOnce(): List<LibraryMangaEntity>

    @Insert
    suspend fun insert(manga: LibraryMangaEntity): Long

    @Update
    suspend fun update(manga: LibraryMangaEntity)

    @Query("DELETE FROM library_manga WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query(
        "UPDATE library_manga SET lastCheckedAt = :checkedAt, updateFailCount = 0, " +
            "sourceMissing = 0 WHERE id = :id",
    )
    suspend fun markChecked(id: Long, checkedAt: Long)

    @Query("UPDATE library_manga SET lastUpdatedAt = :updatedAt WHERE id = :id")
    suspend fun markUpdated(id: Long, updatedAt: Long)

    @Query(
        "UPDATE library_manga SET lastCheckedAt = :checkedAt, updateFailCount = updateFailCount + 1 " +
            "WHERE id = :id",
    )
    suspend fun markFailed(id: Long, checkedAt: Long)

    @Query("UPDATE library_manga SET sourceMissing = :missing WHERE sourceId = :sourceId")
    suspend fun setSourceMissing(sourceId: String, missing: Boolean)

    @Query("UPDATE library_manga SET sourceMissing = :missing WHERE id = :id")
    suspend fun setSourceMissingById(id: Long, missing: Boolean)
}
