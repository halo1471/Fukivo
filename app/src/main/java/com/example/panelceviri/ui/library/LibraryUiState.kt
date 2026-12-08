package com.example.panelceviri.ui.library

import com.example.panelceviri.domain.download.ChapterAvailability
import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder

data class LibraryUiState(
    val currentFolderId: Long? = null,
    val currentParentId: Long? = null,
    val breadcrumb: List<Folder> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val chapters: List<Chapter> = emptyList(),
    val allFolders: List<Folder> = emptyList(),
    val selectedFolderIds: Set<Long> = emptySet(),
    val notice: LibraryNotice? = null,
    val isLoaded: Boolean = false,
    val installedPackageNames: Set<String> = emptySet(),
    val sourceScanReady: Boolean = false,
) {
    val isEmpty: Boolean get() = folders.isEmpty() && chapters.isEmpty()
    val isSelectionMode: Boolean get() = selectedFolderIds.isNotEmpty()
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

enum class LibraryNotice {
    INVALID_MOVE,
    OPERATION_FAILED,
}
