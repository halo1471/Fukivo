package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Kaynaktan kesfedilen bolum. `(mangaId, chapterUrl)` benzersizdir; ayni
 * bolum tekrar kesfedilince okundu durumu ve indirme bagi korunur.
 */
@Entity(
    tableName = "source_chapters",
    foreignKeys = [
        ForeignKey(
            entity = LibraryMangaEntity::class,
            parentColumns = ["id"],
            childColumns = ["mangaId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["downloadedChapterId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["mangaId", "chapterUrl"], unique = true),
        Index("mangaId"),
        Index("downloadedChapterId"),
        Index("discoveredAt"),
    ],
)
data class SourceChapterEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val mangaId: Long,
    val chapterUrl: String,
    val relativeUrl: String,
    val name: String,
    val chapterNumber: Float,
    val dateUpload: Long,
    val scanlator: String? = null,
    val read: Boolean = false,
    val lastPageRead: Int = 0,
    val discoveredAt: Long,
    val downloadedChapterId: Long? = null,
    /**
     * `SChapter.memo` alaninin JSON metni. `memo` tipi `JsonObject` oldugu
     * icin metin olarak yedeklenir; stream yeniden acilirken geri kurulur.
     */
    val chapterMemo: String? = null,
)
