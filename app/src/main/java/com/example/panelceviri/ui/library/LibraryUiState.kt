package com.example.panelceviri.ui.library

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
) {
    val isEmpty: Boolean get() = folders.isEmpty() && chapters.isEmpty()
    val isSelectionMode: Boolean get() = selectedFolderIds.isNotEmpty()
}

enum class LibraryNotice {
    INVALID_MOVE,
    OPERATION_FAILED,
}
