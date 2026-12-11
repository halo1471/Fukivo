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
    val sourceId: String? = null,
    val mangaUrl: String? = null,
    val chapterUrl: String? = null,
)

object ChapterStatus {
    const val PENDING = "pending"
    /** Ham sayfalar indirildi, henüz OCR/çeviri yapılmadı. */
    const val RAW = "RAW"
    const val CAPTURED = "captured"
    const val ANALYZING = "ANALYZING"
    const val ANALYZED = "ANALYZED"
    const val TRANSLATING = "TRANSLATING"
    const val TRANSLATED = "TRANSLATED"
    const val ERROR = "ERROR"
    const val FAILED = "failed"
}
