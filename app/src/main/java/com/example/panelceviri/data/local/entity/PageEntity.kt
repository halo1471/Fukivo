package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Bir bölümdeki tek sayfa. [originalPath] kütüphanedeki gerçek dosya yoludur;
 * [hash] SHA-256 özetidir. `noReferrer` bilgisi burada tutulmaz.
 */
@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("chapterId")],
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val chapterId: Long,
    val index: Int,
    val originalPath: String,
    val width: Int,
    val height: Int,
    val hash: String,
)
