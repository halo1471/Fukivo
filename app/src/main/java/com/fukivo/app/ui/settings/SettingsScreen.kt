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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.annotation.StringRes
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
import com.fukivo.app.domain.settings.AppLanguage
import com.fukivo.app.ui.locale.AppLocaleManager
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DragonAccentMode
import com.fukivo.app.domain.theme.ThemeMode
import com.fukivo.app.extension.store.ExtensionUpdateInterval
import com.fukivo.app.ui.downloads.DownloadSettingsControls
import com.fukivo.app.ui.reader.ReaderSettingsScope
import com.fukivo.app.ui.reader.ReaderSettingsSheet
import com.fukivo.app.ui.reader.label

private val SettingsEmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private enum class SettingsCategory(@StringRes val titleRes: Int) {
    TRANSLATION_AI(R.string.settings_translation_ai_engine),
    APPEARANCE_READER(R.string.settings_appearance_reader),
    LIBRARY_DOWNLOADS(R.string.settings_library_downloads),
    DATA_BACKUP(R.string.settings_data_backup_drive),
}

@Composable
private fun intervalLabel(interval: ExtensionUpdateInterval): String =
    interval.hours?.let { stringResource(R.string.settings_interval_hours, it) } ?: stringResource(R.string.settings_off)

@Composable
private fun intervalLabel(interval: LibraryUpdateInterval): String =
    interval.hours?.let { stringResource(R.string.settings_interval_hours, it) } ?: stringResource(R.string.settings_off)

