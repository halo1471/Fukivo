package com.example.panelceviri.ui.extensions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.extension.ExtensionContentWarning
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.extension.ExtensionTrustStore
import com.example.panelceviri.extension.InstallLaunch
import com.example.panelceviri.extension.LibVersion
import com.example.panelceviri.extension.SignatureHasher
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
    /** Indirme butunlugu icin dosya ozeti (guven icin degil). */
    val sha256: String,
    /** Imza sertifikasi SHA-256 ozetleri (guven anahtari). */
    val signatureHashes: Set<String>,
    /** Magaza `signingKey` ile eslesiyor mu (otomatik guven). */
    val storeKeyMatches: Boolean,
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
    val awaitingInstallPermission: Boolean = false,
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
    private val trustStore: ExtensionTrustStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ExtensionStoreUiState())
    val state = _state.asStateFlow()

    /** Izni verip geri donunce yeniden kurulacak dosya. */
    private var awaitingPermissionFile: File? = null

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
                    trustStore.rememberStoreSigningKey(index.signingKey)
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

            runCatching {
                val apk = manager.downloadApk(extension.apkUrl)
                val inspection = manager.inspectApk(apk.file).getOrThrow()
                apk to inspection
            }.onSuccess { (apk, inspection) ->
                val problem = validate(extension, inspection.packageName, inspection.libVersion)
                if (problem != null) {
                    _state.update { it.copy(installingPkg = null, error = problem) }
                    return@onSuccess
                }

                val storeKey = SignatureHasher.normalizeKey(extension.storeSigningKey)
                val matches = storeKey.isNotEmpty() && storeKey in inspection.signatureHashes

                _state.update {
                    it.copy(
                        installingPkg = null,
                        pendingInstall = PendingInstall(
                            extension = extension,
                            file = apk.file,
                            sha256 = apk.sha256,
                            signatureHashes = inspection.signatureHashes,
                            storeKeyMatches = matches,
                        ),
                    )
                }
            }.onFailure { throwable ->
                _state.update {
                    it.copy(
                        installingPkg = null,
                        error = throwable.message ?: "APK indirilemedi",
                    )
                }
            }
        }
    }

    private fun validate(
        extension: AvailableExtension,
        packageName: String,
        libVersion: LibVersion?,
    ): String? {
        if (packageName != extension.pkgName) {
            return "Indirilen APK farkli bir pakete ait: $packageName (beklenen ${extension.pkgName})"
        }
        if (libVersion == null) {
            return "APK'da tachiyomix.extensionLib metadata'si yok"
        }
        if (libVersion !in LibVersion.SUPPORTED) {
            return "Bu eklenti lib $libVersion istiyor; host ${LibVersion.SUPPORTED.joinToString()} destekliyor"
        }
        return null
    }

    fun confirmInstall() {
        val pending = _state.value.pendingInstall ?: return

        viewModelScope.launch {
            if (pending.storeKeyMatches) {
                manager.trust(SignatureHasher.normalizeKey(pending.extension.storeSigningKey))
            }

            when (val result = manager.installApk(pending.file)) {
                InstallLaunch.Launched -> {
                    awaitingPermissionFile = null
                    _state.update {
                        it.copy(
                            pendingInstall = null,
                            awaitingInstallPermission = false,
                            message = "Sistem yukleyicisi acildi.",
                        )
                    }
                }

                InstallLaunch.PermissionRequired -> {
                    awaitingPermissionFile = pending.file
                    _state.update {
                        it.copy(
                            pendingInstall = null,
                            awaitingInstallPermission = true,
                            message = "Bilinmeyen kaynak iznini acin; geri donunce kurulum otomatik yeniden acilir.",
                        )
                    }
                }

                is InstallLaunch.Failed -> {
                    awaitingPermissionFile = null
                    _state.update {
                        it.copy(
                            pendingInstall = null,
                            awaitingInstallPermission = false,
                            error = "Yukleyici acilamadi: ${result.reason}",
                        )
                    }
                }
            }
        }
    }

    /** Bilinmeyen kaynaklar ayarindan donunce kurulumu yeniden dener. */
    fun onResume() {
        val file = awaitingPermissionFile ?: return
        if (!_state.value.awaitingInstallPermission) return
        if (!manager.canInstallPackages()) return

        awaitingPermissionFile = null
        _state.update { it.copy(awaitingInstallPermission = false) }

        when (val result = manager.installApk(file)) {
            InstallLaunch.Launched -> _state.update {
                it.copy(message = "Sistem yukleyicisi acildi.")
            }

            InstallLaunch.PermissionRequired -> {
                awaitingPermissionFile = file
                _state.update { it.copy(awaitingInstallPermission = true) }
            }

            is InstallLaunch.Failed -> _state.update {
                it.copy(error = "Yukleyici acilamadi: ${result.reason}")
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
