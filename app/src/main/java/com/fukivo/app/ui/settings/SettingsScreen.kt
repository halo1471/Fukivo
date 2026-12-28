package com.fukivo.app.ui.settings

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.data.analysis.DetectionSettingsStore
import com.fukivo.app.data.analysis.KoharuHealthResult
import com.fukivo.app.data.files.StreamPageCache
import com.fukivo.app.data.render.AiModelState
import com.fukivo.app.data.updates.LibraryUpdateInterval
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DragonAccentMode
import com.fukivo.app.domain.theme.ThemeMode
import com.fukivo.app.extension.store.ExtensionUpdateInterval
import com.fukivo.app.ui.downloads.DownloadSettingsControls
import com.fukivo.app.ui.reader.ReaderSettingsScope
import com.fukivo.app.ui.reader.ReaderSettingsSheet
import com.fukivo.app.ui.reader.label

private val SettingsEmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private enum class SettingsCategory(val title: String) {
    TRANSLATION_AI("Çeviri & AI Motoru"),
    APPEARANCE_READER("Görünüm & Okuyucu"),
    LIBRARY_DOWNLOADS("Kütüphane & İndirmeler"),
    DATA_BACKUP("Veri, Yedekleme & Drive"),
}

private fun intervalLabel(interval: ExtensionUpdateInterval): String =
    interval.hours?.let { "$it sa" } ?: "Kapalı"

private fun intervalLabel(interval: LibraryUpdateInterval): String =
    interval.hours?.let { "$it sa" } ?: "Kapalı"

private fun themeModeShortLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "Sistem"
    ThemeMode.LIGHT -> "Açık"
    ThemeMode.DARK -> "Koyu"
}

