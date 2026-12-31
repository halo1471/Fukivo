package com.fukivo.app.ui.library

import android.content.Context
import com.fukivo.app.R
import com.fukivo.app.data.analysis.TranslationQueueEntry
import com.fukivo.app.data.analysis.TranslationQueueMode
import com.fukivo.app.domain.model.ChapterStatus
import com.fukivo.app.ui.locale.AppLocaleManager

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
    context: Context,
    engineLabel: String,
    paused: Boolean,
    percent: Int,
    completedPages: Int,
    totalPages: Int,
    hasLiveEntry: Boolean,
    chapterPageCount: Int,
): String {
    val localized = AppLocaleManager.localizedContext(context)
    val total = when {
        totalPages > 0 -> totalPages
        !hasLiveEntry && chapterPageCount > 0 -> chapterPageCount
        else -> 0
    }
    if (paused) {
        return if (total > 0) {
            localized.getString(
                R.string.chapter_badge_local_paused_progress,
                engineLabel,
                completedPages,
                total,
            )
        } else {
            localized.getString(R.string.chapter_badge_local_paused, engineLabel)
        }
    }
    return if (total > 0) {
        localized.getString(
            R.string.chapter_badge_local_progress,
            engineLabel,
            percent.coerceIn(0, 100),
            completedPages,
            total,
        )
    } else {
        localized.getString(R.string.chapter_badge_local_preparing, engineLabel)
    }
}

/**
 * Bölüm durumundan rozet üretir. Kuyruk girişi varsa aşama/yüzde canlı gösterilir.
 * `pending`/`captured` gibi ara durumlarda rozet çizilmez (null).
 */
fun chapterBadge(context: Context, status: String, entry: TranslationQueueEntry?): ChapterBadge? {
    val localized = AppLocaleManager.localizedContext(context)
    if (entry != null) {
        if (entry.error != null) {
            return ChapterBadge(
                label = localized.getString(R.string.chapter_badge_error),
                tone = ChapterBadgeTone.ERROR,
                completedPages = entry.completedPages,
                totalPages = entry.totalPages,
                detail = entry.error,
            )
        }
        val combined = entry.mode == TranslationQueueMode.ANALYZE_AND_TRANSLATE
        if (entry.paused) {
            return ChapterBadge(
                label = if (combined) {
                    localized.getString(R.string.chapter_badge_combined_paused)
                } else {
                    localized.getString(R.string.chapter_badge_local_paused_short)
                },
                tone = ChapterBadgeTone.PAUSED,
                percent = entry.percent.coerceIn(0, 100),
                completedPages = entry.completedPages,
                totalPages = entry.totalPages,
            )
        }
        return ChapterBadge(
            label = if (combined) {
                entry.stage.ifBlank { localized.getString(R.string.chapter_badge_combined_queued) }
            } else {
                localized.getString(
                    R.string.chapter_badge_local_stage,
                    entry.stage.ifBlank { localized.getString(R.string.chapter_badge_queued) },
                )
            },
            tone = if (entry.active) ChapterBadgeTone.ACTIVE else ChapterBadgeTone.IDLE,
            percent = if (entry.active || entry.percent > 0) entry.percent.coerceIn(0, 100) else null,
            completedPages = entry.completedPages,
            totalPages = entry.totalPages,
        )
    }

    return when (status) {
        ChapterStatus.RAW -> ChapterBadge(
            localized.getString(R.string.chapter_badge_raw),
            ChapterBadgeTone.IDLE,
        )
        ChapterStatus.ANALYZING -> ChapterBadge(
            localized.getString(R.string.chapter_badge_analyzing),
            ChapterBadgeTone.ACTIVE,
        )
        ChapterStatus.ANALYZED -> ChapterBadge(
            localized.getString(R.string.chapter_badge_analyzed),
            ChapterBadgeTone.DONE,
        )
        ChapterStatus.TRANSLATING -> ChapterBadge(
            localized.getString(R.string.chapter_badge_translating),
            ChapterBadgeTone.ACTIVE,
        )
        ChapterStatus.TRANSLATED -> ChapterBadge(
            localized.getString(R.string.chapter_badge_translated),
            ChapterBadgeTone.DONE,
        )
        ChapterStatus.ERROR, ChapterStatus.FAILED -> ChapterBadge(
            localized.getString(R.string.chapter_badge_error),
            ChapterBadgeTone.ERROR,
        )
        else -> null
    }
}
