package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.panelceviri.domain.analysis.PageReviewStatus

/** Sayfa onay durumu. Onaylı (APPROVED) sayfa otomatik taramada atlanır. */
@Entity(
    tableName = "page_review_status",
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
data class PageReviewEntity(
    @PrimaryKey
    val pagePath: String,
    val chapterId: Long?,
    val isApproved: Boolean,
    val updatedAt: Long,
) {
    fun toDomain(): PageReviewStatus = PageReviewStatus(pagePath, chapterId, isApproved, updatedAt)

    companion object {
        fun fromDomain(status: PageReviewStatus): PageReviewEntity = PageReviewEntity(
            status.pagePath,
            status.chapterId,
            status.isApproved,
            status.updatedAt,
        )
    }
}
