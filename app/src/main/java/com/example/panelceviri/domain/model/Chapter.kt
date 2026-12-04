package com.example.panelceviri.domain.model

/**
 * Bir klasör altındaki bölüm. [sourceUrl] yakalandığı adresi, [pageCount] sayfa sayısını tutar.
 */
data class Chapter(
    val id: Long,
    val folderId: Long,
    val title: String,
    val sourceUrl: String?,
    val pageCount: Int,
    val status: String,
    val createdAt: Long,
)

object ChapterStatus {
    const val PENDING = "pending"
    const val CAPTURED = "captured"
    const val TRANSLATING = "translating"
    const val TRANSLATED = "translated"
    const val FAILED = "failed"
}
