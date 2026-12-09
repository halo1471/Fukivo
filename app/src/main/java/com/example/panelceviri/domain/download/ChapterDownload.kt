package com.example.panelceviri.domain.download

import com.example.panelceviri.domain.capture.CaptureImage

/**
 * İndirilecek bölüm isteği. [images] yalnızca seçili sayfaları içerir ve
 * blob URL'leri çağrılmadan önce data URL'lerine çevrilmiş olmalıdır.
 */
data class ChapterDownloadRequest(
    val id: String,
    val chapterName: String,
    val folderId: Long?,
    val pageUrl: String,
    val pageTitle: String,
    val userAgent: String,
    val images: List<CaptureImage> = emptyList(),
    val allowDuplicate: Boolean = false,
    val sourceId: String? = null,
    val mangaUrl: String? = null,
    val chapterUrl: String? = null,
    /** Kalıcı kuyruk türü; null ise sayfa kaynağından çıkarılır. */
    val kind: DownloadQueueKind? = null,
    /** Uzantı kaynak kimliği; süreç sonrası sayfa kaynağını yeniden kurmak için. */
    val sourceRuntimeId: Long? = null,
    /** Kaynaktaki göreli bölüm adresi; `SChapter.url` geri kazanımı için. */
    val chapterRelativeUrl: String? = null,
    /** `SChapter.memo` (JsonObject) alanının JSON metin yedeği. */
    val chapterMemo: String? = null,
)

enum class DownloadPhase {
    IDLE,
    PREPARING,
    DOWNLOADING,
    SAVING,
    DONE,
    PARTIAL,
    FAILED,
    CANCELLED,
}

data class PageFailure(
    val index: Int,
    val reason: String,
)

/**
 * İndirme durumu tek bir StateFlow üzerinden UI'a yayınlanır. Manager tekil
 * olduğu için ekran döndürülse veya uygulama arka plandan dönse de korunur.
 */
data class DownloadState(
    val requestId: String? = null,
    val chapterName: String = "",
    val total: Int = 0,
    val completed: Int = 0,
    val failed: Int = 0,
    val phase: DownloadPhase = DownloadPhase.IDLE,
    val bytesPerSecond: Long = 0L,
    val failures: List<PageFailure> = emptyList(),
    val missingIndices: List<Int> = emptyList(),
    val savedChapterId: Long? = null,
    val savedPageCount: Int = 0,
    val message: String? = null,
    val queuedCount: Int = 0,
) {
    val isActive: Boolean
        get() = phase == DownloadPhase.PREPARING ||
            phase == DownloadPhase.DOWNLOADING ||
            phase == DownloadPhase.SAVING

    val progressPercent: Int
        get() = if (total <= 0) 0 else ((completed + failed) * 100 / total).coerceIn(0, 100)
}

/**
 * Aynı `sourceUrl` ile kayıtlı bir bölüm varsa kullanıcıya sorulmalıdır.
 * Saf fonksiyon olarak tutulur; birim testi kolaydır.
 */
object DuplicateChapterPolicy {
    fun shouldWarn(existingChapterId: Long?, allowDuplicate: Boolean): Boolean =
        existingChapterId != null && !allowDuplicate
}
