package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.PageReviewEntity
import com.example.panelceviri.data.local.entity.StitchedBubbleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StitchedBubbleDao {

    @Query("SELECT * FROM stitched_bubbles WHERE chapterId = :chapterId")
    fun observeByChapter(chapterId: Long): Flow<List<StitchedBubbleEntity>>

    @Query("SELECT * FROM stitched_bubbles WHERE chapterId = :chapterId")
    suspend fun getByChapter(chapterId: Long): List<StitchedBubbleEntity>

    @Query("SELECT * FROM stitched_bubbles WHERE groupId = :groupId LIMIT 1")
    suspend fun getById(groupId: String): StitchedBubbleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stitch: StitchedBubbleEntity)

    @Update
    suspend fun update(stitch: StitchedBubbleEntity)

    @Query("DELETE FROM stitched_bubbles WHERE groupId = :groupId")
    suspend fun delete(groupId: String)

    @Query("DELETE FROM stitched_bubbles WHERE chapterId = :chapterId AND isManual = 0 AND isApproved = 0")
    suspend fun deleteAutoByChapter(chapterId: Long)

    @Query("DELETE FROM stitched_bubbles WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: Long)
}

@Dao
interface PageReviewDao {

    @Query("SELECT * FROM page_review_status WHERE pagePath = :pagePath LIMIT 1")
    suspend fun get(pagePath: String): PageReviewEntity?

    @Query("SELECT * FROM page_review_status WHERE chapterId = :chapterId")
    fun observeByChapter(chapterId: Long): Flow<List<PageReviewEntity>>

    @Query("SELECT * FROM page_review_status WHERE chapterId = :chapterId")
    suspend fun getByChapter(chapterId: Long): List<PageReviewEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(status: PageReviewEntity)

    @Query("DELETE FROM page_review_status WHERE pagePath = :pagePath")
    suspend fun delete(pagePath: String)

    @Query("DELETE FROM page_review_status WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: Long)
}
