package com.example.panelceviri.ui.extensions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.ExtensionTrustStore
import com.example.panelceviri.extension.HostEnvironment
import com.example.panelceviri.extension.HostExtension
import com.example.panelceviri.extension.SequentialUninstaller
import com.example.panelceviri.extension.UninstallOutcome
import com.example.panelceviri.extension.UninstallSummary
import com.example.panelceviri.extension.debug.ExtensionDiagnostics
import com.example.panelceviri.extension.debug.HttpDiagnosticResult
import com.example.panelceviri.ui.sourcebrowse.SourceImageLoaderProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.network.NetworkLogStore
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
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
    private val trustStore: ExtensionTrustStore,
    private val imageLoaderProvider: SourceImageLoaderProvider,
) : ViewModel() {

    val extensions = manager.extensions
    val loading = manager.loading
    val error = manager.error

    val trustedSignatures = trustStore.trustedSignatures.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptySet(),
    )

    val storeSigningKeys = trustStore.storeSigningKeys.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptySet(),
    )

    private val _uninstallState = MutableStateFlow(UninstallState())
    val uninstallState = _uninstallState.asStateFlow()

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

    fun revokeTrustedSignature(signatureHash: String) {
        viewModelScope.launch { manager.revokeTrustedSignature(signatureHash) }
    }

    fun isPackageInstalled(pkgName: String): Boolean = manager.isPackageInstalled(pkgName)

    fun removeOne(
        pkgName: String,
        uninstallOne: suspend (String) -> UninstallOutcome,
    ) {
        removePackages(listOf(pkgName), uninstallOne)
    }

    fun removeSelected(uninstallOne: suspend (String) -> UninstallOutcome) {
        val pkgNames = _uninstallState.value.selectedPkgNames.sorted()
        removePackages(pkgNames, uninstallOne)
    }

    fun startSelection() = _uninstallState.update { it.copy(selectionMode = true, summary = null) }

    fun cancelSelection() = _uninstallState.update {
        it.copy(selectionMode = false, selectedPkgNames = emptySet(), summary = null)
    }

    fun toggleSelection(pkgName: String) = _uninstallState.update { current ->
        val selected = if (pkgName in current.selectedPkgNames) {
            current.selectedPkgNames - pkgName
        } else {
            current.selectedPkgNames + pkgName
        }
        current.copy(selectedPkgNames = selected)
    }

    fun selectAllInstalled() = _uninstallState.update { current ->
        current.copy(selectedPkgNames = manager.extensions.value.mapTo(linkedSetOf()) { it.pkgName })
    }

    fun clearSelection() = _uninstallState.update { it.copy(selectedPkgNames = emptySet()) }

    fun clearUninstallSummary() = _uninstallState.update { it.copy(summary = null) }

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

    private fun removePackages(
        pkgNames: List<String>,
        uninstallOne: suspend (String) -> UninstallOutcome,
    ) {
        if (_uninstallState.value.running) return
        val packages = pkgNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (packages.isEmpty()) return

        val originalSourceIds = sourceIdsForPackages(packages)
        _uninstallState.update { it.copy(running = true, summary = null) }

        viewModelScope.launch {
            try {
                val summary = SequentialUninstaller.run(packages, uninstallOne)
                manager.loadNow()
                val currentSourceIds = allSourceIds()
                imageLoaderProvider.remove(originalSourceIds - currentSourceIds)

                _uninstallState.update { current ->
                    current.copy(
                        running = false,
                        selectionMode = false,
                        selectedPkgNames = emptySet(),
                        summary = summary,
                    )
                }
            } catch (cancellation: CancellationException) {
                _uninstallState.update { it.copy(running = false) }
                throw cancellation
            } catch (_: Throwable) {
                _uninstallState.update { current ->
                    current.copy(
                        running = false,
                        summary = UninstallSummary(removed = 0, cancelled = 0, failed = packages.size),
                    )
                }
            }
        }
    }

    private fun sourceIdsForPackages(pkgNames: Collection<String>): Set<Long> {
        val names = pkgNames.toSet()
        return manager.extensions.value
            .filter { it.pkgName in names }
            .flatMap { it.sources }
            .mapTo(linkedSetOf()) { it.id }
    }

    private fun allSourceIds(): Set<Long> =
        manager.extensions.value.flatMap { it.sources }.mapTo(linkedSetOf()) { it.id }

    private fun sourceKey(extension: HostExtension, source: Source): String =
        "${extension.pkgName}#${source.id}"
}

data class UninstallState(
    val selectionMode: Boolean = false,
    val selectedPkgNames: Set<String> = emptySet(),
    val running: Boolean = false,
    val summary: UninstallSummary? = null,
)
