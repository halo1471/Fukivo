package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.FolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {

    @Query(
        "SELECT * FROM folders WHERE (:parentId IS NULL AND parentId IS NULL) " +
            "OR parentId = :parentId ORDER BY name COLLATE NOCASE",
    )
    fun observeChildren(parentId: Long?): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FolderEntity?

    @Query("SELECT * FROM folders WHERE parentId IS NULL AND name = :name LIMIT 1")
    suspend fun getRootByName(name: String): FolderEntity?

    @Query(
        "SELECT * FROM folders WHERE (:parentId IS NULL AND parentId IS NULL) " +
            "OR parentId = :parentId ORDER BY name COLLATE NOCASE",
    )
    suspend fun getChildren(parentId: Long?): List<FolderEntity>

    @Query("SELECT * FROM folders")
    suspend fun getAllOnce(): List<FolderEntity>

    @Insert
    suspend fun insert(folder: FolderEntity): Long

    @Update
    suspend fun update(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}
