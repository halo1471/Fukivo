package com.example.panelceviri.ui.translation

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.domain.translation.LocalApiMode
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationLanguages
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TranslationEngineEditorScreen(
    profileId: String?,
    onBack: () -> Unit,
    viewModel: TranslationEnginesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editor = state.editor
    var openedEditor by remember { mutableStateOf(false) }

    LaunchedEffect(profileId) {
        if (profileId == null) viewModel.startCreate() else viewModel.startEdit(profileId)
    }

    LaunchedEffect(editor) {
        if (editor != null) {
            openedEditor = true
        } else if (openedEditor) {
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (profileId == null) "Yeni Motor" else "Motoru Düzenle") },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.closeEditor()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            viewModel.save()
                        },
                        enabled = editor != null,
                    ) { Text("Kaydet") }
                },
            )
        },
    ) { padding ->
        if (editor == null) {
            Text(
                text = "Yükleniyor...",
                modifier = Modifier.padding(padding).padding(24.dp),
            )
            return@Scaffold
        }

        val draft = editor.draft
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (editor.errors.isNotEmpty()) {
                Column {
                    editor.errors.forEach { error ->
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            SectionTitle("Motor tipi")
            EngineTypePicker(
                selected = draft.type,
                onSelected = viewModel::selectType,
            )

            OutlinedTextField(
                value = draft.name,
                onValueChange = { value -> viewModel.updateDraft { it.copy(name = value) } },
                label = { Text("Profil adı") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            if (draft.type.usesBaseUrl()) {
                OutlinedTextField(
                    value = draft.baseUrl,
                    onValueChange = { value -> viewModel.updateDraft { it.copy(baseUrl = value) } },
                    label = { Text("Sunucu adresi (base URL)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }

            if (draft.type.isLlm) {
                OutlinedTextField(
                    value = draft.model,
                    onValueChange = { value -> viewModel.updateDraft { it.copy(model = value) } },
                    label = { Text("Model") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }

            if (draft.type == TranslationEngineType.LOCAL) {
                Text("Yerel API modu", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LocalApiMode.entries.forEach { mode ->
                        FilterChip(
                            selected = draft.localApi == mode,
                            onClick = { viewModel.updateDraft { it.copy(localApi = mode) } },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }

            if (draft.type == TranslationEngineType.DEEPL_FREE) {
                OutlinedTextField(
                    value = draft.deepLxUrl,
                    onValueChange = { value -> viewModel.updateDraft { it.copy(deepLxUrl = value) } },
                    label = { Text("DeepLX URL (opsiyonel)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Text(
                    text = "Boş ise doğrudan gizli WebView kullanılır.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (draft.type.usesApiKey()) {
                OutlinedTextField(
                    value = editor.keyInput,
                    onValueChange = viewModel::setKeyInput,
                    label = {
                        Text(
                            if (editor.hasStoredKey) "API anahtarı (kayıtlı, değiştirmek için yazın)"
                            else "API anahtarı",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (editor.hasStoredKey || editor.keyInput.isNotBlank()) {
                    Row {
                        TextButton(onClick = viewModel::toggleClearKey) {
                            Text(if (editor.clearKey) "Temizlemeyi geri al" else "Anahtarı temizle")
                        }
                    }
                }
                Text(
                    text = "Anahtar yalnızca şifreli olarak cihazda saklanır; URL'ye, yedeğe veya loglara yazılmaz.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (draft.type.supportsVisionOption) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Görsel (kırpılmış baloncuk) desteği",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Switch(
                        checked = draft.supportsVision,
                        onCheckedChange = { value ->
                            viewModel.updateDraft { it.copy(supportsVision = value) }
                        },
                    )
                }
            }

            if (draft.type.isLlm) {
                var advancedExpanded by remember { mutableStateOf(false) }
                TextButton(onClick = { advancedExpanded = !advancedExpanded }) {
                    Text(
                        text = "Gelişmiş API Ayarları " + if (advancedExpanded) "▲" else "▼",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                if (advancedExpanded) {
                    OutlinedTextField(
                        value = draft.systemPrompt,
                        onValueChange = { value -> viewModel.updateDraft { it.copy(systemPrompt = value) } },
                        label = { Text("Özel sistem prompt'u") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                    )
                    TextButton(
                        onClick = {
                            viewModel.updateDraft { it.copy(systemPrompt = defaultSystemPrompt) }
                        },
                    ) {
                        Text("Varsayılan profesyonel prompt'u yükle")
                    }
                    Text(
                        text = "Sıcaklık: ${"%.2f".format(draft.temperature)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = draft.temperature,
                        onValueChange = { value -> viewModel.updateDraft { it.copy(temperature = value) } },
                        valueRange = 0f..1.5f,
                    )
                    Text(
                        text = "Top P: ${"%.2f".format(draft.topP)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = draft.topP,
                        onValueChange = { value -> viewModel.updateDraft { it.copy(topP = value) } },
                        valueRange = 0.1f..1.0f,
                    )
                    OutlinedTextField(
                        value = draft.maxTokens?.toString().orEmpty(),
                        onValueChange = { value ->
                            val digits = value.filter { it.isDigit() }
                            val parsed = digits.toIntOrNull()?.takeIf { it > 0 }
                            viewModel.updateDraft { it.copy(maxTokens = parsed) }
                        },
                        label = { Text("Max Tokens (boş = sunucu varsayılanı)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                    )
                    Text(
                        text = "Eş zamanlı istek: ${draft.maxConcurrentRequests}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = draft.maxConcurrentRequests.toFloat(),
                        onValueChange = { value ->
                            viewModel.updateDraft { it.copy(maxConcurrentRequests = value.roundToInt()) }
                        },
                        valueRange = 1f..4f,
                        steps = 2,
                    )
                }
            }

            if (draft.type == TranslationEngineType.MLKIT_OFFLINE) {
                SectionTitle("ML Kit dil paketleri")
                Text(
                    text = "Çevrimdışı çalışmak için kaynak ve hedef dil paketleri indirilmelidir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TranslationLanguages.ALL.forEach { language ->
                    val downloaded = language.code in state.mlKitDownloaded
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(language.label)
                        TextButton(
                            onClick = {
                                if (downloaded) {
                                    viewModel.deleteMlKitLanguage(language.code)
                                } else {
                                    viewModel.downloadMlKitLanguage(language.code)
                                }
                            },
                            enabled = state.mlKitBusy == null,
                        ) {
                            Text(
                                when {
                                    state.mlKitBusy == language.code -> "Isleniyor..."
                                    downloaded -> "Sil"
                                    else -> "Indir"
                                },
                            )
                        }
                    }
                }
            }

            SectionTitle("Doğrulama")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::testConnection, enabled = !editor.isTesting) {
                    Text(if (editor.isTesting) "Test ediliyor..." else "Bağlantıyı test et")
                }
                OutlinedButton(onClick = viewModel::runTestTranslation, enabled = !editor.isTesting) {
                    Text("Deneme Çevirisi")
                }
            }
            editor.testResult?.let { result ->
                Text(
                    text = result,
                    color = if (result.startsWith("Hata")) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            editor.testTranslation?.let { translation ->
                Text(
                    text = "Örnek çıktı: $translation",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            editor.testDiagnostics?.let { diagnostics ->
                Text(
                    text = "WebView teşhisi: $diagnostics",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = viewModel::openWebViewForCheck) {
                    Text("WebView'da aç / doğrula")
                }
            }

            Button(
                onClick = { viewModel.save() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Kaydet") }
        }
    }
}

@Composable
private fun EngineTypePicker(
    selected: TranslationEngineType,
    onSelected: (TranslationEngineType) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { expanded = true }) {
            Text(selected.label)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            TranslationEngineType.entries.forEach { type ->
                DropdownMenuItem(
                    text = { Text(type.label) },
                    onClick = {
                        expanded = false
                        onSelected(type)
                    },
                )
            }
        }
    }
}

private fun TranslationEngineType.usesApiKey(): Boolean = when (this) {
    TranslationEngineType.OPENAI,
    TranslationEngineType.GEMINI,
    TranslationEngineType.DEEPL_API,
    TranslationEngineType.LIBRE_TRANSLATE,
    -> true
    else -> false
}
