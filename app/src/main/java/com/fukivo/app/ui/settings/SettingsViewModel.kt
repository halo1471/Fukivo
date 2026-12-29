package com.fukivo.app.ui.settings

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fukivo.app.R
import com.fukivo.app.data.files.StreamPageCache
import com.fukivo.app.data.settings.DownloadSettingsStore
import com.fukivo.app.data.settings.LibrarySettingsStore
import com.fukivo.app.data.settings.SettingsBackupManager
import com.fukivo.app.data.settings.ThemePreferencesStore
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DragonAccentMode
import com.fukivo.app.domain.theme.ThemeMode
import com.fukivo.app.domain.theme.ThemePreferences
import com.fukivo.app.data.updates.LibraryUpdateInterval
import com.fukivo.app.data.updates.LibraryUpdateScheduler
import com.fukivo.app.domain.reader.ReaderSettings
import com.fukivo.app.domain.reader.ReaderSettingsStore
import com.fukivo.app.domain.settings.AppLanguage
import com.fukivo.app.extension.ExtensionSettingsStore
import com.fukivo.app.extension.store.ExtensionUpdateInterval
import com.fukivo.app.extension.store.ExtensionUpdateScheduler
import com.fukivo.app.ui.locale.AppLocaleManager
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
    private val detectionSettingsStore: com.fukivo.app.data.analysis.DetectionSettingsStore,
    private val analysisTrace: com.fukivo.app.data.analysis.AnalysisTrace,
    private val koharuBridgeClient: com.fukivo.app.data.analysis.KoharuBridgeClient,
    private val aiModelManager: com.fukivo.app.data.render.AiModelManager,
    private val onnxBubbleDetector: com.fukivo.app.ml.detection.OnnxBubbleDetector,
    private val themePreferencesStore: ThemePreferencesStore,
    private val settingsBackupManager: SettingsBackupManager,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {

    private val _pendingImport = MutableStateFlow<String?>(null)
    val pendingImport: StateFlow<String?> = _pendingImport.asStateFlow()

    private val _backupMessage = MutableStateFlow<String?>(null)
    val backupMessage: StateFlow<String?> = _backupMessage.asStateFlow()

    fun clearBackupMessage() {
        _backupMessage.value = null
    }

    private fun localizedString(@StringRes resId: Int): String =
        AppLocaleManager.localizedContext(context).getString(resId)

    /** SAF CreateDocument hedefi hazır: yedeği JSON olarak yazar. */
    fun exportSettingsTo(uri: Uri) {
        viewModelScope.launch {
            _backupMessage.value = runCatching { settingsBackupManager.exportTo(uri) }
                .fold(
                    onSuccess = { localizedString(R.string.settings_backup_exported) },
                    onFailure = { localizedString(R.string.settings_backup_export_failed) },
                )
        }
    }

    /** SAF OpenDocument seçimi: dosyayı okur, onay için bekletir. */
    fun prepareImport(uri: Uri) {
        viewModelScope.launch {
            runCatching { settingsBackupManager.readText(uri) }
                .onSuccess { text -> _pendingImport.value = text }
                .onFailure { _backupMessage.value = localizedString(R.string.settings_backup_read_failed) }
        }
    }

    fun confirmImport() {
        val text = _pendingImport.value ?: return
        _pendingImport.value = null
        viewModelScope.launch {
            _backupMessage.value = runCatching { settingsBackupManager.importJson(text) }
                .fold(
                    onSuccess = { localizedString(R.string.settings_backup_imported) },
                    onFailure = { localizedString(R.string.settings_backup_import_failed) },
                )
        }
    }

    private val _shareIntent = MutableStateFlow<android.content.Intent?>(null)
    val shareIntent: StateFlow<android.content.Intent?> = _shareIntent.asStateFlow()

    fun consumeShareIntent() {
        _shareIntent.value = null
    }

    /** Ayarları Drive'a göndermek için geçici JSON dosyası hazırlar ve intent yayınlar. */
    fun exportSettingsToDrive() {
        viewModelScope.launch {
            _backupMessage.value = runCatching {
                val file = com.fukivo.app.data.files.DriveTransferHelper
                    .prepareExportCacheFile(context, "fukivo-ayarlar.json")
                settingsBackupManager.exportTo(file)
                _shareIntent.value = com.fukivo.app.data.files.DriveTransferHelper
                    .buildDriveExportIntent(
                        context = context,
                        file = file,
                        mimeType = "application/json",
                        title = "fukivo-ayarlar.json",
                    )
                localizedString(R.string.settings_backup_drive_ready)
            }.getOrElse { localizedString(R.string.settings_backup_drive_failed) }
        }
    }

    fun dismissPendingImport() {
        _pendingImport.value = null
    }

    val themePreferences = themePreferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemePreferences.DEFAULTS)

    val appLanguage: StateFlow<AppLanguage> = themePreferencesStore.appLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.SYSTEM)

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch {
            runCatching { themePreferencesStore.saveAppLanguage(language) }
        }
    }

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

    /** Özel tema seçer ve seçilen ARGB rengini tek seferde kaydeder. */
    fun setCustomThemeColor(colorArgb: Int) {
        viewModelScope.launch {
            runCatching {
                themePreferencesStore.save(
                    themePreferences.value.copy(
                        palette = AppPalette.CUSTOM,
                        customThemeColor = colorArgb or 0xFF000000.toInt(),
                    ),
                )
            }
        }
    }

    fun setAmoledBlack(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { themePreferencesStore.save(themePreferences.value.copy(amoledBlack = enabled)) }
        }
    }

    fun setDragonBackgroundEnabled(enabled: Boolean) {
        viewModelScope.launch {
            runCatching {
                themePreferencesStore.save(
                    themePreferences.value.copy(dragonBackgroundEnabled = enabled),
                )
            }
        }
    }

    fun setDragonAccentMode(mode: DragonAccentMode) {
        viewModelScope.launch {
            runCatching {
                themePreferencesStore.save(
                    themePreferences.value.copy(dragonAccentMode = mode),
                )
            }
        }
    }

    /** "Yedek dedektörü kullan" zorlama anahtarı; varsayılan false. */
    val useFallbackDetector: StateFlow<Boolean> = detectionSettingsStore.useFallbackDetector
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setUseFallbackDetector(enabled: Boolean) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setUseFallbackDetector(enabled) } }
    }

    /** "Teşhis izi kaydet": AnalysisTrace oturumlarını açar/kapatır. */
    val debugTraceEnabled: StateFlow<Boolean> = detectionSettingsStore.debugTraceEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setDebugTraceEnabled(enabled: Boolean) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setDebugTraceEnabled(enabled) } }
    }

    /** "Webtoon Akıllı Dilimleme (SmartStitch)" anahtarı; varsayılan true. */
    val smartStitchWebtoonEnabled: StateFlow<Boolean> = detectionSettingsStore.smartStitchWebtoonEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setSmartStitchWebtoonEnabled(enabled: Boolean) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setSmartStitchWebtoonEnabled(enabled) } }
    }

    /** Performans/pil modu: BATTERY_SAVER agir ONNX OCR ve LaMa'yı atlar. */
    val performanceMode: StateFlow<String> = detectionSettingsStore.performanceMode
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            com.fukivo.app.data.analysis.DetectionSettingsStore.DEFAULT_PERFORMANCE_MODE,
        )

    fun setPerformanceMode(mode: String) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setPerformanceMode(mode) } }
    }

    /** "Okuma Sırası (Sağdan-Sola Manga)" anahtarı; varsayılan false. */
    val readingDirectionRtl: StateFlow<Boolean> = detectionSettingsStore.readingDirectionRtl
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setReadingDirectionRtl(enabled: Boolean) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setReadingDirectionRtl(enabled) } }
    }

    // ------------------------------------------------------- Koharu PC köprüsü

    /** "PC Hızlandırma (Koharu Bridge)" anahtarı; varsayılan false. */
    val koharuBridgeEnabled: StateFlow<Boolean> = detectionSettingsStore.koharuBridgeEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val koharuBridgeUrl: StateFlow<String> = detectionSettingsStore.koharuBridgeUrl
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            com.fukivo.app.data.analysis.DetectionSettingsStore.KOHARU_DEFAULT_URL,
        )

    val koharuBridgeToken: StateFlow<String> = detectionSettingsStore.koharuBridgeToken
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** Tam mod: Koharu çeviriyi ve yazı yerleşimini de yapar. Varsayılan true. */
    val koharuBridgeFullPipeline: StateFlow<Boolean> =
        detectionSettingsStore.koharuBridgeFullPipeline
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setKoharuBridgeFullPipeline(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { detectionSettingsStore.setKoharuBridgeFullPipeline(enabled) }
        }
    }

    private val _koharuHealth = MutableStateFlow<
        com.fukivo.app.data.analysis.KoharuHealthResult?>(null)
    val koharuHealth: StateFlow<
        com.fukivo.app.data.analysis.KoharuHealthResult?> = _koharuHealth.asStateFlow()

    private val _koharuTesting = MutableStateFlow(false)
    val koharuTesting: StateFlow<Boolean> = _koharuTesting.asStateFlow()

    fun setKoharuBridgeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { detectionSettingsStore.setKoharuBridgeEnabled(enabled) }
            koharuBridgeClient.resetCooldown()
        }
    }

    fun setKoharuBridgeUrl(url: String) {
        viewModelScope.launch {
            runCatching { detectionSettingsStore.setKoharuBridgeUrl(url) }
            koharuBridgeClient.resetCooldown()
        }
    }

    fun setKoharuBridgeToken(token: String) {
        viewModelScope.launch {
            runCatching { detectionSettingsStore.setKoharuBridgeToken(token) }
            koharuBridgeClient.resetCooldown()
        }
    }

    /** "Bağlantıyı Test Et": /health sonucunu canlı rozet olarak yayınlar. */
    fun testKoharuConnection() {
        if (_koharuTesting.value) return
        viewModelScope.launch {
            _koharuTesting.value = true
            koharuBridgeClient.resetCooldown()
            try {
                _koharuHealth.value = koharuBridgeClient.checkHealth(
                    baseUrl = koharuBridgeUrl.value,
                    token = koharuBridgeToken.value,
                )
            } finally {
                _koharuTesting.value = false
            }
        }
    }

    /** OCR motoru seçimi (PaddleOCR ONNX / ML Kit); varsayılan PaddleOCR. */
    val ocrEngineMode: StateFlow<String> = detectionSettingsStore.ocrEngineMode
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            com.fukivo.app.data.analysis.DetectionSettingsStore.OCR_MODE_PADDLE,
        )

    fun setOcrEngineMode(mode: String) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setOcrEngineMode(mode) } }
    }

    /** Son teşhis oturumu ZIP'i (yoksa null): ayar ekranında kısa bilgi olarak gösterilir. */
    private val _latestTraceZip: MutableStateFlow<String?> = MutableStateFlow(null)
    val latestTraceZip: StateFlow<String?> = _latestTraceZip.asStateFlow()

    fun refreshLatestTraceZip() {
        viewModelScope.launch(Dispatchers.IO) {
            _latestTraceZip.value = runCatching {
                analysisTrace.rootDir().listFiles()
                    ?.filter { it.isFile && it.extension == "zip" }
                    ?.maxByOrNull { it.lastModified() }
                    ?.absolutePath
            }.getOrNull()
        }
    }

    fun clearTraceLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { analysisTrace.clearAllTraces() }
            _latestTraceZip.value = null
            _backupMessage.value = "Teşhis kayıtları temizlendi."
        }
    }

    // ---------------------------------------------------------------- AI onarım

    /** "AI Arka Plan Onarımı (LaMa)" anahtarı; varsayılan true. */
    val aiInpaintEnabled: StateFlow<Boolean> = detectionSettingsStore.aiInpaintEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setAiInpaintEnabled(enabled: Boolean) {
        viewModelScope.launch { runCatching { detectionSettingsStore.setAiInpaintEnabled(enabled) } }
    }

    val aiModelState: StateFlow<com.fukivo.app.data.render.AiModelState> = aiModelManager.state

    fun downloadAiModel() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { aiModelManager.download() } }
    }

    fun deleteAiModel() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { aiModelManager.delete() } }
    }

    // ---------------------------------------------------------------- Baberu OCR

    /** Baberu OCR model paketi durumu (indiriliyor / hazır / hata). */
    val baberuModelState: StateFlow<com.fukivo.app.data.render.AiModelState> =
        aiModelManager.baberuState

    fun downloadBaberuModel() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { aiModelManager.downloadBaberu() } }
    }

    fun deleteBaberuModel() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { aiModelManager.deleteBaberu() } }
    }

    private val _detectorInfo = MutableStateFlow<com.fukivo.app.ml.detection.DetectorInfo?>(null)
    val detectorInfo: StateFlow<com.fukivo.app.ml.detection.DetectorInfo?> =
        _detectorInfo.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _detectorInfo.value = runCatching { onnxBubbleDetector.info() }.getOrNull()
        }
    }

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
