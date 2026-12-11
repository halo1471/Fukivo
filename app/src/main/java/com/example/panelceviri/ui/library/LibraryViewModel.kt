package com.example.panelceviri.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.domain.library.InvalidMoveException
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.domain.library.LibraryTree
import com.example.panelceviri.domain.repository.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repository: LibraryRepository,
    private val extensionManager: ExtensionManager,
    private val translationQueue: com.example.panelceviri.data.analysis.ChapterTranslationQueue,
) : ViewModel() {

    private val currentFolderId = MutableStateFlow<Long?>(null)
    private val selectedFolderIds = MutableStateFlow<Set<Long>>(emptySet())
    private val notice = MutableStateFlow<LibraryNotice?>(null)

    private val chapters = currentFolderId.flatMapLatest { folderId ->
        if (folderId == null) flowOf(emptyList()) else repository.observeChapters(folderId)
    }

    private val baseUiState = combine(
        repository.observeAllFolders(),
        currentFolderId,
        selectedFolderIds,
        chapters,
        notice,
    ) { allFolders, currentId, selectedIds, chapterList, currentNotice ->
        val currentFolder = allFolders.firstOrNull { it.id == currentId }
        val validSelection = selectedIds.filterTo(mutableSetOf()) { id ->
            allFolders.any { it.id == id }
        }

        LibraryUiState(
            currentFolderId = currentFolder?.id,
            currentParentId = currentFolder?.parentId,
            breadcrumb = LibraryTree.breadcrumb(allFolders, currentFolder?.id),
            folders = LibraryTree.children(allFolders, currentFolder?.id),
            chapters = chapterList,
            allFolders = allFolders,
            selectedFolderIds = validSelection,
            notice = currentNotice,
            isLoaded = true,
        )
    }

    val uiState = combine(
        baseUiState,
        extensionManager.extensions,
        extensionManager.loading,
    ) { currentState, extensions, loading ->
        currentState.copy(
            installedPackageNames = extensions.mapTo(linkedSetOf()) { it.pkgName },
            sourceScanReady = !loading,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
    )

    fun openFolder(folderId: Long?) {
        currentFolderId.value = folderId
        selectedFolderIds.value = emptySet()
    }

    fun toggleSelection(folderId: Long) {
        selectedFolderIds.update { selected ->
            if (folderId in selected) selected - folderId else selected + folderId
        }
    }

    fun clearSelection() {
        selectedFolderIds.value = emptySet()
    }

    fun createFolder(name: String) {
        perform {
            repository.createFolder(currentFolderId.value, name)
        }
    }

    fun renameFolder(folderId: Long, newName: String) {
        perform {
            repository.renameFolder(folderId, newName)
        }
    }

    fun moveFolders(folderIds: Set<Long>, targetParentId: Long?) {
        if (folderIds.isEmpty()) return
        perform {
            repository.moveFolders(folderIds, targetParentId)
            selectedFolderIds.value = emptySet()
        }
    }

    fun deleteFolders(folderIds: Set<Long>) {
        if (folderIds.isEmpty()) return
        perform {
            repository.deleteFolders(folderIds)
            selectedFolderIds.value = selectedFolderIds.value - folderIds
        }
    }

    /** Bölüm aksiyonları: analiz/çeviri kuyruğuna gönderir (10-a: çeviri yalnızca analiz). */
    fun scanChapter(chapterId: Long) = enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.SCAN)

    fun translateChapter(chapterId: Long) = enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.TRANSLATE)

    fun clearChapterTranslation(chapterId: Long) =
        enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.CLEAR_TRANSLATION)

    fun clearChapterDetection(chapterId: Long) =
        enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.CLEAR_DETECTION)

    private fun enqueueTranslation(
        chapterId: Long,
        mode: com.example.panelceviri.data.analysis.TranslationQueueMode,
    ) {
        viewModelScope.launch {
            runCatching { translationQueue.enqueue(chapterId, mode) }
        }
    }

    fun renameChapter(chapterId: Long, newName: String) {
        perform {
            repository.renameChapter(chapterId, newName)
        }
    }

    fun deleteChapter(chapterId: Long) {
        perform {
            repository.deleteChapter(chapterId)
        }
    }

    fun moveChapters(chapterIds: Set<Long>, targetParentId: Long?) {
        if (chapterIds.isEmpty()) return
        perform {
            repository.moveChapters(chapterIds, targetParentId)
        }
    }

    fun clearNotice() {
        notice.value = null
    }

    private fun perform(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (_: InvalidMoveException) {
                notice.value = LibraryNotice.INVALID_MOVE
            } catch (_: Throwable) {
                notice.value = LibraryNotice.OPERATION_FAILED
            }
        }
    }
}
