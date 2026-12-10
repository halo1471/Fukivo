package com.example.panelceviri.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.settings.NavigationSettingsStore
import com.example.panelceviri.domain.navigation.MainTab
import com.example.panelceviri.domain.navigation.NavigationPreferences
import com.example.panelceviri.domain.navigation.moveMainTab
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NavigationSettingsUiState(
    val preferences: NavigationPreferences = NavigationPreferences.DEFAULTS,
    val isLoaded: Boolean = false,
)

/** Alt gezinme tercihleri durumu; alt çubuk ve Gezinme ayar ekranı paylaşır. */
@HiltViewModel
class NavigationSettingsViewModel @Inject constructor(
    private val store: NavigationSettingsStore,
) : ViewModel() {

    val uiState: StateFlow<NavigationSettingsUiState> = store.preferences
        .map { preferences -> NavigationSettingsUiState(preferences, isLoaded = true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NavigationSettingsUiState())

    fun setTabVisible(tab: MainTab, visible: Boolean) {
        val next = uiState.value.preferences.withVisible(tab, visible)
        viewModelScope.launch { runCatching { store.save(next) } }
    }

    fun moveTab(tab: MainTab, targetIndex: Int) {
        val current = uiState.value.preferences
        val next = current.copy(order = moveMainTab(current.order, tab, targetIndex))
        viewModelScope.launch { runCatching { store.save(next) } }
    }

    fun reset() {
        viewModelScope.launch { runCatching { store.reset() } }
    }
}
