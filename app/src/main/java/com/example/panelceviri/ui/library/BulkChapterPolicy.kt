package com.example.panelceviri.ui.library

import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.ChapterStatus

/** Toplu kuyruğa alma bölümlenmesi: kuyruğa gidecek ID'ler ve atlanan sayısı. */
internal data class BulkChapterPartition(
    val toQueue: List<Long>,
    val skippedCount: Int,
)

/**
 * Toplu OCR (tarama) kuralı: durumu zaten ANALYZED veya TRANSLATED olan
 * bölümler atlanır; kuyrukta/işlemde olanlar (ANALYZING, TRANSLATING) da
 * ikinci kez kuyruğa alınmaz. Yalnızca RAW / ERROR (ve eski PENDING/FAILED)
 * durumundakiler tarama kuyruğuna gider.
 */
internal fun partitionBulkScan(
    chapters: List<Chapter>,
    selectedIds: Set<Long>,
): BulkChapterPartition {
    val selected = chapters.filter { it.id in selectedIds }
    val toQueue = selected.filter { chapter ->
        chapter.status !in SCAN_SKIP_STATUSES
    }.map { it.id }
    return BulkChapterPartition(toQueue, (selected.size - toQueue.size).coerceAtLeast(0))
}

/**
 * Toplu çeviri kuralı: durumu zaten TRANSLATED olan bölümler atlanır.
 * ANALYZED olanlar OCR yeniden çalıştırılmadan, mevcut baloncuklarla
 * doğrudan çeviri kuyruğuna gider (koşucu ANALYZED durumunda analiz
 * adımını atlar).
 */
internal fun partitionBulkTranslate(
    chapters: List<Chapter>,
    selectedIds: Set<Long>,
): BulkChapterPartition {
    val selected = chapters.filter { it.id in selectedIds }
    val toQueue = selected.filter { chapter ->
        chapter.status !in TRANSLATE_SKIP_STATUSES
    }.map { it.id }
    return BulkChapterPartition(toQueue, (selected.size - toQueue.size).coerceAtLeast(0))
}

private val SCAN_SKIP_STATUSES = setOf(
    ChapterStatus.ANALYZED,
    ChapterStatus.ANALYZING,
    ChapterStatus.TRANSLATED,
    ChapterStatus.TRANSLATING,
)

private val TRANSLATE_SKIP_STATUSES = setOf(
    ChapterStatus.TRANSLATED,
    ChapterStatus.TRANSLATING,
)