@Composable
fun SettingsScreen(
    onOpenExtensions: () -> Unit,
    onOpenExtensionStore: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDownloads: () -> Unit = {},
    onOpenNavigationSettings: () -> Unit = {},
    onOpenTranslationEngines: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val networkLogEnabled by viewModel.networkLogEnabled.collectAsStateWithLifecycle()
    val streamCacheBytes by viewModel.streamCacheBytes.collectAsStateWithLifecycle()
    val extensionUpdateInterval by viewModel.extensionUpdateInterval.collectAsStateWithLifecycle()
    val extensionUpdateWifiOnly by viewModel.extensionUpdateWifiOnly.collectAsStateWithLifecycle()
    val libraryUpdateInterval by viewModel.libraryUpdateInterval.collectAsStateWithLifecycle()
    val libraryUpdateWifiOnly by viewModel.libraryUpdateWifiOnly.collectAsStateWithLifecycle()
    val libraryAutoDownload by viewModel.libraryAutoDownload.collectAsStateWithLifecycle()
    val readerSettings by viewModel.readerSettings.collectAsStateWithLifecycle()
    val downloadWifiOnly by viewModel.downloadWifiOnly.collectAsStateWithLifecycle()
    val downloadMaxConcurrent by viewModel.downloadMaxConcurrentChapters.collectAsStateWithLifecycle()
    val useFallbackDetector by viewModel.useFallbackDetector.collectAsStateWithLifecycle()
    val debugTraceEnabled by viewModel.debugTraceEnabled.collectAsStateWithLifecycle()
    val smartStitchWebtoonEnabled by viewModel.smartStitchWebtoonEnabled.collectAsStateWithLifecycle()
    val performanceMode by viewModel.performanceMode.collectAsStateWithLifecycle()
    val readingDirectionRtl by viewModel.readingDirectionRtl.collectAsStateWithLifecycle()
    val koharuBridgeEnabled by viewModel.koharuBridgeEnabled.collectAsStateWithLifecycle()
    val koharuBridgeUrl by viewModel.koharuBridgeUrl.collectAsStateWithLifecycle()
    val koharuBridgeToken by viewModel.koharuBridgeToken.collectAsStateWithLifecycle()
    val koharuBridgeFullPipeline by viewModel.koharuBridgeFullPipeline.collectAsStateWithLifecycle()
    val koharuHealth by viewModel.koharuHealth.collectAsStateWithLifecycle()
    val koharuTesting by viewModel.koharuTesting.collectAsStateWithLifecycle()
    val ocrEngineMode by viewModel.ocrEngineMode.collectAsStateWithLifecycle()
    val aiInpaintEnabled by viewModel.aiInpaintEnabled.collectAsStateWithLifecycle()
    val aiModelState by viewModel.aiModelState.collectAsStateWithLifecycle()
    val baberuModelState by viewModel.baberuModelState.collectAsStateWithLifecycle()
    val latestTraceZip by viewModel.latestTraceZip.collectAsStateWithLifecycle()
    val detectorInfo by viewModel.detectorInfo.collectAsStateWithLifecycle()
    val themePreferences by viewModel.themePreferences.collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val backupMessage by viewModel.backupMessage.collectAsStateWithLifecycle()
    var confirmClearStreamCache by remember { mutableStateOf(false) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(viewModel::exportSettingsTo) }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::prepareImport) }
    // Google Drive'dan yedek geri yükleme: aynı prepareImport onay akışı.
    val driveImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        com.fukivo.app.data.files.DriveTransferHelper.extractUris(result.data)
            .firstOrNull()?.let(viewModel::prepareImport)
    }
    val shareIntent by viewModel.shareIntent.collectAsStateWithLifecycle()
    LaunchedEffect(shareIntent) {
        val intent = shareIntent ?: return@LaunchedEffect
        runCatching { context.startActivity(intent) }
        viewModel.consumeShareIntent()
    }

    LaunchedEffect(Unit) { viewModel.refreshStreamCacheSize() }
    LaunchedEffect(debugTraceEnabled) { viewModel.refreshLatestTraceZip() }

    LaunchedEffect(backupMessage) {
        val message = backupMessage ?: return@LaunchedEffect
        viewModel.clearBackupMessage()
        snackbarHostState.showSnackbar(message)
    }

    BackHandler(enabled = category != null) { category = null }

    val koharuBadge = when {
        !koharuBridgeEnabled -> "Kapalı"
        koharuHealth == KoharuHealthResult.Ready -> "Hazır"
        else -> "Açık"
    }
    val baberuShort = when (baberuModelState) {
        is AiModelState.Ready -> "Baberu Hazır"
        is AiModelState.Downloading -> "Baberu indiriliyor"
        else -> "Baberu yok"
    }
    val lamaShort = when (aiModelState) {
        is AiModelState.Ready -> "LaMa Hazır"
        is AiModelState.Downloading -> "LaMa indiriliyor"
        else -> "LaMa yok"
    }
    val aiSummary = "$baberuShort · $lamaShort · Koharu $koharuBadge"
    val appearanceSummary = buildString {
        append(themeModeShortLabel(themePreferences.mode))
        append(" · ")
        append(themePreferences.palette.label)
        if (themePreferences.amoledBlack) append(" · AMOLED")
    }
    val librarySummary =
        "Eklenti: ${intervalLabel(extensionUpdateInterval)} · " +
            "Takip: ${intervalLabel(libraryUpdateInterval)}"
    val dataSummary =
        "Yerel & Drive · Önbellek: ${Formatter.formatFileSize(context, streamCacheBytes)}"
    val activeOcrLabel = when (ocrEngineMode) {
        DetectionSettingsStore.OCR_MODE_PADDLE -> "PaddleOCR"
        DetectionSettingsStore.OCR_MODE_ML_KIT -> "ML Kit"
        DetectionSettingsStore.OCR_MODE_BABERU -> "Baberu"
        else -> ocrEngineMode
    }
    val lamaSummary = when (aiModelState) {
        is AiModelState.Ready -> SystemSummaryItem("LaMa", "Hazır", SystemSummaryTone.SUCCESS)
        is AiModelState.Downloading -> SystemSummaryItem("LaMa", "İndiriliyor", SystemSummaryTone.PRIMARY)
        else -> SystemSummaryItem("LaMa", "Yok", SystemSummaryTone.NEUTRAL)
    }
    val koharuSummaryReady = koharuBridgeEnabled && koharuHealth == KoharuHealthResult.Ready
    val systemSummaryItems = listOf(
        SystemSummaryItem("OCR", activeOcrLabel, SystemSummaryTone.PRIMARY),
        lamaSummary,
        SystemSummaryItem(
            label = "Koharu",
            value = if (koharuSummaryReady) "Hazır" else "Kapalı",
            tone = if (koharuSummaryReady) SystemSummaryTone.SUCCESS else SystemSummaryTone.NEUTRAL,
        ),
    )

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = category,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                (fadeIn(tween(260, easing = SettingsEmphasizedEasing)) +
                    slideInHorizontally(tween(260, easing = SettingsEmphasizedEasing)) { it / 10 }) togetherWith
                    (fadeOut(tween(160, easing = SettingsEmphasizedEasing)) +
                        slideOutHorizontally(tween(260, easing = SettingsEmphasizedEasing)) { -it / 12 })
            },
            label = "settingsCategory",
        ) { target ->
            if (target == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(top = 28.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Çeviri, görünüm ve depolama",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SystemSummaryCard(items = systemSummaryItems)

                    SettingsSectionLabel("Hızlı Erişim")
                    SettingsCardGroup {
                        SettingsHubTile(
                            icon = Icons.Rounded.Build,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            iconContainer = MaterialTheme.colorScheme.primaryContainer,
                            title = stringResource(R.string.settings_extensions),
                            subtitle = stringResource(R.string.settings_extensions_summary),
                            onClick = onOpenExtensions,
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.ShoppingCart,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                            title = stringResource(R.string.settings_extension_store),
                            subtitle = stringResource(R.string.settings_extension_store_summary),
                            onClick = onOpenExtensionStore,
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.Send,
                            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                            iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                            title = "Çeviri Motorları",
                            subtitle = "Çeviri motorlarını ekleyin, düzenleyin ve gizlilik tercihlerini yönetin.",
                            onClick = onOpenTranslationEngines,
                        )
                    }

                    SettingsSectionLabel("Kategoriler")
                    SettingsCardGroup {
                        SettingsHubTile(
                            icon = Icons.Rounded.Send,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            iconContainer = MaterialTheme.colorScheme.primaryContainer,
                            title = SettingsCategory.TRANSLATION_AI.title,
                            subtitle = aiSummary,
                            onClick = { category = SettingsCategory.TRANSLATION_AI },
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.Star,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                            title = SettingsCategory.APPEARANCE_READER.title,
                            subtitle = appearanceSummary,
                            onClick = { category = SettingsCategory.APPEARANCE_READER },
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.Home,
                            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                            iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                            title = SettingsCategory.LIBRARY_DOWNLOADS.title,
                            subtitle = librarySummary,
                            onClick = { category = SettingsCategory.LIBRARY_DOWNLOADS },
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.Share,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            iconContainer = MaterialTheme.colorScheme.surfaceVariant,
                            title = SettingsCategory.DATA_BACKUP.title,
                            subtitle = dataSummary,
                            onClick = { category = SettingsCategory.DATA_BACKUP },
                        )
                    }
                }
            } else {
                SettingsCategoryPage(title = target.title, onBack = { category = null }) {
                    when (target) {
                        SettingsCategory.TRANSLATION_AI -> TranslationAiSettings(
                            performanceMode = performanceMode,
                            onPerformanceModeChange = viewModel::setPerformanceMode,
                            koharuBadge = koharuBadge,
                            koharuBridgeEnabled = koharuBridgeEnabled,
                            onKoharuEnabledChange = viewModel::setKoharuBridgeEnabled,
                            koharuBridgeUrl = koharuBridgeUrl,
                            onKoharuUrlChange = viewModel::setKoharuBridgeUrl,
                            koharuBridgeToken = koharuBridgeToken,
                            onKoharuTokenChange = viewModel::setKoharuBridgeToken,
                            koharuBridgeFullPipeline = koharuBridgeFullPipeline,
                            onKoharuFullPipelineChange = viewModel::setKoharuBridgeFullPipeline,
                            koharuTesting = koharuTesting,
                            koharuHealth = koharuHealth,
                            onTestKoharu = viewModel::testKoharuConnection,
                            ocrEngineMode = ocrEngineMode,
                            onOcrEngineModeChange = viewModel::setOcrEngineMode,
                            baberuModelState = baberuModelState,
                            onDownloadBaberu = viewModel::downloadBaberuModel,
                            onDeleteBaberu = viewModel::deleteBaberuModel,
                            aiInpaintEnabled = aiInpaintEnabled,
                            onAiInpaintChange = viewModel::setAiInpaintEnabled,
                            aiModelState = aiModelState,
                            onDownloadAi = viewModel::downloadAiModel,
                            onDeleteAi = viewModel::deleteAiModel,
                            smartStitchWebtoonEnabled = smartStitchWebtoonEnabled,
                            onSmartStitchChange = viewModel::setSmartStitchWebtoonEnabled,
                            readingDirectionRtl = readingDirectionRtl,
                            onReadingDirectionRtlChange = viewModel::setReadingDirectionRtl,
                            detectorInfo = detectorInfo,
                            useFallbackDetector = useFallbackDetector,
                            onUseFallbackDetectorChange = viewModel::setUseFallbackDetector,
                            debugTraceEnabled = debugTraceEnabled,
                            onDebugTraceChange = viewModel::setDebugTraceEnabled,
                            latestTraceZip = latestTraceZip,
                            onClearTraceLogs = viewModel::clearTraceLogs,
                        )

                        SettingsCategory.APPEARANCE_READER -> AppearanceReaderSettings(
                            themePreferences = themePreferences,
                            onThemeModeChange = viewModel::setThemeMode,
                            onPaletteChange = viewModel::setThemePalette,
                            onCustomThemeColorChange = viewModel::setCustomThemeColor,
                            onAmoledBlackChange = viewModel::setAmoledBlack,
                            onDragonBackgroundChange = viewModel::setDragonBackgroundEnabled,
                            onDragonAccentModeChange = viewModel::setDragonAccentMode,
                            onOpenNavigationSettings = onOpenNavigationSettings,
                            readerSummary = "${readerSettings.readingMode.label()} • " +
                                "${readerSettings.backgroundMode.label()} arka plan",
                            onOpenReaderSettings = { showReaderSettings = true },
                        )

                        SettingsCategory.LIBRARY_DOWNLOADS -> LibraryDownloadsSettings(
                            extensionUpdateInterval = extensionUpdateInterval,
                            onExtensionIntervalChange = viewModel::setExtensionUpdateInterval,
                            extensionUpdateWifiOnly = extensionUpdateWifiOnly,
                            onExtensionWifiOnlyChange = viewModel::setExtensionUpdateWifiOnly,
                            libraryUpdateInterval = libraryUpdateInterval,
                            onLibraryIntervalChange = viewModel::setLibraryUpdateInterval,
                            libraryUpdateWifiOnly = libraryUpdateWifiOnly,
                            onLibraryWifiOnlyChange = viewModel::setLibraryUpdateWifiOnly,
                            libraryAutoDownload = libraryAutoDownload,
                            onLibraryAutoDownloadChange = viewModel::setLibraryAutoDownload,
                            onOpenDownloads = onOpenDownloads,
                            downloadWifiOnly = downloadWifiOnly,
                            downloadMaxConcurrent = downloadMaxConcurrent,
                            onDownloadWifiOnlyChange = viewModel::setDownloadWifiOnly,
                            onDownloadMaxConcurrentChange = viewModel::setDownloadMaxConcurrentChapters,
                        )

                        SettingsCategory.DATA_BACKUP -> DataBackupSettings(
                            streamCacheBytes = streamCacheBytes,
                            onRequestClearStreamCache = { confirmClearStreamCache = true },
                            onExportSettings = { exportLauncher.launch("fukivo-ayarlar.json") },
                            onImportSettings = {
                                importLauncher.launch(arrayOf("application/json", "*/*"))
                            },
                            onExportToDrive = viewModel::exportSettingsToDrive,
                            onImportFromDrive = {
                                driveImportLauncher.launch(
                                    com.fukivo.app.data.files.DriveTransferHelper
                                        .buildDriveImportIntent(
                                            context = context,
                                            mimeType = "application/json",
                                            allowMultiple = false,
                                        ),
                                )
                            },
                            networkLogEnabled = networkLogEnabled,
                            onNetworkLogChange = viewModel::setNetworkLogEnabled,
                        )
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }

    if (pendingImport != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingImport,
            title = { Text("Ayarlar içe aktarılsın mı?") },
            text = {
                Text(
                    "Mevcut ayarlar yedekteki değerlerle değiştirilecek; " +
                        "kayıtlı API anahtarlarınız korunur.",
                )
            },
            confirmButton = {
                Button(onClick = viewModel::confirmImport) { Text("İçe aktar") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPendingImport) { Text("Vazgeç") }
            },
        )
    }

    if (confirmClearStreamCache) {
        AlertDialog(
            onDismissRequest = { confirmClearStreamCache = false },
            title = { Text("Önbelleği temizle") },
            text = { Text("Yalnızca stream önbelleği silinir; indirilen kütüphane bölümleri etkilenmez.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClearStreamCache = false
                        viewModel.clearStreamCache()
                    },
                ) { Text("Önbelleği temizle") }
            },
            dismissButton = { TextButton(onClick = { confirmClearStreamCache = false }) { Text("İptal") } },
        )
    }

    if (showReaderSettings) {
        ReaderSettingsSheet(
            values = readerSettings,
            scope = ReaderSettingsScope.GLOBAL,
            onScopeChange = {},
            showScopeToggle = false,
            seriesAvailable = false,
            onPatch = viewModel::updateReaderSettings,
            onResetGlobal = viewModel::resetReaderSettings,
            onDismiss = { showReaderSettings = false },
        )
    }
}

