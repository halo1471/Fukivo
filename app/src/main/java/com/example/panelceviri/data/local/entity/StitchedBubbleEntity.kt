package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Ardışık iki sayfa arasında birleştirilmiş baloncuk grubu. `partsJson`: StitchPart listesi. */
@Entity(
    tableName = "stitched_bubbles",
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
data class StitchedBubbleEntity(
    @PrimaryKey
    val groupId: String,
    val chapterId: Long?,
    val partsJson: String,
    val combinedOcrText: String?,
    val ocrRawText: String?,
    val isApproved: Boolean,
    val isManual: Boolean,
)
