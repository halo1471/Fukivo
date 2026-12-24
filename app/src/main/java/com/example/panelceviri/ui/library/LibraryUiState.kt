package com.example.panelceviri.ui.library

import com.example.panelceviri.data.analysis.TranslationQueueEntry
import com.example.panelceviri.domain.download.ChapterAvailability
import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder

/** Bir bölümde kalıcı işaretçilerle kısmen bitmiş aşama ilerlemesi. */
data class ChapterStageProgress(
    val stage: String,
    val completed: Int,
    val total: Int,
)

data class LibraryUiState(
    val currentFolderId: Long? = null,
    val currentParentId: Long? = null,
    val breadcrumb: List<Folder> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val chapters: List<Chapter> = emptyList(),
    val allFolders: List<Folder> = emptyList(),
    val selectedFolderIds: Set<Long> = emptySet(),
    val selectedChapterIds: Set<Long> = emptySet(),
    val queueEntries: Map<Long, TranslationQueueEntry> = emptyMap(),
    val partialProgress: Map<Long, ChapterStageProgress> = emptyMap(),
    val chapterCovers: Map<Long, String> = emptyMap(),
    val folderCovers: Map<Long, String> = emptyMap(),
    val notice: LibraryNotice? = null,
    val isLoaded: Boolean = false,
    val installedPackageNames: Set<String> = emptySet(),
    val sourceScanReady: Boolean = false,
) {
    val isEmpty: Boolean get() = folders.isEmpty() && chapters.isEmpty()
    val isFolderSelectionMode: Boolean get() = selectedFolderIds.isNotEmpty()
    val isChapterSelectionMode: Boolean get() = selectedChapterIds.isNotEmpty()
    val isSelectionMode: Boolean get() = isFolderSelectionMode || isChapterSelectionMode
    val allChaptersSelected: Boolean
        get() = chapters.isNotEmpty() && selectedChapterIds.containsAll(chapters.map { it.id })
}

fun chapterExtensionSource(chapter: Chapter): Boolean =
    !chapter.sourceId.isNullOrBlank()

fun chapterSourceInstalled(chapter: Chapter, installedPackageNames: Set<String>): Boolean {
    val sourceId = chapter.sourceId?.trim().orEmpty()
    return sourceId.isEmpty() || sourceId in installedPackageNames
}

fun chapterSourceMissing(
    chapter: Chapter,
    installedPackageNames: Set<String>,
    sourceScanReady: Boolean,
): Boolean =
    sourceScanReady &&
        chapterExtensionSource(chapter) &&
        !chapterSourceInstalled(chapter, installedPackageNames)

fun chapterAvailability(
    chapter: Chapter,
    installedPackageNames: Set<String>,
): ChapterAvailability =
    ChapterAvailability.of(
        pageCount = chapter.pageCount,
        sourceInstalled = chapterSourceInstalled(chapter, installedPackageNames),
    )

sealed interface LibraryNotice {
    data object InvalidMove : LibraryNotice
    data object OperationFailed : LibraryNotice
    data object AlreadyQueued : LibraryNotice

    /** Toplu tarama özeti: [queued] kuyruğa alındı, [skipped] zaten taranmış atlandı. */
    data class BulkScanSummary(val queued: Int, val skipped: Int) : LibraryNotice

    /** Toplu çeviri özeti: [queued] kuyruğa alındı, [skipped] zaten çevrilmiş atlandı. */
    data class BulkTranslateSummary(val queued: Int, val skipped: Int) : LibraryNotice

    /** Toplu algıla + çevir özeti: [queued] bölüm kuyruğa alındı. */
    data class BulkAnalyzeTranslateSummary(val queued: Int) : LibraryNotice

    /** SmartStitch özeti: [pages] yeni güvenli sayfa; 0 ise uygulanmadı. */
    data class SmartStitchSummary(val pages: Int) : LibraryNotice

    /** Koharu işlem hattı veya temizleme sonucu mesajı. */
    data class KoharuResult(val message: String, val isError: Boolean) : LibraryNotice

    /** Kullanıcı iptali: [completed] o ana kadar kaydedilen sayfa, [total] toplam sayfa. */
    data class WorkCancelled(val completed: Int, val total: Int) : LibraryNotice

    /** Kullanıcı duraklatması: tamamlanan sayfalar korunur. */
    data class WorkPaused(val completed: Int, val total: Int) : LibraryNotice
}
