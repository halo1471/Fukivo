package com.example.panelceviri.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.data.settings.DownloadSettingsStore
import com.example.panelceviri.data.settings.LibrarySettingsStore
import com.example.panelceviri.data.settings.SettingsBackupManager
import com.example.panelceviri.data.settings.ThemePreferencesStore
import com.example.panelceviri.domain.theme.AppPalette
import com.example.panelceviri.domain.theme.ThemeMode
import com.example.panelceviri.domain.theme.ThemePreferences
import com.example.panelceviri.data.updates.LibraryUpdateInterval
import com.example.panelceviri.data.updates.LibraryUpdateScheduler
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderSettingsStore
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
    private val librarySettingsStore: LibrarySettingsStore,
    private val streamPageCache: StreamPageCache,
    private val extensionUpdateScheduler: ExtensionUpdateScheduler,
    private val libraryUpdateScheduler: LibraryUpdateScheduler,
    private val readerSettingsStore: ReaderSettingsStore,
    private val downloadSettingsStore: DownloadSettingsStore,
    private val detectionSettingsStore: com.example.panelceviri.data.analysis.DetectionSettingsStore,
    private val onnxBubbleDetector: com.example.panelceviri.ml.detection.OnnxBubbleDetector,
    private val themePreferencesStore: ThemePreferencesStore,
    private val settingsBackupManager: SettingsBackupManager,
    private val modelDownloadRepository: com.example.panelceviri.data.model.ModelDownloadRepository,
    private val modelStore: com.example.panelceviri.data.model.ModelStore,
    private val paddleRecVerifier: com.example.panelceviri.ml.ocr.paddle.PaddleRecVerifier,
) : ViewModel() {

    private val _pendingImport = MutableStateFlow<String?>(null)
    val pendingImport: StateFlow<String?> = _pendingImport.asStateFlow()

    private val _backupMessage = MutableStateFlow<String?>(null)
    val backupMessage: StateFlow<String?> = _backupMessage.asStateFlow()

    fun clearBackupMessage() {
        _backupMessage.value = null
    }

    /** SAF CreateDocument hedefi hazır: yedeği JSON olarak yazar. */
    fun exportSettingsTo(uri: Uri) {
        viewModelScope.launch {
            _backupMessage.value = runCatching { settingsBackupManager.exportTo(uri) }
                .fold(
                    onSuccess = { "Ayarlar dışa aktarıldı." },
                    onFailure = { "Ayarlar dışa aktarılamadı." },
                )
        }
    }

    /** SAF OpenDocument seçimi: dosyayı okur, onay için bekletir. */
    fun prepareImport(uri: Uri) {
        viewModelScope.launch {
            runCatching { settingsBackupManager.readText(uri) }
                .onSuccess { text -> _pendingImport.value = text }
                .onFailure { _backupMessage.value = "Yedek dosyası okunamadı." }
        }
    }

    fun confirmImport() {
        val text = _pendingImport.value ?: return
        _pendingImport.value = null
        viewModelScope.launch {
            _backupMessage.value = runCatching { settingsBackupManager.importJson(text) }
                .fold(
                    onSuccess = { "Ayarlar içe aktarıldı. API anahtarlarınız korundu." },
                    onFailure = { "Ayarlar içe aktarılamadı; dosya geçersiz olabilir." },
                )
        }
    }

    fun dismissPendingImport() {
        _pendingImport.value = null
    }

    val themePreferences = themePreferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemePreferences.DEFAULTS)

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            runCatching { themePreferencesStore.save(themePreferences.value.copy(mode = mode)) }
        }
    }

    fun setThemePalette(palette: AppPalette) {
        viewModelScope.launch {
            runCatching { themePreferencesStore.save(themePreferences.value.copy(palette = palette)) }
        }
    }

    fun setAmoledBlack(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { themePreferencesStore.save(themePreferences.value.copy(amoledBlack = enabled)) }
        }
    }

    /** Aşama 13: algılama hattı modu; varsayılan Ascon + ML Kit (modelsiz ML Kit yedeği). */
    val pipelineMode: StateFlow<com.example.panelceviri.domain.analysis.DetectionPipelineMode> =
        detectionSettingsStore.pipelineMode
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_MODE,
            )

    /** Baloncuk dışı/anlatı yazıları (text_free); varsayılan kapalı. */
    val includeTextFree: StateFlow<Boolean> = detectionSettingsStore.includeTextFree
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Model satırları: her modelin kurulum durumu, boyutu ve lisansı. */
    data class ModelStatus(
        val kind: com.example.panelceviri.domain.detection.DetectionModelKind,
        val title: String,
        val fileName: String,
        val installed: Boolean,
        val bytes: Long,
        val license: String,
    )

    data class ModelsUiState(
        val models: List<ModelStatus> = emptyList(),
        val installedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val missingCount: Int = 0,
        val allReady: Boolean = false,
        val statusText: String = "",
        /** APK içinde eski ONNX asset'i var mı (Mod 1 kullanılabilirliği). */
        val legacyOnnxAssetAvailable: Boolean = false,
    )

    private val _models = MutableStateFlow(ModelsUiState())
    val models: StateFlow<ModelsUiState> = _models.asStateFlow()

    /** Modeller kurulu mu; mod çiplerinin seçilebilirliğini belirler. */
    private val _modeInstallable =
        MutableStateFlow<Map<com.example.panelceviri.domain.analysis.DetectionPipelineMode, Boolean>>(
            emptyMap(),
        )
    val modeInstallable: StateFlow<Map<com.example.panelceviri.domain.analysis.DetectionPipelineMode, Boolean>> =
        _modeInstallable.asStateFlow()

    /** Mod seçimi: model isteyen modeller kurulu değilse istek yok sayılır. */
    fun setPipelineMode(mode: com.example.panelceviri.domain.analysis.DetectionPipelineMode) {
        val installable = _modeInstallable.value[mode] ?: true
        if (mode.needsAnyModel && !installable) {
            _backupMessage.value = "Bu mod için önce modelleri indirin."
            return
        }
        viewModelScope.launch { runCatching { detectionSettingsStore.setPipelineMode(mode) } }
    }

    fun setIncludeTextFree(enabled: Boolean) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setIncludeTextFree(enabled) } }
    }

    val modelDownloadState: StateFlow<com.example.panelceviri.data.model.ModelDownloadState> =
        modelDownloadRepository.state

    /** Tüm modellerin toplam indirme boyutu (ilerleme/özet metni için). */
    val totalDownloadBytes: Long get() = modelDownloadRepository.totalDownloadBytes

    /** "Eksik tüm modelleri indir": Ascon + Paddle det/rec/sözlük (kısır döngüyü kırar). */
    fun downloadModels() {
        downloadMissingModels()
    }

    fun downloadMissingModels() {
        val missing = modelDownloadRepository.missingKinds()
        if (missing.isEmpty()) {
            _backupMessage.value = "Tüm modeller zaten kurulu."
            refreshModelStatus()
            return
        }
        viewModelScope.launch {
            val outcome = runCatching { modelDownloadRepository.downloadMissing(missing) }.getOrNull()
            autoVerifyPaddleRec()
            refreshModelStatus()
            _backupMessage.value = downloadMessage(outcome)
        }
    }

    /** Tek model indirir (satırdaki "İndir"). */
    fun downloadModel(kind: com.example.panelceviri.domain.detection.DetectionModelKind) {
        viewModelScope.launch {
            val outcome = runCatching {
                modelDownloadRepository.downloadMissing(listOf(kind))
            }.getOrNull()
            autoVerifyPaddleRec()
            refreshModelStatus()
            _backupMessage.value = downloadMessage(outcome)
        }
    }

    /**
     * Tek modeli siler. Aktif mod artık karşılanamıyorsa güvenli moda düşer
     * (Ascon varsa Ascon + ML Kit, yoksa ML Kit yedeği).
     */
    fun deleteModel(kind: com.example.panelceviri.domain.detection.DetectionModelKind) {
        viewModelScope.launch {
            val removed = runCatching { modelDownloadRepository.delete(kind) }.getOrDefault(false)
            val installed = runCatching { modelStore.installedKinds() }.getOrDefault(emptySet())
            val current = pipelineMode.value
            val target = com.example.panelceviri.domain.detection.ModelInstallPlan
                .fallbackAfterDelete(current, installed)
            if (target != current) {
                runCatching { detectionSettingsStore.setPipelineMode(target) }
            }
            autoVerifyPaddleRec()
            refreshModelStatus()
            val name = com.example.panelceviri.domain.detection.ModelInstallPlan.displayName(kind)
            _backupMessage.value = when {
                !removed -> "$name silinemedi."
                target != current -> "$name silindi; algılama modu ${target.displayName} olarak değişti."
                else -> "$name silindi."
            }
        }
    }

    /** SAF ile seçilen `.onnx` / `inference.yml` / `.txt` dosyasını kurar. */
    fun importModel(kind: com.example.panelceviri.domain.detection.DetectionModelKind, uri: Uri) {
        viewModelScope.launch {
            val result = modelDownloadRepository.importFromUri(kind, uri)
            autoVerifyPaddleRec()
            refreshModelStatus()
            val name = com.example.panelceviri.domain.detection.ModelInstallPlan.displayName(kind)
            _backupMessage.value = result.fold(
                onSuccess = { "$name içe aktarıldı." },
                onFailure = { it.message ?: "Dosya içe aktarılamadı." },
            )
        }
    }

    fun cancelModelDownload() {
        modelDownloadRepository.cancel()
    }

    fun refreshModelStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { modelStore.ensureMigrated() }
            val installed = runCatching { modelStore.installedKinds() }.getOrDefault(emptySet())
            val recVerified = runCatching { modelStore.isRecVerified() }.getOrDefault(false)
            val legacyAssetAvailable = runCatching { onnxBubbleDetector.isLegacyModelAvailable() }
                .getOrDefault(false)
            val statuses = com.example.panelceviri.domain.detection.DetectionModelRegistry.all.map { model ->
                ModelStatus(
                    kind = model.kind,
                    title = com.example.panelceviri.domain.detection.ModelInstallPlan
                        .displayName(model.kind),
                    fileName = model.fileName,
                    installed = model.kind in installed,
                    bytes = model.sizeBytes,
                    license = model.license,
                )
            }
            _models.value = ModelsUiState(
                models = statuses,
                installedBytes = runCatching { modelStore.installedBytes() }.getOrDefault(0L),
                // Payda tüm kayıtlı modellerin toplamıdır (legacy dahil 103,84 MB);
                // toplu indirme kapsamı ayrıca legacy hariçtir.
                totalBytes = com.example.panelceviri.domain.detection.DetectionModelRegistry.all
                    .sumOf { it.sizeBytes },
                missingCount = com.example.panelceviri.domain.detection.ModelInstallPlan
                    .missingKinds(installed).size,
                allReady = com.example.panelceviri.domain.detection.ModelInstallPlan
                    .allReady(installed),
                statusText = com.example.panelceviri.domain.detection.ModelInstallPlan
                    .statusMessage(installed),
                legacyOnnxAssetAvailable = legacyAssetAvailable,
            )
            _modeInstallable.value =
                com.example.panelceviri.domain.analysis.DetectionPipelineMode.entries
                    .associateWith { mode ->
                        val filesOk = com.example.panelceviri.domain.detection.ModelInstallPlan
                            .isSatisfied(mode, installed)
                        // Paddle modları sözlük+Rec doğrulaması olmadan açılmaz
                        // (Baş Mimar şartı 2); eski ONNX yalnız asset/dosya varsa açılır.
                        when {
                            mode.requiresPaddle -> filesOk && recVerified
                            mode.requiresLegacyOnnxAsset -> legacyAssetAvailable
                            else -> filesOk
                        }
                    }
            _detectorInfo.value = runCatching { onnxBubbleDetector.info() }.getOrNull()
        }
    }

    private fun downloadMessage(
        outcome: com.example.panelceviri.data.model.DownloadOutcome?,
    ): String = when (outcome) {
        null -> "Model indirme başarısız."
        com.example.panelceviri.data.model.DownloadOutcome.WifiRequired ->
            "Modeller yalnız Wi-Fi üzerinden indirilebilir. Wi-Fi'a bağlanıp yeniden deneyin."
        com.example.panelceviri.data.model.DownloadOutcome.NoModelsNeeded ->
            "Tüm modeller zaten kurulu."
        com.example.panelceviri.data.model.DownloadOutcome.Cancelled ->
            "Model indirme iptal edildi."
        is com.example.panelceviri.data.model.DownloadOutcome.Completed -> {
            if (outcome.failed.isEmpty()) {
                com.example.panelceviri.domain.detection.ModelInstallPlan
                    .statusMessage(runCatching { modelStore.installedKinds() }.getOrDefault(emptySet()))
            } else {
                "Kısmi indirme: ${outcome.installed.size} model kuruldu, " +
                    "${outcome.failed.size} hata. ${outcome.failed.first().message}"
            }
        }
    }

    /** Geriye dönük API: yalnız ML Kit modu yedeği zorlar. */
    val useFallbackDetector: StateFlow<Boolean> = detectionSettingsStore.useFallbackDetector
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setUseFallbackDetector(enabled: Boolean) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setUseFallbackDetector(enabled) } }
    }

    private val _detectorInfo = MutableStateFlow<com.example.panelceviri.ml.detection.DetectorInfo?>(null)
    val detectorInfo: StateFlow<com.example.panelceviri.ml.detection.DetectorInfo?> =
        _detectorInfo.asStateFlow()

    init {
        refreshModelStatus()
        autoVerifyPaddleRec()
    }

    /**
     * Baş Mimar şartı 2: Rec zaten inmişse kullanıcı yeniden indirtilmez;
     * rec+dict kurulu ama doğrulanmamışsa deneme çıkarımı otomatik çalışır,
     * sonucuna göre Paddle modları açılır veya açık hata gösterilir.
     */
    private fun autoVerifyPaddleRec() {
        viewModelScope.launch(Dispatchers.Default) {
            runCatching {
                val result = paddleRecVerifier.verify()
                if (result is com.example.panelceviri.ml.ocr.paddle.RecVerificationResult.Failed) {
                    _recVerificationError.value = result.message
                } else {
                    _recVerificationError.value = null
                }
            }
            refreshModelStatus()
        }
    }

    private val _recVerificationError = MutableStateFlow<String?>(null)
    val recVerificationError: StateFlow<String?> = _recVerificationError.asStateFlow()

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

    val libraryUpdateInterval = librarySettingsStore.updateInterval
        .map(LibraryUpdateInterval::fromValue)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUpdateInterval.TWELVE)

    val libraryUpdateWifiOnly = librarySettingsStore.updateWifiOnly
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val libraryAutoDownload = librarySettingsStore.autoDownload
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setLibraryUpdateInterval(interval: LibraryUpdateInterval) {
        viewModelScope.launch { libraryUpdateScheduler.setInterval(interval) }
    }

    fun setLibraryUpdateWifiOnly(enabled: Boolean) {
        viewModelScope.launch { libraryUpdateScheduler.setWifiOnly(enabled) }
    }

    fun setLibraryAutoDownload(enabled: Boolean) {
        viewModelScope.launch { librarySettingsStore.setAutoDownload(enabled) }
    }

    val readerSettings = readerSettingsStore.observeGlobal()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderSettings.DEFAULTS)

    fun updateReaderSettings(settings: ReaderSettings) {
        viewModelScope.launch { runCatching { readerSettingsStore.saveGlobal(settings.normalized()) } }
    }

    fun resetReaderSettings() {
        viewModelScope.launch { runCatching { readerSettingsStore.resetGlobal() } }
    }

    val downloadWifiOnly = downloadSettingsStore.wifiOnly
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val downloadMaxConcurrentChapters = downloadSettingsStore.maxConcurrentChapters
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            DownloadSettingsStore.DEFAULT_MAX_CONCURRENT_CHAPTERS,
        )

    fun setDownloadWifiOnly(enabled: Boolean) {
        viewModelScope.launch { runCatching { downloadSettingsStore.setWifiOnly(enabled) } }
    }

    fun setDownloadMaxConcurrentChapters(count: Int) {
        viewModelScope.launch {
            runCatching { downloadSettingsStore.setMaxConcurrentChapters(count) }
        }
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
