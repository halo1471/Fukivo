package com.example.panelceviri.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.download.DownloadCoordinator
import com.example.panelceviri.data.settings.DownloadSettingsStore
import com.example.panelceviri.domain.download.DownloadQueueItem
import com.example.panelceviri.domain.download.DownloadQueueStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DownloadsUiState(
    val items: List<DownloadQueueItem> = emptyList(),
    val wifiOnly: Boolean = false,
    val maxConcurrentChapters: Int = DownloadSettingsStore.DEFAULT_MAX_CONCURRENT_CHAPTERS,
) {
    val badgeCount: Int
        get() = items.count {
            it.status == DownloadQueueStatus.PENDING || it.status == DownloadQueueStatus.DOWNLOADING
        }
    val hasPausable: Boolean
        get() = items.any {
            it.status == DownloadQueueStatus.PENDING || it.status == DownloadQueueStatus.DOWNLOADING
        }
    val hasResumable: Boolean
        get() = items.any { it.status == DownloadQueueStatus.PAUSED }
    val hasCompleted: Boolean
        get() = items.any { it.status == DownloadQueueStatus.COMPLETED }
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val coordinator: DownloadCoordinator,
    private val downloadSettingsStore: DownloadSettingsStore,
) : ViewModel() {

    val uiState: StateFlow<DownloadsUiState> = combine(
        coordinator.items,
        downloadSettingsStore.wifiOnly,
        downloadSettingsStore.maxConcurrentChapters,
    ) { items, wifiOnly, maxConcurrent ->
        DownloadsUiState(
            items = items,
            wifiOnly = wifiOnly,
            maxConcurrentChapters = maxConcurrent,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsUiState())

    fun pauseAll() = viewModelScope.launch { runCatching { coordinator.pauseAll() } }

    fun resumeAll() = viewModelScope.launch { runCatching { coordinator.resumeAll() } }

    fun pauseItem(itemId: Long) =
        viewModelScope.launch { runCatching { coordinator.pauseItem(itemId) } }

    fun resumeItem(itemId: Long) =
        viewModelScope.launch { runCatching { coordinator.resumeItem(itemId) } }

    fun cancelItem(itemId: Long) =
        viewModelScope.launch { runCatching { coordinator.cancelItem(itemId) } }

    fun retryItem(itemId: Long) =
        viewModelScope.launch { runCatching { coordinator.retryItem(itemId) } }

    fun saveWithoutFailures(itemId: Long) =
        viewModelScope.launch { runCatching { coordinator.saveItemWithoutFailures(itemId) } }

    fun clearCompleted() =
        viewModelScope.launch { runCatching { coordinator.clearCompleted() } }

    fun moveItemTo(itemId: Long, targetIndex: Int) =
        viewModelScope.launch { runCatching { coordinator.moveItemTo(itemId, targetIndex) } }

    fun moveItemToFront(itemId: Long) =
        viewModelScope.launch { runCatching { coordinator.moveItemToFront(itemId) } }

    fun moveItemToEnd(itemId: Long) =
        viewModelScope.launch { runCatching { coordinator.moveItemToEnd(itemId) } }

    fun setWifiOnly(enabled: Boolean) =
        viewModelScope.launch { runCatching { downloadSettingsStore.setWifiOnly(enabled) } }

    fun setMaxConcurrentChapters(count: Int) =
        viewModelScope.launch { runCatching { downloadSettingsStore.setMaxConcurrentChapters(count) } }
}
