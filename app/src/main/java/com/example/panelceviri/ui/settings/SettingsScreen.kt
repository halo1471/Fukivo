package com.example.panelceviri.ui.settings

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.domain.theme.AppPalette
import com.example.panelceviri.domain.theme.ThemeMode
import com.example.panelceviri.data.updates.LibraryUpdateInterval
import com.example.panelceviri.extension.store.ExtensionUpdateInterval
import com.example.panelceviri.ui.downloads.DownloadSettingsControls
import com.example.panelceviri.ui.reader.ReaderSettingsScope
import com.example.panelceviri.ui.reader.ReaderSettingsSheet
import com.example.panelceviri.ui.reader.label

@OptIn(ExperimentalLayoutApi::class)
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
    val koharuBridgeAutoOnRead by viewModel.koharuBridgeAutoOnRead.collectAsStateWithLifecycle()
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
        com.example.panelceviri.data.files.DriveTransferHelper.extractUris(result.data)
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

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(bottom = 16.dp),
        )

        SettingsRow(
            title = stringResource(R.string.settings_extensions),
            subtitle = stringResource(R.string.settings_extensions_summary),
            onClick = onOpenExtensions,
        )
        HorizontalDivider()

        SettingsRow(
            title = stringResource(R.string.settings_extension_store),
            subtitle = stringResource(R.string.settings_extension_store_summary),
            onClick = onOpenExtensionStore,
        )
        HorizontalDivider()

        SettingsRow(
            title = "Çeviri Motorları",
            subtitle = "Çeviri motorlarını ekleyin, düzenleyin ve gizlilik tercihlerini yönetin.",
            onClick = onOpenTranslationEngines,
        )
        HorizontalDivider()

        // Ayarlar > Çeviri > Algılama
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Çeviri > Algılama",
                style = MaterialTheme.typography.titleMedium,
            )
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
                )
                Text(
                    text = "Sınıflar: ${info.classLabels.joinToString(", ").ifBlank { "—" }}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Girdi boyutu: " +
                        if (info.modelAvailable) {
                            "${info.inputWidth}×${info.inputHeight}"
                        } else {
                            "—"
                        },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!info.modelAvailable && !useFallbackDetector) {
                    Text(
                        text = "Model yokken ML Kit yedeği otomatik çalışır.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Yedek dedektörü kullan", modifier = Modifier.weight(1f))
                Switch(
                    checked = useFallbackDetector,
                    onCheckedChange = viewModel::setUseFallbackDetector,
                )
            }
            Text(
                text = "Kapalıyken ONNX modeli varsa ONNX çalışır, yoksa ML Kit yedeği " +
                    "otomatik kullanılır. Açıkken ONNX varken de yedek dedektör zorlanır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Teşhis izi kaydet", modifier = Modifier.weight(1f))
                Switch(
                    checked = debugTraceEnabled,
                    onCheckedChange = viewModel::setDebugTraceEnabled,
                )
            }
            Text(
                text = "Açıkken her analiz/çeviri oturumu için trace.jsonl ve ara görüntüler " +
                    "uygulamanın özel depolama alanına (debug_trace) yazılır. Varsayılan kapalıdır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Webtoon Akıllı Dilimleme (SmartStitch)", modifier = Modifier.weight(1f))
                Switch(
                    checked = smartStitchWebtoonEnabled,
                    onCheckedChange = viewModel::setSmartStitchWebtoonEnabled,
                )
            }
            Text(
                text = "Açıkken yeni bölümler dikey şerit serilerde güvenli dilimlenir; klasik manga " +
                    "sayfalarına dokunulmaz. Varsayılan açıktır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("OCR motoru", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = ocrEngineMode ==
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.OCR_MODE_PADDLE,
                    onClick = { viewModel.setOcrEngineMode(
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.OCR_MODE_PADDLE,
                    ) },
                    label = { Text("PaddleOCR (ONNX - Deneysel)") },
                )
                FilterChip(
                    selected = ocrEngineMode ==
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.OCR_MODE_ML_KIT,
                    onClick = { viewModel.setOcrEngineMode(
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.OCR_MODE_ML_KIT,
                    ) },
                    label = { Text("ML Kit") },
                )
                FilterChip(
                    selected = ocrEngineMode ==
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.OCR_MODE_BABERU,
                    onClick = { viewModel.setOcrEngineMode(
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.OCR_MODE_BABERU,
                    ) },
                    label = { Text("Baberu OCR (ONNX)") },
                )
            }
            Text(
                text = "PaddleOCR/Baberu modeli yoksa veya Korece seçiliyse ML Kit kullanılır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = when (val state = baberuModelState) {
                    is com.example.panelceviri.data.render.AiModelState.Downloading ->
                        "Baberu indiriliyor: %${(state.progress * 100).toInt()}"
                    is com.example.panelceviri.data.render.AiModelState.Ready -> "Baberu OCR modeli hazır."
                    is com.example.panelceviri.data.render.AiModelState.Error -> "Baberu hatası: ${state.message}"
                    com.example.panelceviri.data.render.AiModelState.NotDownloaded ->
                        "Baberu OCR modeli indirilmedi (~122 MB). İndirilmezse ML Kit kullanılır."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val baberuReady = baberuModelState is com.example.panelceviri.data.render.AiModelState.Ready
                if (!baberuReady) {
                    OutlinedButton(onClick = viewModel::downloadBaberuModel) {
                        Text("Baberu OCR Modelini İndir (~122 MB)")
                    }
                }
                if (baberuReady) {
                    OutlinedButton(onClick = viewModel::deleteBaberuModel) {
                        Text("Baberu Modelini Sil")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Okuma Sırası (Sağdan-Sola Manga)", modifier = Modifier.weight(1f))
                Switch(
                    checked = readingDirectionRtl,
                    onCheckedChange = viewModel::setReadingDirectionRtl,
                )
            }
            Text(
                text = "Açıkken sayfa içindeki baloncuklar sağdan-sola sıralanır (Japon manga). " +
                    "Varsayılan kapalıdır (manhwa: soldan-sağa).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Performans / Pil modu", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = performanceMode ==
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_BALANCED,
                    onClick = {
                        viewModel.setPerformanceMode(
                            com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_BALANCED,
                        )
                    },
                    label = { Text("Dengeli") },
                )
                FilterChip(
                    selected = performanceMode ==
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_BATTERY_SAVER,
                    onClick = {
                        viewModel.setPerformanceMode(
                            com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_BATTERY_SAVER,
                        )
                    },
                    label = { Text("Pil Tasarrufu") },
                )
                FilterChip(
                    selected = performanceMode ==
                        com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_MAX_QUALITY,
                    onClick = {
                        viewModel.setPerformanceMode(
                            com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_MAX_QUALITY,
                        )
                    },
                    label = { Text("Maks. Kalite") },
                )
            }
            Text(
                text = "Pil tasarrufunda hızlı ML Kit OCR ve SOLID/TELEA kullanılır; " +
                    "ağır ONNX OCR ve LaMa AI onarımı atlanır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("AI Arka Plan Onarımı (LaMa)", modifier = Modifier.weight(1f))
                Switch(
                    checked = aiInpaintEnabled,
                    onCheckedChange = viewModel::setAiInpaintEnabled,
                )
            }
            Text(
                text = when (val state = aiModelState) {
                    is com.example.panelceviri.data.render.AiModelState.Downloading ->
                        "Model indiriliyor: %${(state.progress * 100).toInt()}"
                    is com.example.panelceviri.data.render.AiModelState.Ready -> "LaMa modeli hazır."
                    is com.example.panelceviri.data.render.AiModelState.Error -> "Model hatası: ${state.message}"
                    com.example.panelceviri.data.render.AiModelState.NotDownloaded ->
                        "LaMa modeli indirilmedi (~197 MB). İndirilmezse OpenCV TELEA kullanılır."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ready = aiModelState is com.example.panelceviri.data.render.AiModelState.Ready
                if (!ready) {
                    OutlinedButton(onClick = viewModel::downloadAiModel) {
                        Text("Modeli İndir (~197 MB)")
                    }
                }
                if (ready) {
                    OutlinedButton(onClick = viewModel::deleteAiModel) {
                        Text("Modeli Sil")
                    }
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("PC Hızlandırma (Koharu Bridge)", modifier = Modifier.weight(1f))
                Switch(
                    checked = koharuBridgeEnabled,
                    onCheckedChange = viewModel::setKoharuBridgeEnabled,
                )
            }
            Text(
                text = "Ev Wi-Fi'sinde PC GPU ile 3 sn tespit+OCR+LaMa; PC kapalıysa otomatik " +
                    "telefon içi offline motora döner.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (koharuBridgeEnabled) {
                OutlinedTextField(
                    value = koharuBridgeUrl,
                    onValueChange = viewModel::setKoharuBridgeUrl,
                    label = { Text("Sunucu Adresi") },
                    supportingText = { Text("LDPlayer/emülatör: http://10.0.2.2:8787") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = koharuBridgeToken,
                    onValueChange = viewModel::setKoharuBridgeToken,
                    label = { Text("Güvenlik Anahtarı (isteğe bağlı)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Çeviri ve yazıyı da Koharu yapsın (Tam Mod)",
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = koharuBridgeFullPipeline,
                        onCheckedChange = viewModel::setKoharuBridgeFullPipeline,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Okurken otomatik işle (mevcut + sonraki 2 sayfa)",
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = koharuBridgeAutoOnRead,
                        onCheckedChange = viewModel::setKoharuBridgeAutoOnRead,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = viewModel::testKoharuConnection,
                        enabled = !koharuTesting,
                    ) {
                        Text(if (koharuTesting) "Test ediliyor..." else "Bağlantıyı Test Et")
                    }
                    koharuHealth?.let { health ->
                        val label = when (health) {
                            com.example.panelceviri.data.analysis.KoharuHealthResult.Ready -> "Hazır"
                            com.example.panelceviri.data.analysis.KoharuHealthResult.BridgeUpKoharuClosed ->
                                "Koharu kapalı"
                            com.example.panelceviri.data.analysis.KoharuHealthResult.Unauthorized ->
                                "Anahtar hatalı"
                            is com.example.panelceviri.data.analysis.KoharuHealthResult.Unreachable ->
                                "Ulaşılamadı"
                        }
                        val color = if (
                            health == com.example.panelceviri.data.analysis.KoharuHealthResult.Ready
                        ) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                        Text(label, color = color, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            TextButton(onClick = viewModel::clearTraceLogs) {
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
        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Eklenti güncelleme kontrolü", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ExtensionUpdateInterval.OFF to "Kapalı",
                    ExtensionUpdateInterval.SIX to "6",
                    ExtensionUpdateInterval.TWELVE to "12",
                    ExtensionUpdateInterval.TWENTY_FOUR to "24",
                ).forEach { (interval, label) ->
                    FilterChip(
                        selected = extensionUpdateInterval == interval,
                        onClick = { viewModel.setExtensionUpdateInterval(interval) },
                        label = { Text(label) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Yalnızca Wi-Fi", modifier = Modifier.weight(1f))
                Switch(
                    checked = extensionUpdateWifiOnly,
                    onCheckedChange = viewModel::setExtensionUpdateWifiOnly,
                )
            }
        }

        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Takip edilenler güncellemesi", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    LibraryUpdateInterval.OFF to "Kapalı",
                    LibraryUpdateInterval.SIX to "6",
                    LibraryUpdateInterval.TWELVE to "12",
                    LibraryUpdateInterval.TWENTY_FOUR to "24",
                ).forEach { (interval, label) ->
                    FilterChip(
                        selected = libraryUpdateInterval == interval,
                        onClick = { viewModel.setLibraryUpdateInterval(interval) },
                        label = { Text(label) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Yalnızca Wi-Fi", modifier = Modifier.weight(1f))
                Switch(
                    checked = libraryUpdateWifiOnly,
                    onCheckedChange = viewModel::setLibraryUpdateWifiOnly,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Yeni bölümleri otomatik indir")
                    Text(
                        text = "Yalnızca uygulama açıkken çalışır. Varsayılan kapalı.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = libraryAutoDownload,
                    onCheckedChange = viewModel::setLibraryAutoDownload,
                )
            }
        }

        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "İndirmeler", style = MaterialTheme.typography.titleMedium)
            SettingsRow(
                title = "İndirme kuyruğu",
                subtitle = "İlerleme, duraklatma ve sıralama",
                onClick = onOpenDownloads,
            )
            DownloadSettingsControls(
                wifiOnly = downloadWifiOnly,
                maxConcurrentChapters = downloadMaxConcurrent,
                onWifiOnlyChange = viewModel::setDownloadWifiOnly,
                onMaxConcurrentChange = viewModel::setDownloadMaxConcurrentChapters,
            )
        }

        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Görünüm / Tema", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themePreferences.mode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppPalette.entries.forEach { palette ->
                    FilterChip(
                        selected = themePreferences.palette == palette,
                        onClick = { viewModel.setThemePalette(palette) },
                        label = { Text(palette.label) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "AMOLED saf siyah")
                    Text(
                        text = "Karanlık temada arka planı #000000 yapar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = themePreferences.amoledBlack,
                    onCheckedChange = viewModel::setAmoledBlack,
                )
            }
        }

        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Gezinme", style = MaterialTheme.typography.titleMedium)
            SettingsRow(
                title = "Alt gezinme çubuğu",
                subtitle = "Sekme sırası ve görünürlüğü",
                onClick = onOpenNavigationSettings,
            )
        }

        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Okuyucu", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${readerSettings.readingMode.label()} • ${readerSettings.backgroundMode.label()} arka plan",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { showReaderSettings = true }) { Text("Okuyucu ayarları") }
        }

        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Ayarları yedekleme", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Tema, gezinme, okuyucu, çeviri/algılama, sözlük ve motor profilleri " +
                    "tek JSON dosyasına aktarılır. API anahtarları yedeğe yazılmaz.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { exportLauncher.launch("panelceviri-ayarlar.json") },
            ) { Text("Ayarları dışa aktar") }
            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
            ) { Text("Ayarları içe aktar") }
            Button(onClick = { viewModel.exportSettingsToDrive() }) {
                Text("Google Drive'a yedekle")
            }
            OutlinedButton(
                onClick = {
                    driveImportLauncher.launch(
                        com.example.panelceviri.data.files.DriveTransferHelper.buildDriveImportIntent(
                            context = context,
                            mimeType = "application/json",
                            allowMultiple = false,
                        ),
                    )
                },
            ) { Text("Google Drive'dan geri yükle") }
        }

        HorizontalDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Stream önbelleği", style = MaterialTheme.typography.titleMedium)
            Text(
                text = Formatter.formatFileSize(context, streamCacheBytes) +
                    " · ${StreamPageCache.MAX_STREAM_CACHE_BYTES / 1024 / 1024} MB LRU",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { confirmClearStreamCache = true }) { Text("Önbelleği temizle") }
        }

        HorizontalDivider()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_network_log),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.settings_network_log_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = networkLogEnabled,
                onCheckedChange = viewModel::setNetworkLogEnabled,
            )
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
private fun SettingsRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
