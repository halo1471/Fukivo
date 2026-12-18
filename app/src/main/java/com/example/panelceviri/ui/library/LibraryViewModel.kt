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
    private val analysisRepository: com.example.panelceviri.data.analysis.ChapterAnalysisRepository,
) : ViewModel() {

    private val currentFolderId = MutableStateFlow<Long?>(null)
    private val selectedFolderIds = MutableStateFlow<Set<Long>>(emptySet())
    private val selectedChapterIds = MutableStateFlow<Set<Long>>(emptySet())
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
        combine(baseUiState, selectedChapterIds) { currentState, chapterIds ->
            val validIds = chapterIds.filterTo(mutableSetOf()) { id ->
                currentState.chapters.any { it.id == id }
            }
            currentState.copy(selectedChapterIds = validIds)
        },
        extensionManager.extensions,
        extensionManager.loading,
        translationQueue.entries,
    ) { currentState, extensions, loading, entries ->
        currentState.copy(
            installedPackageNames = extensions.mapTo(linkedSetOf()) { it.pkgName },
            sourceScanReady = !loading,
            queueEntries = entries,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
    )

    fun openFolder(folderId: Long?) {
        currentFolderId.value = folderId
        selectedFolderIds.value = emptySet()
        selectedChapterIds.value = emptySet()
    }

    fun toggleSelection(folderId: Long) {
        selectedChapterIds.value = emptySet()
        selectedFolderIds.update { selected ->
            if (folderId in selected) selected - folderId else selected + folderId
        }
    }

    fun clearSelection() {
        selectedFolderIds.value = emptySet()
        selectedChapterIds.value = emptySet()
    }

    fun toggleChapterSelection(chapterId: Long) {
        selectedFolderIds.value = emptySet()
        selectedChapterIds.update { selected ->
            if (chapterId in selected) selected - chapterId else selected + chapterId
        }
    }

    fun clearChapterSelection() {
        selectedChapterIds.value = emptySet()
    }

    /** Bölüm listesindeki tüm bölümleri tek tıkla seçer; hepsi seçiliyse kaldırır. */
    fun toggleSelectAllChapters() {
        val ids = uiState.value.chapters.mapTo(linkedSetOf()) { it.id }
        selectedFolderIds.value = emptySet()
        selectedChapterIds.update { current ->
            if (ids.isNotEmpty() && current.containsAll(ids)) emptySet() else ids
        }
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

    /** Bölüm aksiyonları: analiz/çeviri kuyruğuna gönderir (TRANSLATE gerçek hattı çalıştırır). */
    fun scanChapter(chapterId: Long) = enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.SCAN)

    fun translateChapter(chapterId: Long) = enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.TRANSLATE)

    fun clearChapterTranslation(chapterId: Long) =
        enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.CLEAR_TRANSLATION)

    fun clearChapterDetection(chapterId: Long) =
        enqueueTranslation(chapterId, com.example.panelceviri.data.analysis.TranslationQueueMode.CLEAR_DETECTION)

    /** Webtoon ise sayfaları akıllı dilimler; sonuç Snackbar ile bildirilir. */
    fun restitchChapter(chapterId: Long) {
        viewModelScope.launch {
            val pages = runCatching { analysisRepository.restitchChapter(chapterId) }.getOrDefault(0)
            notice.value = LibraryNotice.SmartStitchSummary(pages)
        }
    }

    /**
     * Seçili bölümleri toplu tarar; zaten ANALYZED/TRANSLATED olanları atlar.
     * Hepsi atlanmışsa kuyruğa hiçbir şey eklemez ve özet Snackbar gösterir.
     */
    fun bulkScanChapters() {
        val partition = partitionBulkScan(uiState.value.chapters, selectedChapterIds.value.toSet())
        viewModelScope.launch {
            val queued = enqueueMany(
                partition.toQueue,
                com.example.panelceviri.data.analysis.TranslationQueueMode.SCAN,
            )
            notice.value = LibraryNotice.BulkScanSummary(queued, partition.skippedCount)
        }
    }

    /**
     * Seçili bölümleri toplu çeviri kuyruğuna alır; zaten TRANSLATED olanları
     * atlar. ANALYZED bölümler OCR yeniden çalıştırılmadan doğrudan çeviriye gider.
     */
    fun bulkTranslateChapters() {
        val partition = partitionBulkTranslate(uiState.value.chapters, selectedChapterIds.value.toSet())
        viewModelScope.launch {
            val queued = enqueueMany(
                partition.toQueue,
                com.example.panelceviri.data.analysis.TranslationQueueMode.TRANSLATE,
            )
            notice.value = LibraryNotice.BulkTranslateSummary(queued, partition.skippedCount)
        }
    }

    fun bulkDeleteChapters() {
        val ids = selectedChapterIds.value.toSet()
        if (ids.isEmpty()) return
        perform {
            repository.deleteChapters(ids)
            selectedChapterIds.value = emptySet()
        }
    }

    /** Toplu çeviri temizleme: OCR/kutular korunur; çeviri + render yamaları gider, bölüm ANALYZED olur. Temizleme sonrası seçim temizlenir. */
    fun bulkClearTranslations() {
        val ids = selectedChapterIds.value.toSet()
        if (ids.isEmpty()) return
        enqueueChapters(ids, com.example.panelceviri.data.analysis.TranslationQueueMode.CLEAR_TRANSLATION)
        selectedChapterIds.value = emptySet()
    }

    /** Toplu algılama (OCR) temizleme: baloncuk/sınır/yama verileri sıfırlanır, bölüm RAW olur. Temizleme sonrası seçim temizlenir. */
    fun bulkClearDetection() {
        val ids = selectedChapterIds.value.toSet()
        if (ids.isEmpty()) return
        enqueueChapters(ids, com.example.panelceviri.data.analysis.TranslationQueueMode.CLEAR_DETECTION)
        selectedChapterIds.value = emptySet()
    }

    private fun enqueueTranslation(
        chapterId: Long,
        mode: com.example.panelceviri.data.analysis.TranslationQueueMode,
    ) {
        viewModelScope.launch {
            val added = runCatching { translationQueue.enqueue(chapterId, mode) }.getOrDefault(false)
            if (!added) notice.value = LibraryNotice.AlreadyQueued
        }
    }

    private fun enqueueChapters(
        chapterIds: Collection<Long>,
        mode: com.example.panelceviri.data.analysis.TranslationQueueMode,
    ) {
        if (chapterIds.isEmpty()) return
        viewModelScope.launch {
            enqueueMany(chapterIds, mode)
        }
    }

    /** Verilen bölümleri kuyruğa alır; gerçekten eklenen sayısı döner (kuyruk tekilleştirmesi sonrası). */
    private suspend fun enqueueMany(
        chapterIds: Collection<Long>,
        mode: com.example.panelceviri.data.analysis.TranslationQueueMode,
    ): Int {
        var added = 0
        chapterIds.forEach { chapterId ->
            val ok = runCatching { translationQueue.enqueue(chapterId, mode) }.getOrDefault(false)
            if (ok) added++
        }
        return added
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
            selectedChapterIds.value = emptySet()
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
                notice.value = LibraryNotice.InvalidMove
            } catch (_: Throwable) {
                notice.value = LibraryNotice.OperationFailed
            }
        }
    }
}
