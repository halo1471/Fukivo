package com.example.panelceviri.ui.capture

import com.example.panelceviri.domain.capture.CaptureImage
import com.example.panelceviri.domain.capture.CaptureReadingMode
import com.example.panelceviri.domain.download.DownloadState
import com.example.panelceviri.domain.model.Folder

data class CaptureUiState(
    val urlText: String = "",
    val pageUrl: String = "",
    val pageTitle: String = "",
    val loadingProgress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val desktopMode: Boolean = false,
    val selector: String = "",
    val isScanning: Boolean = false,
    val scanProgress: Int = 0,
    val showResults: Boolean = false,
    val images: List<CaptureImage> = emptyList(),
    val selectedUrls: Set<String> = emptySet(),
    val chapterName: String = "",
    val targetFolderId: Long? = null,
    val allFolders: List<Folder> = emptyList(),
    val readingMode: CaptureReadingMode = CaptureReadingMode.UNKNOWN,
    val notice: CaptureNotice? = null,
    val download: DownloadState = DownloadState(),
    val isPreparingSave: Boolean = false,
    val showDuplicateWarning: Boolean = false,
) {
    /** Yer tutucu (yüklenemeyen) sayfalar seçilemez ve indirilemez. */
    val selectableImages: List<CaptureImage> get() = images.filter { it.isSelectable }
    val selectedCount: Int get() = selectableImages.count { it.url in selectedUrls }
    val allSelected: Boolean
        get() = selectableImages.isNotEmpty() && selectedCount == selectableImages.size
    val canSave: Boolean
        get() = selectedCount > 0 && chapterName.isNotBlank() && !download.isActive && !isPreparingSave
}

enum class CaptureNotice {
    NO_IMAGES,
    SCAN_FAILED,
    SAVE_INVALID,
    TARGET_FOLDER_REQUIRED,
    INSUFFICIENT_STORAGE,
    BLOB_FAILED,
    PAGED_MODE,
}
