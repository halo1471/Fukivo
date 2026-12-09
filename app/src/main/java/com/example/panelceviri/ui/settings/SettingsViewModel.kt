package com.example.panelceviri.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.extension.ExtensionSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.network.NetworkLogStore
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsStore: ExtensionSettingsStore,
    private val streamPageCache: StreamPageCache,
) : ViewModel() {

    val networkLogEnabled = settingsStore.networkLogEnabled.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    private val _streamCacheBytes = MutableStateFlow(0L)
    val streamCacheBytes: StateFlow<Long> = _streamCacheBytes.asStateFlow()

    fun refreshStreamCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            _streamCacheBytes.value = streamPageCache.sizeBytes()
        }
    }

    fun clearStreamCache() {
        viewModelScope.launch(Dispatchers.IO) {
            streamPageCache.clear()
            _streamCacheBytes.value = streamPageCache.sizeBytes()
        }
    }

    fun setNetworkLogEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setNetworkLogEnabled(enabled)
            NetworkLogStore.setEnabled(enabled)
        }
    }
}
