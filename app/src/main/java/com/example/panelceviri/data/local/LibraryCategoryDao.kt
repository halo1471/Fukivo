package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.LibraryCategoryEntity
import com.example.panelceviri.data.local.entity.LibraryMangaCategoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryCategoryDao {

    @Query("SELECT * FROM library_categories ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<LibraryCategoryEntity>>

    @Query("SELECT * FROM library_categories ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun getAll(): List<LibraryCategoryEntity>

    @Query("SELECT * FROM library_categories WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LibraryCategoryEntity?

    @Query("SELECT * FROM library_categories WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefault(): LibraryCategoryEntity?

    @Query("SELECT * FROM library_categories WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): LibraryCategoryEntity?

    @Insert
    suspend fun insert(category: LibraryCategoryEntity): Long

    @Update
    suspend fun update(category: LibraryCategoryEntity)

    @Query("DELETE FROM library_categories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM library_manga_categories")
    fun observeLinks(): Flow<List<LibraryMangaCategoryEntity>>

    @Query("SELECT * FROM library_manga_categories WHERE mangaId = :mangaId")
    suspend fun getLinksForManga(mangaId: Long): List<LibraryMangaCategoryEntity>

    @Query("SELECT * FROM library_manga_categories WHERE categoryId = :categoryId")
    suspend fun getLinksForCategory(categoryId: Long): List<LibraryMangaCategoryEntity>

    @Query(
        "SELECT id FROM library_manga WHERE id NOT IN " +
            "(SELECT mangaId FROM library_manga_categories)",
    )
    suspend fun getMangaIdsWithoutCategory(): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLinks(links: List<LibraryMangaCategoryEntity>)

    @Query("DELETE FROM library_manga_categories WHERE mangaId = :mangaId")
    suspend fun deleteLinksForManga(mangaId: Long)

    @Query("DELETE FROM library_manga_categories WHERE categoryId = :categoryId")
    suspend fun deleteLinksForCategory(categoryId: Long)
}
