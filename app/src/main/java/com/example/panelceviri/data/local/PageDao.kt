package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.PageEntity

@Dao
interface PageDao {

    @Query("SELECT * FROM pages WHERE chapterId = :chapterId ORDER BY `index`")
    suspend fun getByChapter(chapterId: Long): List<PageEntity>

    @Insert
    suspend fun insertAll(pages: List<PageEntity>): List<Long>

    @Update
    suspend fun update(page: PageEntity)

    @Query("DELETE FROM pages WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: Long)
}
