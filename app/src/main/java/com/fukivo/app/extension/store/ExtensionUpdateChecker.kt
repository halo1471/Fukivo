package com.fukivo.app.extension.store

import android.content.Context
import com.fukivo.app.extension.DownloadedApk
import com.fukivo.app.extension.ExtensionManager
import com.fukivo.app.extension.ExtensionSettingsStore
import com.fukivo.app.extension.ExtensionTrustStore
import com.fukivo.app.extension.LibVersion
import com.fukivo.app.extension.SignatureHasher
import com.fukivo.app.extension.install.ExtensionPackageInstaller
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Faz 7B update checking + update queue. Phase 8 rendering stays out. */
@Singleton
class ExtensionUpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ExtensionStoreRepository,
    private val manager: ExtensionManager,
    private val settings: ExtensionSettingsStore,
    private val trustStore: ExtensionTrustStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkMutex = Mutex()
    private val updateMutex = Mutex()

    @Volatile
    private var lastAvailable: List<AvailableExtension> = emptyList()

    private val _pendingUpdates = MutableStateFlow<List<ExtensionUpdate>>(emptyList())
    val pendingUpdates: StateFlow<List<ExtensionUpdate>> = _pendingUpdates.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    private val _lastCheckedAt = MutableStateFlow<Long?>(null)
    val lastCheckedAt: StateFlow<Long?> = _lastCheckedAt.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _updateRunning = MutableStateFlow(false)
    val updateRunning: StateFlow<Boolean> = _updateRunning.asStateFlow()

    private val _updateProgress = MutableStateFlow(ExtensionUpdateProgress())
    val updateProgress: StateFlow<ExtensionUpdateProgress> = _updateProgress.asStateFlow()

    private val _updateSummary = MutableStateFlow<ExtensionUpdateSummary?>(null)
    val updateSummary: StateFlow<ExtensionUpdateSummary?> = _updateSummary.asStateFlow()

    init {
        scope.launch {
            _lastCheckedAt.value = settings.extensionUpdateLastCheckedAt.first()
        }
        scope.launch {
            manager.extensions.collect { recomputePending() }
        }
    }

    /** Manual `Güncellemeleri denetle`; conditional ETag/Last-Modified handled by repository. */
    suspend fun checkForUpdates(force: Boolean = true): Result<List<ExtensionUpdate>> =
        checkMutex.withLock {
            if (_checking.value) return Result.success(_pendingUpdates.value)
            _checking.value = true
            _error.value = null
            try {
                manager.loadNow()
                val urls = settings.extensionStoreRepositories.first()
                val indices = mutableListOf<StoreIndex>()
                var firstError: Throwable? = null
                urls.forEach { url ->
                    repository.refresh(url)
                        .onSuccess { index -> indices += index }
                        .onFailure { throwable -> if (firstError == null) firstError = throwable }
                }
                val error = firstError
                if (indices.isEmpty() && error != null) throw error
                indices.forEach { index -> trustStore.rememberStoreSigningKey(index.signingKey) }
                lastAvailable = indices.flatMap { it.extensions }.distinctBy { it.pkgName }
                recomputePending()
                val checkedAt = System.currentTimeMillis()
                settings.setExtensionUpdateLastCheckedAt(checkedAt)
                _lastCheckedAt.value = checkedAt
                Result.success(_pendingUpdates.value)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                _error.value = throwable.message ?: throwable.javaClass.simpleName
                Result.failure(throwable)
            } finally {
                _checking.value = false
            }
        }

    fun checkForUpdatesAsync() {
        scope.launch { checkForUpdates() }
    }

    suspend fun update(update: ExtensionUpdate): ExtensionUpdateOutcome {
        if (_updateRunning.value) return ExtensionUpdateOutcome.SKIPPED
        _updateRunning.value = true
        _updateSummary.value = null
        _updateProgress.value = ExtensionUpdateProgress(0, 1, update.pkgName)
        return try {
            val outcome = updateMutex.withLock { installOne(update) }
            _updateProgress.value = ExtensionUpdateProgress(1, 1, update.pkgName)
            _updateSummary.value = summaryOf(listOf(update.pkgName to outcome))
            recomputePending()
            outcome
        } finally {
            _updateRunning.value = false
        }
    }

    suspend fun updateAll(): ExtensionUpdateSummary {
        if (_updateRunning.value) return ExtensionUpdateSummary(skipped = _pendingUpdates.value.size)
        val snapshot = _pendingUpdates.value
        _updateRunning.value = true
        _updateSummary.value = null
        _updateProgress.value = ExtensionUpdateProgress(0, snapshot.size)
        return try {
            val summary = updateMutex.withLock {
                SequentialExtensionUpdateQueue.run(
                    updates = snapshot,
                    installOne = ::installOne,
                    onProgress = { progress -> _updateProgress.value = progress },
                )
            }
            _updateSummary.value = summary
            recomputePending()
            summary
        } finally {
            _updateRunning.value = false
        }
    }

    fun clearUpdateSummary() {
        _updateSummary.value = null
    }

    fun recomputePending() {
        _pendingUpdates.value = findExtensionUpdates(manager.extensions.value, lastAvailable)
    }

    private suspend fun installOne(update: ExtensionUpdate): ExtensionUpdateOutcome {
        val pkgName = update.pkgName
        val repo = update.available
        val currentlyInstalled = manager.extensions.value.firstOrNull { it.pkgName == pkgName }
            ?: return ExtensionUpdateOutcome.NOT_FOUND

        if (currentlyInstalled.versionCode >= repo.versionCode) return ExtensionUpdateOutcome.SKIPPED
        if (!repoVersionIsNewer(repo.versionCode, currentlyInstalled.versionCode)) {
            return ExtensionUpdateOutcome.SKIPPED
        }
        if (!supportedLibVersion(repo.libVersion)) return ExtensionUpdateOutcome.FAILED
        if (pkgName.isBlank() || repo.apkUrl.isBlank()) return ExtensionUpdateOutcome.FAILED

        var downloadedApk: DownloadedApk? = null
        return try {
            val downloaded = manager.downloadApk(repo.apkUrl).also { downloadedApk = it }
            val inspection = withContext(Dispatchers.IO) { manager.inspectApk(downloaded.file) }.getOrElse {
                return ExtensionUpdateOutcome.FAILED
            }

            if (inspection.packageName != pkgName) return ExtensionUpdateOutcome.FAILED
            if (inspection.libVersion == null || inspection.libVersion !in LibVersion.SUPPORTED) {
                return ExtensionUpdateOutcome.FAILED
            }
            if (inspection.versionCode <= currentlyInstalled.versionCode) return ExtensionUpdateOutcome.SKIPPED
            if (inspection.versionCode < repo.versionCode) return ExtensionUpdateOutcome.FAILED

            val downloadedSignatures = try {
                withContext(Dispatchers.IO) { SignatureHasher.fromApkFile(context.packageManager, downloaded.file) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                emptySet()
            }
            val installedSignatures = try {
                withContext(Dispatchers.IO) { SignatureHasher.fromInstalledPackage(context.packageManager, pkgName) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                emptySet()
            }
            if (!signatureMatch(downloadedSignatures, installedSignatures)) {
                return ExtensionUpdateOutcome.SIGNATURE_MISMATCH
            }

            val packageResult = ExtensionPackageInstaller.install(context, downloaded.file, pkgName)
            when (packageResult) {
                ExtensionUpdateOutcome.UPDATED -> {
                    manager.loadNow()
                    val installedAfter = manager.extensions.value.firstOrNull { it.pkgName == pkgName }
                    when {
                        installedAfter == null -> ExtensionUpdateOutcome.NOT_FOUND
                        installedAfter.versionCode >= repo.versionCode -> ExtensionUpdateOutcome.UPDATED
                        else -> ExtensionUpdateOutcome.FAILED
                    }
                }
                ExtensionUpdateOutcome.CANCELLED -> ExtensionUpdateOutcome.CANCELLED
                ExtensionUpdateOutcome.FAILED -> ExtensionUpdateOutcome.FAILED
                ExtensionUpdateOutcome.SIGNATURE_MISMATCH -> ExtensionUpdateOutcome.SIGNATURE_MISMATCH
                ExtensionUpdateOutcome.NOT_FOUND -> ExtensionUpdateOutcome.NOT_FOUND
                ExtensionUpdateOutcome.SKIPPED -> ExtensionUpdateOutcome.SKIPPED
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            ExtensionUpdateOutcome.FAILED
        } finally {
            downloadedApk?.file?.let { file -> runCatching { file.delete() } }
        }
    }
}

fun signatureMatch(downloadedSignatureSha256: Set<String>, installedSignatureSha256: Set<String>): Boolean {
    if (downloadedSignatureSha256.isEmpty() || installedSignatureSha256.isEmpty()) return false
    val downloaded = downloadedSignatureSha256.map(SignatureHasher::normalizeKey).filter { it.isNotEmpty() }.toSet()
    val installed = installedSignatureSha256.map(SignatureHasher::normalizeKey).filter { it.isNotEmpty() }.toSet()
    return downloaded.any { it in installed }
}

private fun summaryOf(results: List<Pair<String, ExtensionUpdateOutcome>>): ExtensionUpdateSummary =
    ExtensionUpdateSummary(
        updated = results.count { it.second == ExtensionUpdateOutcome.UPDATED },
        cancelled = results.count { it.second == ExtensionUpdateOutcome.CANCELLED },
        failed = results.count { it.second == ExtensionUpdateOutcome.FAILED },
        signatureMismatch = results.count { it.second == ExtensionUpdateOutcome.SIGNATURE_MISMATCH },
        notFound = results.count { it.second == ExtensionUpdateOutcome.NOT_FOUND },
        skipped = results.count { it.second == ExtensionUpdateOutcome.SKIPPED },
        results = results,
    )
