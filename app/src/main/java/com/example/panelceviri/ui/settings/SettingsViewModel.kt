package com.example.panelceviri.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.store.ExtensionUpdateInterval
import com.example.panelceviri.extension.store.ExtensionUpdateScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.network.NetworkLogStore
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsStore: ExtensionSettingsStore,
    private val streamPageCache: StreamPageCache,
    private val extensionUpdateScheduler: ExtensionUpdateScheduler,
) : ViewModel() {

    val networkLogEnabled = settingsStore.networkLogEnabled.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    private val _streamCacheBytes = MutableStateFlow(0L)
    val streamCacheBytes: StateFlow<Long> = _streamCacheBytes.asStateFlow()

    val extensionUpdateInterval = settingsStore.extensionUpdateInterval
        .map(ExtensionUpdateInterval::fromValue)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExtensionUpdateInterval.OFF)

    val extensionUpdateWifiOnly = settingsStore.extensionUpdateWifiOnly
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setExtensionUpdateInterval(interval: ExtensionUpdateInterval) {
        viewModelScope.launch { extensionUpdateScheduler.setInterval(interval) }
    }

    fun setExtensionUpdateWifiOnly(enabled: Boolean) {
        viewModelScope.launch { extensionUpdateScheduler.setWifiOnly(enabled) }
    }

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
