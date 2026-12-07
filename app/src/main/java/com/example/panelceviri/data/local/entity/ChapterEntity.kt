package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chapters",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("folderId")],
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val folderId: Long,
    val title: String,
    val sourceUrl: String? = null,
    val pageCount: Int = 0,
    val status: String,
    val createdAt: Long,
    /** Uzanti paket adi; bölüm bir uzantidan indirildiyse dolu. */
    val sourceId: String? = null,
    /** Serinin kaynaktaki adresi. */
    val mangaUrl: String? = null,
    /** Bölümün kaynaktaki adresi; indirilmis bölüm eşleştirmesi için. */
    val chapterUrl: String? = null,
)
