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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.panelceviri.data.model.ModelDownloadState
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import com.example.panelceviri.domain.detection.DetectionModelKind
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
    val pipelineMode by viewModel.pipelineMode.collectAsStateWithLifecycle()
    val includeTextFree by viewModel.includeTextFree.collectAsStateWithLifecycle()
    val modeInstallable by viewModel.modeInstallable.collectAsStateWithLifecycle()
    val modelDownloadState by viewModel.modelDownloadState.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val recVerificationError by viewModel.recVerificationError.collectAsStateWithLifecycle()
    val themePreferences by viewModel.themePreferences.collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val backupMessage by viewModel.backupMessage.collectAsStateWithLifecycle()
    var confirmClearStreamCache by remember { mutableStateOf(false) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var modelManagementExpanded by rememberSaveable { mutableStateOf(false) }
    var pendingModelDelete by remember {
        mutableStateOf<com.example.panelceviri.domain.detection.DetectionModelKind?>(null)
    }
    var pendingModelImport by remember {
        mutableStateOf<com.example.panelceviri.domain.detection.DetectionModelKind?>(null)
    }
    val modelImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val kind = pendingModelImport
        pendingModelImport = null
        if (uri != null && kind != null) viewModel.importModel(kind, uri)
    }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(viewModel::exportSettingsTo) }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::prepareImport) }

    LaunchedEffect(Unit) {
        viewModel.refreshStreamCacheSize()
        viewModel.refreshModelStatus()
    }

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
            Text(
                text = "Mod yalnızca hangi yerel modellerin kullanılacağını belirler; " +
                    "orijinal sayfa görseli hiçbir modda değiştirilmez.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DetectionPipelineMode.entries.forEach { mode ->
                    val installable = modeInstallable[mode] ?: false
                    val blocked = mode.needsAnyModel && !installable
                    FilterChip(
                        selected = pipelineMode == mode,
                        enabled = !blocked,
                        onClick = { viewModel.setPipelineMode(mode) },
                        label = { Text(mode.displayName + if (blocked) " ⬇" else "") },
                    )
                }
            }
            Text(
                text = when {
                    pipelineMode.requiresPaddle && modeInstallable[pipelineMode] != true ->
                        "Paddle modelleri hazır değil; eksik model yedeğe düşüyor (aşağıdan indirin)."
                    pipelineMode.requiresPaddle -> "Aktif: ${pipelineMode.displayName} (Paddle det/rec)"
                    pipelineMode.requiresLegacyOnnxAsset && modeInstallable[pipelineMode] != true ->
                        "APK içinde eski ONNX modeli yok; ML Kit yedeği çalışır."
                    pipelineMode.requiresBubbleModel && modeInstallable[pipelineMode] != true ->
                        "Ascon modeli indirilmedi (yedek kullanılıyor)."
                    else -> "Aktif: ${pipelineMode.displayName}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Kurulu modeller: " +
                    Formatter.formatFileSize(context, models.installedBytes) + " / " +
                    Formatter.formatFileSize(context, models.totalBytes) +
                    " · Ascon: " + if (
                        models.models.any { it.kind == DetectionModelKind.ASCON_BUBBLE && it.installed }
                    ) {
                        "var"
                    } else {
                        "yok"
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = models.statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (models.allReady) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            recVerificationError?.let { message ->
                Text(
                    text = "PaddleOCR Rec doğrulaması: $message",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (!models.legacyOnnxAssetAvailable) {
                Text(
                    text = "\"ONNX + ML Kit (Eski Ana)\": ne APK içinde ne indirilen modeller arasında " +
                        "eski ONNX modeli yok; seçilirse ML Kit yedeği çalışır. " +
                        "İsterseniz aşağıdaki satırdan indirebilirsiniz.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (val state = modelDownloadState) {
                is ModelDownloadState.Running -> {
                    LinearProgressIndicator(
                        progress = { state.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "${state.fileName} · %${state.percent}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = viewModel::cancelModelDownload) {
                        Text("İndirmeyi iptal et")
                    }
                }
                is ModelDownloadState.Partial -> {
                    Text(
                        text = "Kısmi indirme: " +
                            state.failed.joinToString(", ") { it.fileName } + " indirilemedi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    state.failed.take(2).forEach { failure ->
                        Text(
                            text = "${failure.fileName}: ${failure.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                is ModelDownloadState.Warning -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                is ModelDownloadState.Error -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                is ModelDownloadState.Done, ModelDownloadState.Idle -> Unit
            }
            // Katlanabilir model yönetimi (Tur 1): varsayılan kapalı.
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { modelManagementExpanded = !modelManagementExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Model Yönetimi (${models.models.count { it.installed }}/${models.models.size} kurulu)",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (modelManagementExpanded) {
                                Icons.Filled.KeyboardArrowUp
                            } else {
                                Icons.Filled.KeyboardArrowDown
                            },
                            contentDescription = if (modelManagementExpanded) "Daralt" else "Genişlet",
                        )
                    }
                    if (modelManagementExpanded) {
                    Button(
                        onClick = viewModel::downloadMissingModels,
                        enabled = modelDownloadState !is ModelDownloadState.Running && !models.allReady,
                    ) {
                        Text("Eksik tüm modelleri indir (yalnız Wi-Fi)")
                    }
                    models.models.forEach { model ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(model.title, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = (if (model.installed) "Kurulu" else "Kurulu değil") + " · " +
                                        Formatter.formatFileSize(context, model.bytes) + " · " +
                                        model.license + " · " + model.fileName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (model.installed) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            if (model.installed) {
                                OutlinedButton(onClick = { pendingModelDelete = model.kind }) {
                                    Text("Sil")
                                }
                            } else {
                                Button(
                                    onClick = { viewModel.downloadModel(model.kind) },
                                    enabled = modelDownloadState !is ModelDownloadState.Running,
                                ) {
                                    Text("İndir")
                                }
                            }
                            TextButton(
                                onClick = {
                                    pendingModelImport = model.kind
                                    modelImportLauncher.launch(arrayOf("*/*"))
                                },
                            ) {
                                Text("Dosyadan seç")
                            }
                        }
                    }
                    Text(
                        text = "Dosyadan seç: resmî .onnx (boyut + SHA-256 doğrulanır) veya " +
                            "inference.yml / .txt sözlük (18.708 giriş, 18.710 sınıf).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                        Text(
                            text = "Toplu indirme eski ONNX dedektörünü (67 MB) içermez; " +
                                "onu satırından tek tek indirebilirsiniz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Anlatım ve baloncuk dışı yazıları da algıla (text_free)",
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = includeTextFree,
                    onCheckedChange = viewModel::setIncludeTextFree,
                )
            }
            Text(
                text = "Kapalıyken yalnızca konuşma baloncukları çevrilir; anlatı kutuları ve " +
                    "baloncuk dışı yazılar atlanır. Açmak yanlış algılamaları artırabilir.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

    if (pendingModelDelete != null) {
        val kind = pendingModelDelete
        AlertDialog(
            onDismissRequest = { pendingModelDelete = null },
            title = { Text("Model silinsin mi?") },
            text = {
                Text(
                    "Yalnızca cihazdaki model dosyası silinir; bölümler, çeviriler ve " +
                        "kütüphane verisi etkilenmez. Model gerekirse yeniden indirilebilir.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingModelDelete = null
                        if (kind != null) viewModel.deleteModel(kind)
                    },
                ) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { pendingModelDelete = null }) { Text("Vazgeç") }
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
