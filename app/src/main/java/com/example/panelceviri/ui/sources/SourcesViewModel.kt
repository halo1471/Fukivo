package com.example.panelceviri.ui.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.extension.ExtensionSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SourcesViewModel @Inject constructor(
    private val manager: ExtensionManager,
    private val settingsStore: ExtensionSettingsStore,
) : ViewModel() {

    /** Uzantilar ekraniyla ayni veri kaynagi (ExtensionManager -> HostExtensionLoader). */
    val extensions = manager.extensions
    val loading = manager.loading
    val error = manager.error

    val selectedLanguages = settingsStore.selectedLanguagesByExtension.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyMap(),
    )

    val favorites = settingsStore.favoriteSources.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptySet(),
    )

    val showNsfw = settingsStore.showNsfwSources.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    /** Kaynaklar genel dil filtresi (kalıcı). */
    val languageFilter = settingsStore.sourcesLanguageFilter.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    fun refresh() {
        manager.reload()
    }

    fun toggleFavorite(key: String) {
        viewModelScope.launch { settingsStore.toggleFavoriteSource(key) }
    }

    fun setShowNsfw(show: Boolean) {
        viewModelScope.launch { settingsStore.setShowNsfwSources(show) }
    }

    fun setLanguageFilter(language: String?) {
        viewModelScope.launch { settingsStore.setSourcesLanguageFilter(language) }
    }
}
