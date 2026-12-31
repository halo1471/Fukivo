package com.fukivo.app.ui.translation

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.domain.translation.LocalApiMode
import com.fukivo.app.domain.translation.TranslationEngineType
import com.fukivo.app.domain.translation.TranslationLanguages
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
                title = {
                    Text(
                        if (profileId == null) {
                            stringResource(R.string.translation_editor_new)
                        } else {
                            stringResource(R.string.translation_editor_edit)
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.closeEditor()
                        onBack()
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            viewModel.save()
                        },
                        enabled = editor != null,
                    ) { Text(stringResource(R.string.library_save)) }
                },
            )
        },
    ) { padding ->
        if (editor == null) {
            Text(
                text = stringResource(R.string.translation_editor_loading),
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

            SectionTitle(stringResource(R.string.translation_editor_engine_type))
            EngineTypePicker(
                selected = draft.type,
                onSelected = viewModel::selectType,
            )

            OutlinedTextField(
                value = draft.name,
                onValueChange = { value -> viewModel.updateDraft { it.copy(name = value) } },
                label = { Text(stringResource(R.string.translation_editor_profile_name)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            if (draft.type.usesBaseUrl()) {
                OutlinedTextField(
                    value = draft.baseUrl,
                    onValueChange = { value -> viewModel.updateDraft { it.copy(baseUrl = value) } },
                    label = { Text(stringResource(R.string.translation_editor_base_url)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }

            if (draft.type.isLlm) {
                OutlinedTextField(
                    value = draft.model,
                    onValueChange = { value -> viewModel.updateDraft { it.copy(model = value) } },
                    label = { Text(stringResource(R.string.translation_editor_model)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }

            if (draft.type == TranslationEngineType.LOCAL) {
                Text(
                    stringResource(R.string.translation_editor_local_api_mode),
                    style = MaterialTheme.typography.bodySmall,
                )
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
                    label = { Text(stringResource(R.string.translation_editor_deeplx_url)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Text(
                    text = stringResource(R.string.translation_editor_deeplx_hint),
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
                            if (editor.hasStoredKey) {
                                stringResource(R.string.translation_editor_api_key_stored)
                            } else {
                                stringResource(R.string.translation_editor_api_key)
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (editor.hasStoredKey || editor.keyInput.isNotBlank()) {
                    Row {
                        TextButton(onClick = viewModel::toggleClearKey) {
                            Text(
                                if (editor.clearKey) {
                                    stringResource(R.string.translation_editor_undo_clear)
                                } else {
                                    stringResource(R.string.translation_editor_clear_key)
                                },
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.translation_editor_key_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (draft.type.supportsVisionOption) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.translation_editor_vision_support),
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
                        text = stringResource(R.string.translation_editor_advanced).trimEnd() +
                            (if (advancedExpanded) " ▲" else " ▼"),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                if (advancedExpanded) {
                    OutlinedTextField(
                        value = draft.systemPrompt,
                        onValueChange = { value -> viewModel.updateDraft { it.copy(systemPrompt = value) } },
                        label = { Text(stringResource(R.string.translation_editor_custom_prompt)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                    )
                    TextButton(
                        onClick = {
                            viewModel.updateDraft { it.copy(systemPrompt = defaultSystemPrompt) }
                        },
                    ) {
                        Text(stringResource(R.string.translation_editor_load_default_prompt))
                    }
                    Text(
                        text = stringResource(
                            R.string.translation_editor_temperature,
                            "%.2f".format(draft.temperature),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = draft.temperature,
                        onValueChange = { value -> viewModel.updateDraft { it.copy(temperature = value) } },
                        valueRange = 0f..1.5f,
                    )
                    Text(
                        text = stringResource(
                            R.string.translation_editor_top_p,
                            "%.2f".format(draft.topP),
                        ),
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
                        label = { Text(stringResource(R.string.translation_editor_max_tokens)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                    )
                    Text(
                        text = stringResource(
                            R.string.translation_editor_concurrent,
                            draft.maxConcurrentRequests,
                        ),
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
                SectionTitle(stringResource(R.string.translation_editor_mlkit_packages))
                Text(
                    text = stringResource(R.string.translation_editor_mlkit_hint),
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
                                    state.mlKitBusy == language.code -> {
                                        stringResource(R.string.translation_editor_processing)
                                    }
                                    downloaded -> stringResource(R.string.library_delete)
                                    else -> stringResource(R.string.settings_ai_download)
                                },
                            )
                        }
                    }
                }
            }

            SectionTitle(stringResource(R.string.translation_editor_validation))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::testConnection, enabled = !editor.isTesting) {
                    Text(
                        if (editor.isTesting) {
                            stringResource(R.string.translation_editor_testing)
                        } else {
                            stringResource(R.string.translation_editor_test_connection)
                        },
                    )
                }
                OutlinedButton(onClick = viewModel::runTestTranslation, enabled = !editor.isTesting) {
                    Text(stringResource(R.string.translation_editor_test_translation))
                }
            }
            editor.testResult?.let { result ->
                Text(
                    text = result,
                    color = if (result.startsWith(stringResource(R.string.extensions_error_2))) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            editor.testTranslation?.let { translation ->
                Text(
                    text = stringResource(R.string.translation_editor_sample_output, translation),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            editor.testDiagnostics?.let { diagnostics ->
                Text(
                    text = stringResource(R.string.translation_editor_webview_diagnostics, diagnostics),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = viewModel::openWebViewForCheck) {
                    Text(stringResource(R.string.translation_editor_open_webview))
                }
            }

            Button(
                onClick = { viewModel.save() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.library_save)) }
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
