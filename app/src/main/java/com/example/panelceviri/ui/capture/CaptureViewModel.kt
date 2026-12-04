package com.example.panelceviri.ui.capture

import android.content.Context
import android.os.StatFs
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.capture.CaptureResultParser
import com.example.panelceviri.data.download.ChapterDownloadManager
import com.example.panelceviri.data.download.ChapterDownloadService
import com.example.panelceviri.domain.capture.CaptureImage
import com.example.panelceviri.domain.capture.CaptureReadingMode
import com.example.panelceviri.domain.download.ChapterDownloadRequest
import com.example.panelceviri.domain.download.DuplicateChapterPolicy
import com.example.panelceviri.domain.repository.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class CaptureViewModel @Inject constructor(
    private val repository: LibraryRepository,
    private val downloadManager: ChapterDownloadManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val state = MutableStateFlow(CaptureUiState())
    private var pendingSave: ChapterDownloadRequest? = null

    val uiState: StateFlow<CaptureUiState> = combine(
        state,
        repository.observeAllFolders(),
        downloadManager.state,
    ) { current, folders, download ->
        current.copy(allFolders = folders, download = download)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CaptureUiState(),
    )

    fun onUrlChanged(value: String) {
        state.update { it.copy(urlText = value) }
    }

    fun onSelectorChanged(value: String) {
        state.update { it.copy(selector = value) }
    }

    fun onPageStarted(url: String) {
        state.update {
            it.copy(
                urlText = url,
                pageUrl = url,
                pageTitle = "",
                chapterName = "",
                isLoading = true,
                loadingProgress = 0,
                isScanning = false,
                scanProgress = 0,
                readingMode = CaptureReadingMode.UNKNOWN,
            )
        }
    }

    fun onPageFinished(url: String) {
        state.update {
            it.copy(
                pageUrl = url,
                isLoading = false,
                loadingProgress = 100,
            )
        }
    }

    fun onProgressChanged(progress: Int) {
        val clamped = progress.coerceIn(0, 100)
        state.update {
            it.copy(
                loadingProgress = clamped,
                isLoading = clamped < 100,
            )
        }
    }

    fun onTitleReceived(title: String) {
        state.update {
            it.copy(
                pageTitle = title,
                chapterName = if (it.chapterName.isBlank()) title else it.chapterName,
            )
        }
    }

    fun onNavigationStateChanged(canGoBack: Boolean, canGoForward: Boolean) {
        state.update {
            it.copy(canGoBack = canGoBack, canGoForward = canGoForward)
        }
    }

    fun toggleDesktopMode() {
        state.update { it.copy(desktopMode = !it.desktopMode) }
    }

    fun beginScan() {
        state.update {
            it.copy(
                isScanning = true,
                scanProgress = 0,
                showResults = false,
                images = emptyList(),
                selectedUrls = emptySet(),
                readingMode = CaptureReadingMode.UNKNOWN,
                notice = null,
            )
        }
    }

    fun updateScanProgress(progress: Int) {
        state.update {
            if (it.isScanning) it.copy(scanProgress = progress.coerceIn(0, 100)) else it
        }
    }

    fun cancelScan() {
        state.update {
            it.copy(isScanning = false, scanProgress = 0)
        }
    }

    /** `@JavascriptInterface` arka plan iş parçacığından çağırır; StateFlow güncellemesi güvenlidir. */
    fun onScanResult(rawJson: String) {
        if (!state.value.isScanning) return

        val parsed = CaptureResultParser.parse(rawJson)
        val images = parsed.images
        val pagedWarning = parsed.warning != null
        state.update { current ->
            when {
                !current.isScanning -> current
                images.isEmpty() -> current.copy(
                    isScanning = false,
                    scanProgress = 0,
                    readingMode = parsed.readingMode,
                    notice = if (pagedWarning) {
                        CaptureNotice.PAGED_MODE
                    } else {
                        CaptureNotice.NO_IMAGES
                    },
                )
                else -> current.copy(
                    isScanning = false,
                    scanProgress = 100,
                    showResults = true,
                    images = images,
                    selectedUrls = images
                        .filter { it.isSelectable }
                        .mapTo(linkedSetOf()) { image -> image.url },
                    chapterName = current.pageTitle.trim().ifBlank { DEFAULT_CHAPTER_NAME },
                    readingMode = parsed.readingMode,
                    notice = if (pagedWarning) CaptureNotice.PAGED_MODE else null,
                )
            }
        }
    }

    fun onScanFailed() {
        state.update {
            it.copy(
                isScanning = false,
                scanProgress = 0,
                notice = CaptureNotice.SCAN_FAILED,
            )
        }
    }

    fun toggleImage(url: String) {
        state.update {
            val image = it.images.firstOrNull { candidate -> candidate.url == url }
            if (image == null || !image.isSelectable) return@update it
            val selected = if (url in it.selectedUrls) {
                it.selectedUrls - url
            } else {
                it.selectedUrls + url
            }
            it.copy(selectedUrls = selected)
        }
    }

    fun toggleSelectAll() {
        state.update {
            it.copy(
                selectedUrls = if (it.allSelected) {
                    emptySet()
                } else {
                    it.selectableImages.mapTo(linkedSetOf()) { image -> image.url }
                },
            )
        }
    }

    fun moveImage(fromIndex: Int, toIndex: Int) {
        state.update {
            if (fromIndex !in it.images.indices || toIndex !in it.images.indices || fromIndex == toIndex) {
                it
            } else {
                val reordered = it.images.toMutableList()
                val moved = reordered.removeAt(fromIndex)
                reordered.add(toIndex, moved)
                it.copy(images = reordered)
            }
        }
    }

    fun backToWeb() {
        state.update { it.copy(showResults = false) }
    }

    fun onChapterNameChanged(value: String) {
        state.update { it.copy(chapterName = value) }
    }

    fun selectTargetFolder(folderId: Long?) {
        state.update { it.copy(targetFolderId = folderId) }
    }

    /**
     * Hedef klasör seçiminden yeni bir kök klasör oluşturur. Oluşan klasörün
     * kimliği [onCreated] ile geri verilir; böylece seçim otomatik yapılabilir.
     */
    fun createFolder(name: String, onCreated: (Long?) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            onCreated(null)
            return
        }
        viewModelScope.launch {
            val folder = runCatching { repository.createFolder(null, trimmed) }.getOrNull()
            onCreated(folder?.id)
        }
    }

    fun setPreparingSave(value: Boolean) {
        state.update { it.copy(isPreparingSave = value) }
    }

    fun onBlobResolutionFailed() {
        state.update {
            it.copy(
                isPreparingSave = false,
                notice = CaptureNotice.BLOB_FAILED,
            )
        }
    }

    /**
     * Seçili sayfaları indirme kuyruğuna hazırlar. [selectedImages] verilmişse
     * blob URL'leri data URL'lerine çevrilmiş hâlde gelir; verilmemişse mevcut
     * seçim kullanılır.
     */
    fun requestSave(userAgent: String, selectedImages: List<CaptureImage>? = null) {
        val current = state.value
        if (current.download.isActive) return

        val selected = selectedImages
            ?: current.images.filter { image -> image.url in current.selectedUrls }
        if (selected.isEmpty() || current.chapterName.isBlank()) {
            state.update { it.copy(notice = CaptureNotice.SAVE_INVALID) }
            return
        }
        val folderId = current.targetFolderId
        if (folderId == null) {
            state.update { it.copy(notice = CaptureNotice.TARGET_FOLDER_REQUIRED) }
            return
        }
        if (!hasEnoughStorage(selected.size)) {
            state.update { it.copy(notice = CaptureNotice.INSUFFICIENT_STORAGE) }
            return
        }

        val request = ChapterDownloadRequest(
            id = UUID.randomUUID().toString(),
            chapterName = current.chapterName.trim(),
            folderId = folderId,
            pageUrl = current.pageUrl,
            pageTitle = current.pageTitle,
            userAgent = userAgent,
            images = selected,
        )

        viewModelScope.launch {
            val existing = runCatching {
                repository.findChapterBySourceUrl(current.pageUrl)
            }.getOrNull()
            if (DuplicateChapterPolicy.shouldWarn(existing?.id, allowDuplicate = false)) {
                pendingSave = request
                state.update { it.copy(showDuplicateWarning = true) }
            } else {
                startDownload(request)
            }
        }
    }

    fun confirmDuplicateSave() {
        val pending = pendingSave ?: return
        pendingSave = null
        state.update { it.copy(showDuplicateWarning = false) }
        startDownload(pending.copy(allowDuplicate = true))
    }

    fun dismissDuplicateWarning() {
        pendingSave = null
        state.update { it.copy(showDuplicateWarning = false) }
    }

    fun cancelDownload() {
        downloadManager.cancel()
    }

    fun retryFailedPages() {
        ChapterDownloadService.start(context)
        downloadManager.retryFailed()
    }

    fun saveWithoutFailedPages() {
        ChapterDownloadService.start(context)
        downloadManager.saveWithoutFailures()
    }

    fun dismissDownloadResult() {
        downloadManager.reset()
    }

    private fun startDownload(request: ChapterDownloadRequest) {
        downloadManager.reset()
        ChapterDownloadService.start(context)
        downloadManager.enqueue(request)
    }

    private fun hasEnoughStorage(pageCount: Int): Boolean {
        val required = pageCount.toLong() * ESTIMATED_PAGE_BYTES
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull() ?: return true
        return stat.availableBytes >= required
    }

    fun consumeNotice() {
        state.update { it.copy(notice = null) }
    }

    private companion object {
        const val TAG = "PanelCeviriCapture"
        const val DEFAULT_CHAPTER_NAME = "Bölüm"

        /** Sayfa başına kaba tahmin; indirme öncesi boş alan uyarısı için. */
        const val ESTIMATED_PAGE_BYTES = 1_500_000L
    }
}
