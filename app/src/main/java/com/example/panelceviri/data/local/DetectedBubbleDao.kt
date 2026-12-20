package com.example.panelceviri.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.panelceviri.data.local.entity.DetectedBubbleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DetectedBubbleDao {

    @Query("SELECT * FROM detected_bubbles WHERE pagePath = :pagePath ORDER BY readingOrder, top, left")
    fun observeByPage(pagePath: String): Flow<List<DetectedBubbleEntity>>

    @Query("SELECT * FROM detected_bubbles WHERE pagePath = :pagePath ORDER BY readingOrder, top, left")
    suspend fun getByPage(pagePath: String): List<DetectedBubbleEntity>

    @Query("SELECT * FROM detected_bubbles WHERE chapterId = :chapterId ORDER BY pageIndex, readingOrder, top, left")
    fun observeByChapter(chapterId: Long): Flow<List<DetectedBubbleEntity>>

    @Query("SELECT * FROM detected_bubbles WHERE chapterId = :chapterId ORDER BY pageIndex, readingOrder, top, left")
    suspend fun getByChapter(chapterId: Long): List<DetectedBubbleEntity>

    @Query("SELECT * FROM detected_bubbles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DetectedBubbleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(bubbles: List<DetectedBubbleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bubble: DetectedBubbleEntity)

    @Update
    suspend fun update(bubble: DetectedBubbleEntity)

    @Query("UPDATE detected_bubbles SET manualType = :manualType WHERE id = :id")
    suspend fun updateType(id: String, manualType: String?)

    @Query("UPDATE detected_bubbles SET isIgnored = :ignored WHERE id = :id")
    suspend fun setIgnored(id: String, ignored: Boolean)

    @Query(
        "UPDATE detected_bubbles SET translateOverride = :overrideText, " +
            "isTranslationManual = :manual WHERE id = :id",
    )
    suspend fun updateTranslationOverride(id: String, overrideText: String?, manual: Boolean)

    @Query(
        "UPDATE detected_bubbles SET translatedText = :translatedText, " +
            "isTranslationManual = :manual WHERE id = :id",
    )
    suspend fun setTranslatedText(id: String, translatedText: String?, manual: Boolean)

    /**
     * Otomatik çeviri yalnızca elle düzenlenmemiş baloncuklara yazar.
     * `isTranslationManual = 1` olan kayıt hiçbir koşulda ezilmez.
     */
    @Query(
        "UPDATE detected_bubbles SET translatedText = :translatedText " +
            "WHERE id = :id AND isTranslationManual = 0",
    )
    suspend fun setAutoTranslatedText(id: String, translatedText: String)

    /** Önceki sayfaların son çeviri satırları (bağlam için). */
    @Query(
        "SELECT translatedText FROM detected_bubbles " +
            "WHERE chapterId = :chapterId AND pageIndex < :pageIndex " +
            "AND translatedText IS NOT NULL AND TRIM(translatedText) != '' " +
            "ORDER BY pageIndex DESC, readingOrder DESC LIMIT :limit",
    )
    suspend fun previousTranslatedLines(
        chapterId: Long,
        pageIndex: Int,
        limit: Int,
    ): List<String>

    /** Çeviriyi temizle: OCR ve kutular korunur, yalnız çeviri alanları sıfırlanır. */
    @Query(
        "UPDATE detected_bubbles SET translatedText = NULL, translateOverride = NULL, " +
            "isTranslationManual = 0 WHERE chapterId = :chapterId",
    )
    suspend fun clearTranslations(chapterId: Long)

    /** Tek sayfa çevirisini temizle: yalnız o sayfanın baloncukları sıfırlanır. */
    @Query(
        "UPDATE detected_bubbles SET translatedText = NULL, translateOverride = NULL, " +
            "isTranslationManual = 0 WHERE pagePath = :pagePath",
    )
    suspend fun clearTranslationsByPage(pagePath: String)

    @Query("DELETE FROM detected_bubbles WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM detected_bubbles WHERE pagePath = :pagePath AND isManual = 0")
    suspend fun deleteAutoByPage(pagePath: String)

    @Query("DELETE FROM detected_bubbles WHERE pagePath = :pagePath")
    suspend fun deleteByPage(pagePath: String)

    @Query("DELETE FROM detected_bubbles WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: Long)
}