@Composable
private fun SettingsCategoryPage(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Geri",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun TranslationAiSettings(
    performanceMode: String,
    onPerformanceModeChange: (String) -> Unit,
    koharuBadge: String,
    koharuBridgeEnabled: Boolean,
    onKoharuEnabledChange: (Boolean) -> Unit,
    koharuBridgeUrl: String,
    onKoharuUrlChange: (String) -> Unit,
    koharuBridgeToken: String,
    onKoharuTokenChange: (String) -> Unit,
    koharuBridgeFullPipeline: Boolean,
    onKoharuFullPipelineChange: (Boolean) -> Unit,
    koharuTesting: Boolean,
    koharuHealth: KoharuHealthResult?,
    onTestKoharu: () -> Unit,
    ocrEngineMode: String,
    onOcrEngineModeChange: (String) -> Unit,
    baberuModelState: AiModelState,
    onDownloadBaberu: () -> Unit,
    onDeleteBaberu: () -> Unit,
    aiInpaintEnabled: Boolean,
    onAiInpaintChange: (Boolean) -> Unit,
    aiModelState: AiModelState,
    onDownloadAi: () -> Unit,
    onDeleteAi: () -> Unit,
    smartStitchWebtoonEnabled: Boolean,
    onSmartStitchChange: (Boolean) -> Unit,
    readingDirectionRtl: Boolean,
    onReadingDirectionRtlChange: (Boolean) -> Unit,
    detectorInfo: com.fukivo.app.ml.detection.DetectorInfo?,
    useFallbackDetector: Boolean,
    onUseFallbackDetectorChange: (Boolean) -> Unit,
    debugTraceEnabled: Boolean,
    onDebugTraceChange: (Boolean) -> Unit,
    latestTraceZip: String?,
    onClearTraceLogs: () -> Unit,
) {
    val performanceOptions = listOf(
        DetectionSettingsStore.PERFORMANCE_BATTERY_SAVER,
        DetectionSettingsStore.PERFORMANCE_BALANCED,
        DetectionSettingsStore.PERFORMANCE_MAX_QUALITY,
    )
    val performanceLabels = mapOf(
        DetectionSettingsStore.PERFORMANCE_BATTERY_SAVER to "Pil",
        DetectionSettingsStore.PERFORMANCE_BALANCED to "Dengeli",
        DetectionSettingsStore.PERFORMANCE_MAX_QUALITY to "Maks",
    )
    val ocrOptions = listOf(
        DetectionSettingsStore.OCR_MODE_PADDLE,
        DetectionSettingsStore.OCR_MODE_ML_KIT,
        DetectionSettingsStore.OCR_MODE_BABERU,
    )
    val ocrLabels = mapOf(
        DetectionSettingsStore.OCR_MODE_PADDLE to "PaddleOCR",
        DetectionSettingsStore.OCR_MODE_ML_KIT to "ML Kit",
        DetectionSettingsStore.OCR_MODE_BABERU to "Baberu",
    )

    SettingsSectionLabel("Performans / Pil Modu")
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsSegmentedSelector(
                options = performanceOptions,
                selected = performanceMode,
                label = { performanceLabels[it] ?: it },
                onSelect = onPerformanceModeChange,
            )
            Text(
                text = "Pil tasarrufunda hızlı ML Kit OCR ve SOLID/TELEA kullanılır; " +
                    "ağır ONNX OCR ve LaMa AI onarımı atlanır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SettingsSectionLabel("PC Hızlandırma (Koharu Bridge)")
    SettingsCardGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "PC Hızlandırma (Koharu Bridge)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (koharuBridgeEnabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Text(
                            text = koharuBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (koharuBridgeEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    text = "Ev Wi-Fi'sinde PC GPU ile 3 sn tespit+OCR+LaMa; PC kapalıysa otomatik " +
                        "telefon içi offline motora döner.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Yalnız 'Koharu (PC Bridge)' menüsünden çalıştırıldığında kullanılır; " +
                        "normal 'Algıla' ve 'Çevir' telefon içi motorları kullanır.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = koharuBridgeEnabled,
                onCheckedChange = onKoharuEnabledChange,
            )
        }
        if (koharuBridgeEnabled) {
            SettingsGroupDivider()
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = koharuBridgeUrl,
                    onValueChange = onKoharuUrlChange,
                    label = { Text("Sunucu Adresi") },
                    supportingText = { Text("LDPlayer/emülatör: http://10.0.2.2:8787") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = koharuBridgeToken,
                    onValueChange = onKoharuTokenChange,
                    label = { Text("Güvenlik Anahtarı (isteğe bağlı)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SettingsSwitchTile(
                title = "Çeviri ve yazıyı da Koharu yapsın (Tam Mod)",
                checked = koharuBridgeFullPipeline,
                onCheckedChange = onKoharuFullPipelineChange,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onTestKoharu,
                    enabled = !koharuTesting,
                ) {
                    Text(if (koharuTesting) "Test ediliyor..." else "Bağlantıyı Test Et")
                }
                koharuHealth?.let { health ->
                    val healthLabel = when (health) {
                        KoharuHealthResult.Ready -> "Hazır"
                        KoharuHealthResult.BridgeUpKoharuClosed -> "Koharu kapalı"
                        KoharuHealthResult.Unauthorized -> "Anahtar hatalı"
                        is KoharuHealthResult.Unreachable -> "Ulaşılamadı"
                    }
                    val healthReady = health == KoharuHealthResult.Ready
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (healthReady) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                    ) {
                        Text(
                            text = healthLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (healthReady) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }

    SettingsSectionLabel("AI Modelleri & OCR")
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "OCR motoru",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            SettingsSegmentedSelector(
                options = ocrOptions,
                selected = ocrEngineMode,
                label = { ocrLabels[it] ?: it },
                onSelect = onOcrEngineModeChange,
            )
            Text(
                text = "PaddleOCR/Baberu modeli yoksa veya Korece seçiliyse ML Kit kullanılır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val baberuReady = baberuModelState is AiModelState.Ready
    val baberuDownloading = baberuModelState is AiModelState.Downloading
    AiModelStatusCard(
        title = "Baberu OCR",
        subtitle = "Deneysel ONNX OCR modeli; yoksa ML Kit kullanılır.",
        sizeHint = "~122 MB · v1.2",
        isReady = baberuReady,
        isDownloading = baberuDownloading,
        progress = (baberuModelState as? AiModelState.Downloading)?.progress,
        error = (baberuModelState as? AiModelState.Error)?.message,
        onDownload = onDownloadBaberu,
        onDelete = onDeleteBaberu,
    )
    val lamaReady = aiModelState is AiModelState.Ready
    val lamaDownloading = aiModelState is AiModelState.Downloading
    AiModelStatusCard(
        title = "LaMa AI Onarım",
        subtitle = "Metin temizleme için yerel AI arka plan onarımı.",
        sizeHint = "~197 MB",
        isReady = lamaReady,
        isDownloading = lamaDownloading,
        progress = (aiModelState as? AiModelState.Downloading)?.progress,
        error = (aiModelState as? AiModelState.Error)?.message,
        onDownload = onDownloadAi,
        onDelete = onDeleteAi,
        toggleTitle = "AI Arka Plan Onarımı (LaMa)",
        toggleSubtitle = "LaMa yoksa OpenCV TELEA kullanılır.",
        toggleChecked = aiInpaintEnabled,
        onToggleChange = onAiInpaintChange,
    )

    SettingsSectionLabel("Algılama & Okuma")
    SettingsCardGroup {
        SettingsSwitchTile(
            icon = Icons.Rounded.Build,
            title = "Webtoon Akıllı Dilimleme (SmartStitch)",
            subtitle = "Açıkken yeni bölümler dikey şerit serilerde güvenli dilimlenir; " +
                "klasik manga sayfalarına dokunulmaz. Varsayılan açıktır.",
            checked = smartStitchWebtoonEnabled,
            onCheckedChange = onSmartStitchChange,
        )
        SettingsGroupDivider(startIndent = 64.dp)
        SettingsSwitchTile(
            icon = Icons.Rounded.Menu,
            title = "Okuma Sırası (Sağdan-Sola Manga)",
            subtitle = "Açıkken sayfa içindeki baloncuklar sağdan-sola sıralanır (Japon manga). " +
                "Varsayılan kapalıdır (manhwa: soldan-sağa).",
            checked = readingDirectionRtl,
            onCheckedChange = onReadingDirectionRtlChange,
        )
    }

    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    SettingsSectionLabel("Gelişmiş & Teşhis")
    SettingsCardGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { advancedExpanded = !advancedExpanded }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Gelişmiş & Teşhis",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "ONNX model bilgisi, yedek dedektör ve teşhis izi",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (advancedExpanded) {
                    Icons.Rounded.KeyboardArrowUp
                } else {
                    Icons.Rounded.KeyboardArrowDown
                },
                contentDescription = if (advancedExpanded) "Kapat" else "Aç",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (advancedExpanded) {
            SettingsGroupDivider()
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val info = detectorInfo
                if (info == null) {
                    Text(
                        text = "ONNX bilgisi yükleniyor...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "ONNX modeli: " +
                            if (info.modelAvailable) {
                                "bulundu (assets/bubble_detector.onnx)"
                            } else {
                                "bulunamadı (assets/bubble_detector.onnx)"
                            },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Sınıflar: ${info.classLabels.joinToString(", ").ifBlank { "—" }}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Girdi boyutu: " +
                            if (info.modelAvailable) {
                                "${info.inputWidth}×${info.inputHeight}"
                            } else {
                                "—"
                            },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (!info.modelAvailable && !useFallbackDetector) {
                        Text(
                            text = "Model yokken ML Kit yedeği otomatik çalışır.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            SettingsGroupDivider()
            SettingsSwitchTile(
                title = "Yedek dedektörü kullan",
                subtitle = "Kapalıyken ONNX modeli varsa ONNX çalışır, yoksa ML Kit yedeği " +
                    "otomatik kullanılır. Açıkken ONNX varken de yedek dedektör zorlanır.",
                checked = useFallbackDetector,
                onCheckedChange = onUseFallbackDetectorChange,
            )
            if (com.fukivo.app.BuildConfig.DEBUG) {
                SettingsGroupDivider()
                SettingsSwitchTile(
                    title = "Teşhis izi kaydet",
                    subtitle = "Açıkken her analiz/çeviri oturumu için trace.jsonl ve ara görüntüler " +
                        "uygulamanın özel depolama alanına (debug_trace) yazılır. Varsayılan kapalıdır.",
                    checked = debugTraceEnabled,
                    onCheckedChange = onDebugTraceChange,
                )
                SettingsGroupDivider()
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TextButton(onClick = onClearTraceLogs) {
                        Text("Teşhis kayıtlarını temizle")
                    }
                    latestTraceZip?.let { zipPath ->
                        Text(
                            text = "Son oturum arşivi: $zipPath",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceReaderSettings(
    themePreferences: com.fukivo.app.domain.theme.ThemePreferences,
    onThemeModeChange: (ThemeMode) -> Unit,
    onPaletteChange: (AppPalette) -> Unit,
    onCustomThemeColorChange: (Int) -> Unit,
    onAmoledBlackChange: (Boolean) -> Unit,
    onDragonBackgroundChange: (Boolean) -> Unit,
    onDragonAccentModeChange: (DragonAccentMode) -> Unit,
    onOpenNavigationSettings: () -> Unit,
    readerSummary: String,
    onOpenReaderSettings: () -> Unit,
) {
    var showCustomThemePicker by remember { mutableStateOf(false) }

    ThemeLivePreviewCard(preferences = themePreferences)

    SettingsSectionLabel("Tema Modu")
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsSegmentedSelector(
                options = ThemeMode.entries,
                selected = themePreferences.mode,
                label = { themeModeShortLabel(it) },
                onSelect = onThemeModeChange,
            )
            Text(
                text = "Sistem seçiliyken cihazın karanlık/aydınlık ayarı izlenir.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SettingsSectionLabel("Renk Paleti")
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PaletteColorPickerRow(
                palettes = AppPalette.entries,
                selected = themePreferences.palette,
                onSelect = onPaletteChange,
                onCustomClick = { showCustomThemePicker = true },
            )
            if (themePreferences.palette == AppPalette.CUSTOM) {
                TextButton(
                    onClick = { showCustomThemePicker = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 0.dp,
                        vertical = 0.dp,
                    ),
                ) {
                    Text("Rengi düzenle")
                }
            }
            Text(
                text = "Material You (Dinamik), Android 12+ cihaz duvar kağıdı renklerini kullanır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showCustomThemePicker) {
        CustomThemePickerSheet(
            initialColorArgb = themePreferences.customThemeColor,
            onDismiss = { showCustomThemePicker = false },
            onConfirm = { argb ->
                showCustomThemePicker = false
                onCustomThemeColorChange(argb)
            },
        )
    }

    SettingsSectionLabel("Koyu Tema")
    SettingsCardGroup {
        SettingsSwitchTile(
            icon = Icons.Rounded.Star,
            title = "AMOLED saf siyah",
            subtitle = "Karanlık temada arka planı #000000 yapar.",
            checked = themePreferences.amoledBlack,
            onCheckedChange = onAmoledBlackChange,
        )
    }

    SettingsSectionLabel("Ejderha Arka Planı")
    SettingsCardGroup {
        SettingsSwitchTile(
            icon = Icons.Rounded.Star,
            title = "Ejderha arka planı",
            subtitle = "Kitaplık ve ana sekmelerde temaya uyumlu ejderha katmanını gösterir.",
            checked = themePreferences.dragonBackgroundEnabled,
            onCheckedChange = onDragonBackgroundChange,
        )
        SettingsGroupDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Ejderha vurgu rengi",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            SettingsSegmentedSelector(
                options = DragonAccentMode.entries,
                selected = themePreferences.dragonAccentMode,
                label = { it.label },
                onSelect = onDragonAccentModeChange,
            )
            Text(
                text = "Tema Rengi seçili paletin ana rengini izler. Orijinal Mavi, " +
                    "ejderhanın kendi çelik mavisini kullanır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SettingsSectionLabel("Gezinme & Okuyucu")
    SettingsCardGroup {
        SettingsHubTile(
            icon = Icons.Rounded.Menu,
            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
            iconContainer = MaterialTheme.colorScheme.primaryContainer,
            title = "Alt gezinme çubuğu",
            subtitle = "Sekme sırası ve görünürlüğü",
            onClick = onOpenNavigationSettings,
        )
        SettingsGroupDivider(startIndent = 70.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column {
                Text(
                    text = "Okuyucu",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = readerSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onOpenReaderSettings) {
                Text("Okuyucu ayarları")
            }
        }
    }
}

@Composable
private fun LibraryDownloadsSettings(
    extensionUpdateInterval: ExtensionUpdateInterval,
    onExtensionIntervalChange: (ExtensionUpdateInterval) -> Unit,
    extensionUpdateWifiOnly: Boolean,
    onExtensionWifiOnlyChange: (Boolean) -> Unit,
    libraryUpdateInterval: LibraryUpdateInterval,
    onLibraryIntervalChange: (LibraryUpdateInterval) -> Unit,
    libraryUpdateWifiOnly: Boolean,
    onLibraryWifiOnlyChange: (Boolean) -> Unit,
    libraryAutoDownload: Boolean,
    onLibraryAutoDownloadChange: (Boolean) -> Unit,
    onOpenDownloads: () -> Unit,
    downloadWifiOnly: Boolean,
    downloadMaxConcurrent: Int,
    onDownloadWifiOnlyChange: (Boolean) -> Unit,
    onDownloadMaxConcurrentChange: (Int) -> Unit,
) {
    SettingsSectionLabel("Eklenti Güncelleme Kontrolü")
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsSegmentedSelector(
                options = ExtensionUpdateInterval.entries,
                selected = extensionUpdateInterval,
                label = { intervalLabel(it) },
                onSelect = onExtensionIntervalChange,
            )
        }
        SettingsGroupDivider()
        SettingsSwitchTile(
            icon = Icons.Rounded.Refresh,
            title = "Yalnızca Wi-Fi",
            checked = extensionUpdateWifiOnly,
            onCheckedChange = onExtensionWifiOnlyChange,
        )
    }

    SettingsSectionLabel("Takip Edilenler Güncellemesi")
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsSegmentedSelector(
                options = LibraryUpdateInterval.entries,
                selected = libraryUpdateInterval,
                label = { intervalLabel(it) },
                onSelect = onLibraryIntervalChange,
            )
        }
        SettingsGroupDivider()
        SettingsSwitchTile(
            icon = Icons.Rounded.Refresh,
            title = "Yalnızca Wi-Fi",
            checked = libraryUpdateWifiOnly,
            onCheckedChange = onLibraryWifiOnlyChange,
        )
        SettingsGroupDivider()
        SettingsSwitchTile(
            icon = Icons.Rounded.Notifications,
            title = "Yeni bölümleri otomatik indir",
            subtitle = "Yalnızca uygulama açıkken çalışır. Varsayılan kapalı.",
            checked = libraryAutoDownload,
            onCheckedChange = onLibraryAutoDownloadChange,
        )
    }

    SettingsSectionLabel("İndirmeler")
    SettingsCardGroup {
        SettingsHubTile(
            icon = Icons.Rounded.ArrowForward,
            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
            title = "İndirme kuyruğu",
            subtitle = "İlerleme, duraklatma ve sıralama",
            onClick = onOpenDownloads,
        )
        SettingsGroupDivider(startIndent = 70.dp)
        Column(modifier = Modifier.padding(16.dp)) {
            DownloadSettingsControls(
                wifiOnly = downloadWifiOnly,
                maxConcurrentChapters = downloadMaxConcurrent,
                onWifiOnlyChange = onDownloadWifiOnlyChange,
                onMaxConcurrentChange = onDownloadMaxConcurrentChange,
            )
        }
    }
}

@Composable
private fun DataBackupSettings(
    streamCacheBytes: Long,
    onRequestClearStreamCache: () -> Unit,
    onExportSettings: () -> Unit,
    onImportSettings: () -> Unit,
    onExportToDrive: () -> Unit,
    onImportFromDrive: () -> Unit,
    networkLogEnabled: Boolean,
    onNetworkLogChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    SettingsSectionLabel("Ayarları Yedekleme")
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Tema, gezinme, okuyucu, çeviri/algılama, sözlük ve motor profilleri " +
                    "tek JSON dosyasına aktarılır. API anahtarları yedeğe yazılmaz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onExportSettings,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Dışa Aktar",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
                FilledTonalButton(
                    onClick = onImportSettings,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "İçe Aktar",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onExportToDrive,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Drive'a Yedekle",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                    )
                }
                FilledTonalButton(
                    onClick = onImportFromDrive,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Drive'dan Geri Yükle",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    SettingsSectionLabel("Depolama")
    SettingsCardGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Stream önbelleği",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = Formatter.formatFileSize(context, streamCacheBytes) +
                    " · ${StreamPageCache.MAX_STREAM_CACHE_BYTES / 1024 / 1024} MB LRU",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onRequestClearStreamCache) {
                Text("Önbelleği temizle")
            }
        }
    }

    SettingsSectionLabel("Geliştirici")
    SettingsCardGroup {
        SettingsSwitchTile(
            icon = Icons.Rounded.Info,
            title = stringResource(R.string.settings_network_log),
            subtitle = stringResource(R.string.settings_network_log_summary),
            checked = networkLogEnabled,
            onCheckedChange = onNetworkLogChange,
        )
    }
}
