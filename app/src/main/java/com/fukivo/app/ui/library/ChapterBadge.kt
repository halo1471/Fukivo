package com.fukivo.app.ui.library

import com.fukivo.app.data.analysis.TranslationQueueEntry
import com.fukivo.app.data.analysis.TranslationQueueMode
import com.fukivo.app.domain.model.ChapterStatus

/** Bölüm satırındaki durum rozetinin görsel tonu. */
enum class ChapterBadgeTone {
    IDLE,
    ACTIVE,
    PAUSED,
    DONE,
    ERROR,
}

/**
 * Bölüm satırı rozeti. Kuyrukta canlı bir giriş varsa o önceliklidir;
 * yoksa bölümün kalıcı durumu (`chapter.status`) gösterilir.
 */
data class ChapterBadge(
    val label: String,
    val tone: ChapterBadgeTone,
    val percent: Int? = null,
    val completedPages: Int = 0,
    val totalPages: Int = 0,
    val detail: String? = null,
) {
    /** "5/12" biçiminde sayfa ilerlemesi; bilgi yoksa null. */
    val pageProgressText: String?
        get() = if (totalPages > 0) "$completedPages/$totalPages" else null
}

/**
 * Yerel/Koharu iş kartı satırı. Toplam sayfa 0 ise canlı işte "Hazırlanıyor…"
 * gösterilir; canlı giriş yoksa bölümün gerçek sayfa sayısı kullanılır. Böylece
 * ölü "%0 · 0/0" metni oluşmaz.
 */
internal fun localWorkStatusText(
    engineLabel: String,
    paused: Boolean,
    percent: Int,
    completedPages: Int,
    totalPages: Int,
    hasLiveEntry: Boolean,
    chapterPageCount: Int,
): String {
    val total = when {
        totalPages > 0 -> totalPages
        !hasLiveEntry && chapterPageCount > 0 -> chapterPageCount
        else -> 0
    }
    if (paused) {
        return if (total > 0) {
            "$engineLabel · Duraklatıldı · $completedPages/$total"
        } else {
            "$engineLabel · Duraklatıldı"
        }
    }
    return if (total > 0) {
        "$engineLabel · %${percent.coerceIn(0, 100)} · $completedPages/$total"
    } else {
        "$engineLabel · Hazırlanıyor…"
    }
}

/**
 * Bölüm durumundan rozet üretir. Kuyruk girişi varsa aşama/yüzde canlı gösterilir.
 * `pending`/`captured` gibi ara durumlarda rozet çizilmez (null).
 */
fun chapterBadge(status: String, entry: TranslationQueueEntry?): ChapterBadge? {
    if (entry != null) {
        if (entry.error != null) {
            return ChapterBadge(
                label = "Hata",
                tone = ChapterBadgeTone.ERROR,
                completedPages = entry.completedPages,
                totalPages = entry.totalPages,
                detail = entry.error,
            )
        }
        val combined = entry.mode == TranslationQueueMode.ANALYZE_AND_TRANSLATE
        if (entry.paused) {
            return ChapterBadge(
                label = if (combined) "Algıla + Çevir · Duraklatıldı" else "Yerel · Duraklatıldı",
                tone = ChapterBadgeTone.PAUSED,
                percent = entry.percent.coerceIn(0, 100),
                completedPages = entry.completedPages,
                totalPages = entry.totalPages,
            )
        }
        return ChapterBadge(
            label = if (combined) {
                entry.stage.ifBlank { "Algıla + Çevir · Sırada" }
            } else {
                "Yerel · " + entry.stage.ifBlank { "Sırada" }
            },
            tone = if (entry.active) ChapterBadgeTone.ACTIVE else ChapterBadgeTone.IDLE,
            percent = if (entry.active || entry.percent > 0) entry.percent.coerceIn(0, 100) else null,
            completedPages = entry.completedPages,
            totalPages = entry.totalPages,
        )
    }

    return when (status) {
        ChapterStatus.RAW -> ChapterBadge("Ham sayfalar", ChapterBadgeTone.IDLE)
        ChapterStatus.ANALYZING -> ChapterBadge("Analiz ediliyor", ChapterBadgeTone.ACTIVE)
        ChapterStatus.ANALYZED -> ChapterBadge("Analiz edildi", ChapterBadgeTone.DONE)
        ChapterStatus.TRANSLATING -> ChapterBadge("Çeviriliyor", ChapterBadgeTone.ACTIVE)
        ChapterStatus.TRANSLATED -> ChapterBadge("Çeviri tamam", ChapterBadgeTone.DONE)
        ChapterStatus.ERROR, ChapterStatus.FAILED -> ChapterBadge("Hata", ChapterBadgeTone.ERROR)
        else -> null
    }
}
