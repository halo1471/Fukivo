package com.example.panelceviri.ui.extensions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.HostEnvironment
import com.example.panelceviri.extension.HostExtension
import com.example.panelceviri.extension.debug.ExtensionDiagnostics
import com.example.panelceviri.extension.debug.HttpDiagnosticResult
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.network.NetworkLogStore
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SourceTestState {
    data object Loading : SourceTestState
    data class Titles(val titles: List<String>) : SourceTestState
    data class Failure(
        val text: String,
        val missingClass: String?,
        val cloudflare: Boolean = false,
    ) : SourceTestState
}

@HiltViewModel
class ExtensionsViewModel @Inject constructor(
    private val manager: ExtensionManager,
    private val settingsStore: ExtensionSettingsStore,
) : ViewModel() {

    val extensions = manager.extensions
    val loading = manager.loading
    val error = manager.error

    private val _tests = MutableStateFlow<Map<String, SourceTestState>>(emptyMap())
    val tests = _tests.asStateFlow()

    private val _diagnostics = MutableStateFlow<Map<String, HttpDiagnosticResult>>(emptyMap())
    val diagnostics = _diagnostics.asStateFlow()

    val networkLogEnabled = settingsStore.networkLogEnabled.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    val networkLog = NetworkLogStore.state

    /** Eklenti basina secilen diller; tek okuma noktasi DataStore'dur. */
    val selectedLanguages = settingsStore.selectedLanguagesByExtension.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyMap(),
    )

    init {
        viewModelScope.launch {
            settingsStore.networkLogEnabled.collect { enabled ->
                NetworkLogStore.setEnabled(enabled)
            }
        }
    }

    fun refresh() {
        manager.reload()
    }

    fun trustAndLoad(signatureHash: String) {
        viewModelScope.launch { manager.trust(signatureHash) }
    }

    fun uninstall(pkgName: String) {
        manager.uninstall(pkgName)
    }

    fun testPopular(extension: HostExtension, source: Source) {
        val key = sourceKey(extension, source)
        _tests.update { it + (key to SourceTestState.Loading) }

        viewModelScope.launch {
            val result = ExtensionDiagnostics.testPopular(source)
            _tests.update {
                it + (
                    key to result.fold(
                        onSuccess = { titles -> SourceTestState.Titles(titles) },
                        onFailure = { throwable ->
                            SourceTestState.Failure(
                                text = ExtensionDiagnostics.formatFailure(throwable),
                                missingClass = ExtensionDiagnostics.formatMissingClass(throwable),
                                cloudflare = ExtensionDiagnostics.isCloudflareFailure(throwable),
                            )
                        },
                    )
                    )
            }
        }
    }

    fun runHttpDiagnostic(extension: HostExtension, source: Source) {
        val httpSource = source as? HttpSource ?: return
        val key = sourceKey(extension, source)

        viewModelScope.launch {
            val result = ExtensionDiagnostics.httpDiagnostic(
                network = HostEnvironment.networkHelper,
                url = httpSource.baseUrl,
            )
            _diagnostics.update { it + (key to result) }
        }
    }

    fun setNetworkLogEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setNetworkLogEnabled(enabled)
            NetworkLogStore.setEnabled(enabled)
        }
    }

    fun setSelectedLanguages(pkgName: String, languages: Set<String>) {
        viewModelScope.launch {
            settingsStore.setSelectedLanguages(pkgName, languages)
        }
    }

    fun clearNetworkLog() {
        NetworkLogStore.clear()
    }

    private fun sourceKey(extension: HostExtension, source: Source): String =
        "${extension.pkgName}#${source.id}"
}
