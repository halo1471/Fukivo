package com.example.panelceviri.ui.extensions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.extension.ExtensionContentWarning
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.extension.store.AvailableExtension
import com.example.panelceviri.extension.store.DEFAULT_STORE_URL
import com.example.panelceviri.extension.store.ExtensionStoreRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingInstall(
    val extension: AvailableExtension,
    val file: File,
    val sha256: String,
)

data class ExtensionStoreUiState(
    val loading: Boolean = false,
    val storeName: String? = null,
    val signingKey: String? = null,
    val extensions: List<AvailableExtension> = emptyList(),
    val installedPackages: Set<String> = emptySet(),
    val query: String = "",
    val language: String? = null,
    val showNsfw: Boolean = false,
    val installingPkg: String? = null,
    val pendingInstall: PendingInstall? = null,
    val error: String? = null,
    val message: String? = null,
) {
    val languages: List<String>
        get() = extensions.map { it.lang }.filter { it.isNotBlank() }.distinct().sorted()

    val filtered: List<AvailableExtension>
        get() = extensions.filter { extension ->
            val matchesQuery = query.isBlank() ||
                extension.name.contains(query, ignoreCase = true) ||
                extension.pkgName.contains(query, ignoreCase = true)
            val matchesLanguage = language == null ||
                extension.lang == language ||
                extension.sources.any { it.lang == language }
            val matchesNsfw = showNsfw || extension.contentWarning != ExtensionContentWarning.NSFW
            matchesQuery && matchesLanguage && matchesNsfw
        }
}

@HiltViewModel
class ExtensionStoreViewModel @Inject constructor(
    private val repository: ExtensionStoreRepository,
    private val manager: ExtensionManager,
) : ViewModel() {

    private val _state = MutableStateFlow(ExtensionStoreUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            manager.extensions.collect { installed ->
                _state.update { current ->
                    current.copy(installedPackages = installed.map { it.pkgName }.toSet())
                }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, message = null) }
            repository.refresh(DEFAULT_STORE_URL)
                .onSuccess { index ->
                    _state.update {
                        it.copy(
                            loading = false,
                            storeName = index.storeName,
                            signingKey = index.signingKey,
                            extensions = index.extensions,
                        )
                    }
                }
                .onFailure { throwable ->
                    _state.update {
                        it.copy(
                            loading = false,
                            error = throwable.message ?: throwable.javaClass.simpleName,
                        )
                    }
                }
        }
    }

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun setLanguage(language: String?) {
        _state.update { it.copy(language = language) }
    }

    fun setShowNsfw(showNsfw: Boolean) {
        _state.update { it.copy(showNsfw = showNsfw) }
    }

    fun install(extension: AvailableExtension) {
        viewModelScope.launch {
            _state.update {
                it.copy(installingPkg = extension.pkgName, error = null, message = null)
            }

            runCatching { manager.downloadApk(extension.apkUrl) }
                .onSuccess { apk ->
                    _state.update {
                        it.copy(
                            installingPkg = null,
                            pendingInstall = PendingInstall(extension, apk.file, apk.sha256),
                        )
                    }
                }
                .onFailure { throwable ->
                    _state.update {
                        it.copy(
                            installingPkg = null,
                            error = throwable.message ?: "APK indirilemedi",
                        )
                    }
                }
        }
    }

    fun confirmInstall() {
        val pending = _state.value.pendingInstall ?: return

        viewModelScope.launch {
            manager.trust(pending.sha256)
            val launched = manager.installApk(pending.file)
            _state.update {
                it.copy(
                    pendingInstall = null,
                    message = if (launched) {
                        "Sistem yukleyicisi acildi."
                    } else {
                        "Bilinmeyen kaynak iznini acip tekrar deneyin."
                    },
                )
            }
        }
    }

    fun dismissPendingInstall() {
        _state.update { it.copy(pendingInstall = null) }
    }

    fun uninstall(pkgName: String) {
        manager.uninstall(pkgName)
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, error = null) }
    }
}