@Composable
private fun themeModeShortLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.settings_system)
    ThemeMode.LIGHT -> stringResource(R.string.settings_on)
    ThemeMode.DARK -> stringResource(R.string.settings_dark)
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
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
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
        !koharuBridgeEnabled -> stringResource(R.string.settings_off_2)
        koharuHealth == KoharuHealthResult.Ready -> stringResource(R.string.settings_ready)
        else -> stringResource(R.string.settings_on_2)
    }
    val baberuShort = when (baberuModelState) {
        is AiModelState.Ready -> stringResource(R.string.settings_baberu_ready)
        is AiModelState.Downloading -> stringResource(R.string.settings_downloading_baberu)
        else -> stringResource(R.string.settings_baberu_missing)
    }
    val lamaShort = when (aiModelState) {
        is AiModelState.Ready -> stringResource(R.string.settings_lama_ready)
        is AiModelState.Downloading -> stringResource(R.string.settings_downloading_lama)
        else -> stringResource(R.string.settings_lama_missing)
    }
    val aiSummary = "$baberuShort · $lamaShort · Koharu $koharuBadge"
    val activeLangCode = when (appLanguage) {
        AppLanguage.SYSTEM -> {
            val sys = java.util.Locale.getDefault().toLanguageTag()
            AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, sys).codeLabel
        }
        else -> appLanguage.codeLabel
    }
    val appearanceSummary = buildString {
        append(themeModeShortLabel(themePreferences.mode))
        append(" · ")
        append(themePreferences.palette.label)
        if (themePreferences.amoledBlack) append(" · AMOLED")
        append(" · ")
        append(activeLangCode)
    }
    val librarySummary = stringResource(
        R.string.settings_library_summary,
        intervalLabel(extensionUpdateInterval),
        intervalLabel(libraryUpdateInterval),
    )
    val dataSummary = stringResource(
        R.string.settings_data_summary,
        Formatter.formatFileSize(context, streamCacheBytes),
    )
    val activeOcrLabel = when (ocrEngineMode) {
        DetectionSettingsStore.OCR_MODE_PADDLE -> "PaddleOCR"
        DetectionSettingsStore.OCR_MODE_ML_KIT -> "ML Kit"
        DetectionSettingsStore.OCR_MODE_BABERU -> "Baberu"
        else -> ocrEngineMode
    }
    val lamaSummary = when (aiModelState) {
        is AiModelState.Ready -> SystemSummaryItem("LaMa", stringResource(R.string.settings_ready), SystemSummaryTone.SUCCESS)
        is AiModelState.Downloading -> SystemSummaryItem("LaMa", stringResource(R.string.settings_downloading), SystemSummaryTone.PRIMARY)
        else -> SystemSummaryItem("LaMa", stringResource(R.string.settings_not_installed), SystemSummaryTone.NEUTRAL)
    }
    val koharuSummaryReady = koharuBridgeEnabled && koharuHealth == KoharuHealthResult.Ready
    val systemSummaryItems = listOf(
        SystemSummaryItem("OCR", activeOcrLabel, SystemSummaryTone.PRIMARY),
        lamaSummary,
        SystemSummaryItem(
            label = "Koharu",
            value = if (koharuSummaryReady) stringResource(R.string.settings_ready) else stringResource(R.string.settings_off_2),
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
                        text = stringResource(R.string.settings_translation_appearance_and_storage),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SystemSummaryCard(items = systemSummaryItems)

                    SettingsSectionLabel(stringResource(R.string.settings_quick_access))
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
                            title = stringResource(R.string.settings_translation_engines),
                            subtitle = stringResource(R.string.settings_add_and_edit_translation_engines_and_manage_priv),
                            onClick = onOpenTranslationEngines,
                        )
                    }

                    SettingsSectionLabel(stringResource(R.string.settings_categories))
                    SettingsCardGroup {
                        SettingsHubTile(
                            icon = Icons.Rounded.Send,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            iconContainer = MaterialTheme.colorScheme.primaryContainer,
                            title = stringResource(SettingsCategory.TRANSLATION_AI.titleRes),
                            subtitle = aiSummary,
                            onClick = { category = SettingsCategory.TRANSLATION_AI },
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.Star,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                            title = stringResource(SettingsCategory.APPEARANCE_READER.titleRes),
                            subtitle = appearanceSummary,
                            onClick = { category = SettingsCategory.APPEARANCE_READER },
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.Home,
                            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                            iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                            title = stringResource(SettingsCategory.LIBRARY_DOWNLOADS.titleRes),
                            subtitle = librarySummary,
                            onClick = { category = SettingsCategory.LIBRARY_DOWNLOADS },
                        )
                        SettingsGroupDivider(startIndent = 70.dp)
                        SettingsHubTile(
                            icon = Icons.Rounded.Share,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            iconContainer = MaterialTheme.colorScheme.surfaceVariant,
                            title = stringResource(SettingsCategory.DATA_BACKUP.titleRes),
                            subtitle = dataSummary,
                            onClick = { category = SettingsCategory.DATA_BACKUP },
                        )
                    }
                }
            } else {
                SettingsCategoryPage(title = stringResource(target.titleRes), onBack = { category = null }) {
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
                            appLanguage = appLanguage,
                            onAppLanguageChange = viewModel::setAppLanguage,
                            onThemeModeChange = viewModel::setThemeMode,
                            onPaletteChange = viewModel::setThemePalette,
                            onCustomThemeColorChange = viewModel::setCustomThemeColor,
                            onAmoledBlackChange = viewModel::setAmoledBlack,
                            onDragonBackgroundChange = viewModel::setDragonBackgroundEnabled,
                            onDragonAccentModeChange = viewModel::setDragonAccentMode,
                            onOpenNavigationSettings = onOpenNavigationSettings,
                            readerSummary = stringResource(
                                R.string.settings_reader_summary,
                                readerSettings.readingMode.label(),
                                readerSettings.backgroundMode.label(),
                            ),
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
            title = { Text(stringResource(R.string.settings_import_settings)) },
            text = {
                Text(stringResource(R.string.settings_current_settings_will_be_replaced_with_the_backu))
            },
            confirmButton = {
                Button(onClick = viewModel::confirmImport) { Text(stringResource(R.string.settings_import)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPendingImport) { Text(stringResource(R.string.settings_cancel)) }
            },
        )
    }

    if (confirmClearStreamCache) {
        AlertDialog(
            onDismissRequest = { confirmClearStreamCache = false },
            title = { Text(stringResource(R.string.settings_clear_cache)) },
            text = { Text(stringResource(R.string.settings_only_the_stream_cache_is_cleared_downloaded_libr)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClearStreamCache = false
                        viewModel.clearStreamCache()
                    },
                ) { Text(stringResource(R.string.settings_clear_cache)) }
            },
            dismissButton = { TextButton(onClick = { confirmClearStreamCache = false }) { Text(stringResource(R.string.settings_cancel_2)) } },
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
                    contentDescription = stringResource(R.string.settings_back),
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
        DetectionSettingsStore.PERFORMANCE_BATTERY_SAVER to stringResource(R.string.settings_battery),
        DetectionSettingsStore.PERFORMANCE_BALANCED to stringResource(R.string.settings_balanced),
        DetectionSettingsStore.PERFORMANCE_MAX_QUALITY to stringResource(R.string.settings_max),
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

    SettingsSectionLabel(stringResource(R.string.settings_performance_battery_mode))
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
                text = stringResource(R.string.settings_battery_saver_uses_fast_ml_kit_ocr_and_solid_tel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SettingsSectionLabel(stringResource(R.string.settings_pc_acceleration_koharu_bridge))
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
                        text = stringResource(R.string.settings_pc_acceleration_koharu_bridge),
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
                    text = stringResource(R.string.settings_on_home_wi_fi_pc_gpu_performs_detection_ocr_lama),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.settings_used_only_when_run_from_the_koharu_pc_bridge_men),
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
                    label = { Text(stringResource(R.string.settings_server_address)) },
                    supportingText = { Text(stringResource(R.string.settings_ldplayer_emulator_http_10_0_2_2_8787)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = koharuBridgeToken,
                    onValueChange = onKoharuTokenChange,
                    label = { Text(stringResource(R.string.settings_security_token_optional)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SettingsSwitchTile(
                title = stringResource(R.string.settings_let_koharu_handle_translation_and_lettering_too),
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
                    Text(if (koharuTesting) stringResource(R.string.settings_testing) else stringResource(R.string.settings_test_connection))
                }
                koharuHealth?.let { health ->
                    val healthLabel = when (health) {
                        KoharuHealthResult.Ready -> stringResource(R.string.settings_ready)
                        KoharuHealthResult.BridgeUpKoharuClosed -> stringResource(R.string.settings_koharu_closed)
                        KoharuHealthResult.Unauthorized -> stringResource(R.string.settings_invalid_token)
                        is KoharuHealthResult.Unreachable -> stringResource(R.string.settings_unreachable)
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

    SettingsSectionLabel(stringResource(R.string.settings_ai_models_ocr))
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_ocr_engine),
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
                text = stringResource(R.string.settings_ml_kit_is_used_when_the_paddleocr_baberu_model_i),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val baberuReady = baberuModelState is AiModelState.Ready
    val baberuDownloading = baberuModelState is AiModelState.Downloading
    AiModelStatusCard(
        title = stringResource(R.string.settings_baberu_ocr),
        subtitle = stringResource(R.string.settings_experimental_onnx_ocr_model_ml_kit_is_used_if_mi),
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
        title = stringResource(R.string.settings_lama_ai_repair),
        subtitle = stringResource(R.string.settings_local_ai_background_repair_for_text_cleanup),
        sizeHint = "~197 MB",
        isReady = lamaReady,
        isDownloading = lamaDownloading,
        progress = (aiModelState as? AiModelState.Downloading)?.progress,
        error = (aiModelState as? AiModelState.Error)?.message,
        onDownload = onDownloadAi,
        onDelete = onDeleteAi,
        toggleTitle = stringResource(R.string.settings_ai_background_repair_lama),
        toggleSubtitle = stringResource(R.string.settings_opencv_telea_is_used_when_lama_is_missing),
        toggleChecked = aiInpaintEnabled,
        onToggleChange = onAiInpaintChange,
    )

    SettingsSectionLabel(stringResource(R.string.settings_detection_reading))
    SettingsCardGroup {
        SettingsSwitchTile(
            icon = Icons.Rounded.Build,
            title = stringResource(R.string.settings_webtoon_smart_slicing_smartstitch),
            subtitle = stringResource(R.string.settings_when_on_new_chapters_in_vertical_strip_series_ar),
            checked = smartStitchWebtoonEnabled,
            onCheckedChange = onSmartStitchChange,
        )
        SettingsGroupDivider(startIndent = 64.dp)
        SettingsSwitchTile(
            icon = Icons.Rounded.Menu,
            title = stringResource(R.string.settings_reading_order_right_to_left_manga),
            subtitle = stringResource(R.string.settings_when_on_bubbles_on_the_page_are_ordered_right_to),
            checked = readingDirectionRtl,
            onCheckedChange = onReadingDirectionRtlChange,
        )
    }

    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    SettingsSectionLabel(stringResource(R.string.settings_advanced_diagnostics))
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
                    text = stringResource(R.string.settings_advanced_diagnostics),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.settings_onnx_model_info_fallback_detector_and_diagnostic),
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
                contentDescription = if (advancedExpanded) stringResource(R.string.settings_close) else stringResource(R.string.settings_open),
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
                        text = stringResource(R.string.settings_loading_onnx_information),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "ONNX modeli: " +
                            if (info.modelAvailable) {
                                stringResource(R.string.settings_found_assets_bubble_detector_onnx)
                            } else {
                                stringResource(R.string.settings_not_found_assets_bubble_detector_onnx)
                            },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_classes,
                            info.classLabels.joinToString(", ").ifBlank { "—" },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_input_size,
                            if (info.modelAvailable) {
                                "${info.inputWidth}×${info.inputHeight}"
                            } else {
                                "—"
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (!info.modelAvailable && !useFallbackDetector) {
                        Text(
                            text = stringResource(R.string.settings_ml_kit_fallback_runs_automatically_when_the_mode),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            SettingsGroupDivider()
            SettingsSwitchTile(
                title = stringResource(R.string.settings_use_fallback_detector),
                subtitle = stringResource(R.string.settings_when_off_onnx_runs_if_the_onnx_model_is_availabl),
                checked = useFallbackDetector,
                onCheckedChange = onUseFallbackDetectorChange,
            )
            if (com.fukivo.app.BuildConfig.DEBUG) {
                SettingsGroupDivider()
                SettingsSwitchTile(
                    title = stringResource(R.string.settings_save_diagnostic_trace),
                    subtitle = stringResource(R.string.settings_when_on_trace_jsonl_and_intermediate_images_are),
                    checked = debugTraceEnabled,
                    onCheckedChange = onDebugTraceChange,
                )
                SettingsGroupDivider()
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TextButton(onClick = onClearTraceLogs) {
                        Text(stringResource(R.string.settings_clear_diagnostic_logs))
                    }
                    latestTraceZip?.let { zipPath ->
                        Text(
                            text = stringResource(R.string.settings_latest_trace_archive, zipPath),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceReaderSettings(
    themePreferences: com.fukivo.app.domain.theme.ThemePreferences,
    appLanguage: AppLanguage,
    onAppLanguageChange: (AppLanguage) -> Unit,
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
    var showLanguageSheet by remember { mutableStateOf(false) }
    val themeModeLabels = ThemeMode.entries.associateWith { themeModeShortLabel(it) }
    val systemResolved = remember {
        val tag = java.util.Locale.getDefault().toLanguageTag()
        AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, tag)
    }
    val currentLanguageLabel = when (appLanguage) {
        AppLanguage.SYSTEM -> "${stringResource(R.string.language_system)} (${systemResolved.codeLabel})"
        else -> appLanguage.optionLabel()
    }

    ThemeLivePreviewCard(preferences = themePreferences)

    SettingsSectionLabel(stringResource(R.string.settings_language_section))
    SettingsCardGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showLanguageSheet = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_language_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.settings_language_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = currentLanguageLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showLanguageSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLanguageSheet = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_language_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                AppLanguage.OPTIONS.forEach { option ->
                    val selected = option == appLanguage
                    val label = when (option) {
                        AppLanguage.SYSTEM ->
                            "${stringResource(R.string.language_system)} (${systemResolved.codeLabel})"
                        else -> option.optionLabel()
                    }
                    Surface(
                        onClick = {
                            onAppLanguageChange(option)
                            showLanguageSheet = false
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    SettingsSectionLabel(stringResource(R.string.settings_theme_mode))
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsSegmentedSelector(
                options = ThemeMode.entries,
                selected = themePreferences.mode,
                label = { themeModeLabels[it].orEmpty() },
                onSelect = onThemeModeChange,
            )
            Text(
                text = stringResource(R.string.settings_when_system_is_selected_the_device_s_dark_light),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SettingsSectionLabel(stringResource(R.string.settings_color_palette))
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
                    Text(stringResource(R.string.settings_edit_color))
                }
            }
            Text(
                text = stringResource(R.string.settings_material_you_dynamic_uses_android_12_device_wall),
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

    SettingsSectionLabel(stringResource(R.string.settings_dark_theme))
    SettingsCardGroup {
        SettingsSwitchTile(
            icon = Icons.Rounded.Star,
            title = stringResource(R.string.settings_amoled_pure_black),
            subtitle = stringResource(R.string.settings_makes_the_background_000000_in_dark_theme),
            checked = themePreferences.amoledBlack,
            onCheckedChange = onAmoledBlackChange,
        )
    }

    SettingsSectionLabel(stringResource(R.string.settings_dragon_background))
    SettingsCardGroup {
        SettingsSwitchTile(
            icon = Icons.Rounded.Star,
            title = stringResource(R.string.settings_dragon_background_2),
            subtitle = stringResource(R.string.settings_shows_a_theme_matched_dragon_layer_on_the_librar),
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
                text = stringResource(R.string.settings_dragon_accent_color),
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
                text = stringResource(R.string.settings_theme_color_follows_the_selected_palette_s_prima),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SettingsSectionLabel(stringResource(R.string.settings_navigation_reader))
    SettingsCardGroup {
        SettingsHubTile(
            icon = Icons.Rounded.Menu,
            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
            iconContainer = MaterialTheme.colorScheme.primaryContainer,
            title = stringResource(R.string.settings_bottom_navigation_bar),
            subtitle = stringResource(R.string.settings_tab_order_and_visibility),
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
                    text = stringResource(R.string.settings_reader),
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
                Text(stringResource(R.string.settings_reader_settings))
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
    val extensionIntervalLabels = ExtensionUpdateInterval.entries.associateWith { intervalLabel(it) }
    val libraryIntervalLabels = LibraryUpdateInterval.entries.associateWith { intervalLabel(it) }
    SettingsSectionLabel(stringResource(R.string.settings_extension_update_check))
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsSegmentedSelector(
                options = ExtensionUpdateInterval.entries,
                selected = extensionUpdateInterval,
                label = { extensionIntervalLabels[it].orEmpty() },
                onSelect = onExtensionIntervalChange,
            )
        }
        SettingsGroupDivider()
        SettingsSwitchTile(
            icon = Icons.Rounded.Refresh,
            title = stringResource(R.string.settings_wi_fi_only),
            checked = extensionUpdateWifiOnly,
            onCheckedChange = onExtensionWifiOnlyChange,
        )
    }

    SettingsSectionLabel(stringResource(R.string.settings_tracked_updates))
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsSegmentedSelector(
                options = LibraryUpdateInterval.entries,
                selected = libraryUpdateInterval,
                label = { libraryIntervalLabels[it].orEmpty() },
                onSelect = onLibraryIntervalChange,
            )
        }
        SettingsGroupDivider()
        SettingsSwitchTile(
            icon = Icons.Rounded.Refresh,
            title = stringResource(R.string.settings_wi_fi_only),
            checked = libraryUpdateWifiOnly,
            onCheckedChange = onLibraryWifiOnlyChange,
        )
        SettingsGroupDivider()
        SettingsSwitchTile(
            icon = Icons.Rounded.Notifications,
            title = stringResource(R.string.settings_auto_download_new_chapters),
            subtitle = stringResource(R.string.settings_runs_only_while_the_app_is_open_off_by_default),
            checked = libraryAutoDownload,
            onCheckedChange = onLibraryAutoDownloadChange,
        )
    }

    SettingsSectionLabel(stringResource(R.string.settings_downloads))
    SettingsCardGroup {
        SettingsHubTile(
            icon = Icons.Rounded.ArrowForward,
            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
            title = stringResource(R.string.settings_download_queue),
            subtitle = stringResource(R.string.settings_progress_pause_and_ordering),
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
    SettingsSectionLabel(stringResource(R.string.settings_settings_backup))
    SettingsCardGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_theme_navigation_reader_translation_detection_gl),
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
                        text = stringResource(R.string.settings_export),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
                FilledTonalButton(
                    onClick = onImportSettings,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.settings_import_2),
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
                        text = stringResource(R.string.settings_back_up_to_drive),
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
                        text = stringResource(R.string.settings_restore_from_drive),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    SettingsSectionLabel(stringResource(R.string.settings_storage))
    SettingsCardGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_stream_cache),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    R.string.settings_stream_cache_limit,
                    Formatter.formatFileSize(context, streamCacheBytes),
                    (StreamPageCache.MAX_STREAM_CACHE_BYTES / 1024 / 1024).toInt(),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onRequestClearStreamCache) {
                Text(stringResource(R.string.settings_clear_cache))
            }
        }
    }

    SettingsSectionLabel(stringResource(R.string.settings_developer))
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
