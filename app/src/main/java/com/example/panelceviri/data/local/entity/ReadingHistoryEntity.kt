package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Okuma gecmisi. [entryKey] ayni bolumun yerel ve stream okumalarini tek
 * satirda birlestirir. Yerel dosya silinirse `chapterId` NULL olur.
 */
@Entity(
    tableName = "reading_history",
    foreignKeys = [
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["entryKey"], unique = true),
        Index("chapterId"),
        Index("sourceId"),
        Index("readAt"),
    ],
)
data class ReadingHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val entryKey: String,
    val isLocal: Boolean,
    val chapterId: Long? = null,
    val sourceId: String? = null,
    val sourceRuntimeId: Long? = null,
    val mangaUrl: String? = null,
    val chapterUrl: String? = null,
    val relativeUrl: String? = null,
    val mangaTitle: String,
    val chapterName: String,
    val coverUrl: String? = null,
    val chapterNumber: Float = -1f,
    val dateUpload: Long = 0,
    val scanlator: String? = null,
    /** `SChapter.memo` (`JsonObject`) alaninin JSON metin yedegi. */
    val chapterMemo: String? = null,
    val lastPageIndex: Int = 0,
    val pageCount: Int = 0,
    val readAt: Long,
)
