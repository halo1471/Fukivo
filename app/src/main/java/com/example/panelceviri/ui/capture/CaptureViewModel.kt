package com.example.panelceviri.ui.capture

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.capture.CaptureResultParser
import com.example.panelceviri.domain.capture.CaptureReadingMode
import com.example.panelceviri.domain.capture.CaptureSession
import com.example.panelceviri.domain.repository.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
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
) : ViewModel() {

    private val state = MutableStateFlow(CaptureUiState())

    val uiState: StateFlow<CaptureUiState> = combine(
        state,
        repository.observeAllFolders(),
    ) { current, folders ->
        current.copy(allFolders = folders)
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

    fun saveSession() {
        val current = state.value
        val selected = current.images.filter { it.url in current.selectedUrls }
        if (selected.isEmpty() || current.chapterName.isBlank()) {
            state.update { it.copy(notice = CaptureNotice.SAVE_INVALID) }
            return
        }

        val folderName = current.targetFolderId?.let { id ->
            current.allFolders.firstOrNull { it.id == id }?.name
        }
        val session = CaptureSession(
            chapterName = current.chapterName.trim(),
            folderId = current.targetFolderId,
            folderName = folderName,
            pageUrl = current.pageUrl,
            pageTitle = current.pageTitle,
            images = selected,
        )
        Log.i(TAG, "CaptureSession hazır: $session")
        state.update { it.copy(notice = CaptureNotice.SESSION_LOGGED) }
    }

    fun consumeNotice() {
        state.update { it.copy(notice = null) }
    }

    private companion object {
        const val TAG = "PanelCeviriCapture"
        const val DEFAULT_CHAPTER_NAME = "Bölüm"
    }
}
