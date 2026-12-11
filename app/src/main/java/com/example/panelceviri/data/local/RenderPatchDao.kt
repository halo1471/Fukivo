package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.panelceviri.data.local.entity.RenderPatchEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RenderPatchDao {

    @Query("SELECT * FROM render_patches WHERE pagePath = :pagePath ORDER BY patchKey")
    fun observeByPage(pagePath: String): Flow<List<RenderPatchEntity>>

    @Query("SELECT * FROM render_patches WHERE pagePath = :pagePath ORDER BY patchKey")
    suspend fun getByPage(pagePath: String): List<RenderPatchEntity>

    @Query("SELECT * FROM render_patches WHERE chapterId = :chapterId ORDER BY pageIndex, patchKey")
    fun observeByChapter(chapterId: Long): Flow<List<RenderPatchEntity>>

    @Query("SELECT * FROM render_patches WHERE chapterId = :chapterId ORDER BY pageIndex, patchKey")
    suspend fun getByChapter(chapterId: Long): List<RenderPatchEntity>

    @Query("SELECT * FROM render_patches WHERE patchKey = :patchKey LIMIT 1")
    suspend fun getByKey(patchKey: String): RenderPatchEntity?

    @Query("SELECT patchFilePath FROM render_patches WHERE chapterId = :chapterId")
    suspend fun getFilePathsByChapter(chapterId: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(patch: RenderPatchEntity)

    @Query("DELETE FROM render_patches WHERE patchKey = :patchKey")
    suspend fun deleteByKey(patchKey: String)

    @Query("DELETE FROM render_patches WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: Long)
}
