package com.example.panelceviri.ui.extensions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.extension.store.ExtensionUpdate
import com.example.panelceviri.extension.store.ExtensionUpdateChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class ExtensionUpdateViewModel @Inject constructor(
    private val checker: ExtensionUpdateChecker,
) : ViewModel() {
    val pendingUpdates = checker.pendingUpdates
    val checking = checker.checking
    val lastCheckedAt = checker.lastCheckedAt
    val error = checker.error
    val updateRunning = checker.updateRunning
    val updateProgress = checker.updateProgress
    val updateSummary = checker.updateSummary

    fun checkForUpdates() {
        viewModelScope.launch { checker.checkForUpdates() }
    }

    fun update(update: ExtensionUpdate) {
        viewModelScope.launch { checker.update(update) }
    }

    fun updateAll() {
        viewModelScope.launch { checker.updateAll() }
    }

    fun clearUpdateSummary() = checker.clearUpdateSummary()
}
