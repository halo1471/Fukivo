package com.fukivo.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fukivo.app.R
import com.fukivo.app.domain.analysis.BubbleType
import com.fukivo.app.domain.analysis.DetectedBubble
import com.fukivo.app.domain.render.CleanMethod

/**
 * Okuyucu üzerindeki baloncuk çeviri sheet'i (10-c).
 *
 * Metin elle düzenlendiğinde kayıt `isTranslationManual = true` işaretlenir ve
 * otomatik çeviri bu kaydı bir daha ezmez. stringResource(R.string.bubble_edit_retranslate) kullanıcının açık
 * isteğidir; geçici motor profiliyle tek baloncuk çevrilir.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BubbleTranslationEditSheet(
    bubble: DetectedBubble,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSaveText: (String) -> Unit,
    onRetranslate: (shorten: Boolean) -> Unit,
    onSavePipeline: (
        fontSizeSp: Float?,
        cleanMethod: CleanMethod?,
        type: BubbleType?,
        translateOverride: String?,
    ) -> Unit,
    onClearTranslation: () -> Unit,
    onAddGlossary: (source: String, target: String) -> Unit,
    onAddGlossaryAndRetranslate: (source: String, target: String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        var translatedText by remember(bubble.id) { mutableStateOf(bubble.translatedText.orEmpty()) }
        var overrideText by remember(bubble.id) { mutableStateOf(bubble.translateOverride.orEmpty()) }
        var fontSizeText by remember(bubble.id) {
            mutableStateOf(bubble.manualFontSizeSp?.let { "%.1f".format(it) }.orEmpty())
        }
        var cleanMethod by remember(bubble.id) { mutableStateOf(bubble.manualCleanMethod) }
        var type by remember(bubble.id) { mutableStateOf(bubble.manualType) }
        var showGlossaryForm by remember(bubble.id) { mutableStateOf(false) }
        var glossarySource by remember(bubble.id) { mutableStateOf("") }
        var glossaryTarget by remember(bubble.id) { mutableStateOf("") }
        var glossaryError by remember(bubble.id) { mutableStateOf<String?>(null) }
        var glossaryNotice by remember(bubble.id) { mutableStateOf<String?>(null) }
        val sourceSuggestion = (bubble.ocrText ?: "").trim().take(60)
        val glossaryRequiredError = stringResource(R.string.bubble_edit_source_term_and_target_term_are_required)
        val glossaryAddedFormat = stringResource(R.string.bubble_edit_glossary_added)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.bubble_edit_bubble_translation),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = (bubble.ocrText ?: stringResource(R.string.bubble_edit_no_source_text)).take(160),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = translatedText,
                onValueChange = { translatedText = it },
                label = { Text(stringResource(R.string.bubble_edit_translation_text)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSaveText(translatedText) },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.bubble_edit_save_text)) }
                OutlinedButton(
                    onClick = onClearTranslation,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.bubble_edit_clear)) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onRetranslate(false) },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(16.dp))
                    }
                    Text(stringResource(R.string.bubble_edit_retranslate))
                }
                OutlinedButton(
                    onClick = { onRetranslate(true) },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.bubble_edit_translate_shorter)) }
            }

            FilledTonalButton(
                onClick = {
                    showGlossaryForm = !showGlossaryForm
                    glossaryError = null
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.bubble_edit_add_term_to_glossary)) }

            if (showGlossaryForm) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.bubble_edit_add_to_series_glossary),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        OutlinedTextField(
                            value = glossarySource,
                            onValueChange = {
                                glossarySource = it
                                glossaryError = null
                            },
                            label = { Text(stringResource(R.string.bubble_edit_source_term)) },
                            placeholder = {
                                if (sourceSuggestion.isNotBlank()) Text(sourceSuggestion.take(24))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = glossaryTarget,
                            onValueChange = {
                                glossaryTarget = it
                                glossaryError = null
                            },
                            label = { Text(stringResource(R.string.bubble_edit_target_term)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        glossaryError?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        glossaryNotice?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Button(
                            onClick = {
                                val source = glossarySource.trim()
                                val target = glossaryTarget.trim()
                                if (source.isEmpty() || target.isEmpty()) {
                                    glossaryError = glossaryRequiredError
                                } else {
                                    onAddGlossaryAndRetranslate(source, target)
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.bubble_edit_save_and_retranslate)) }
                        OutlinedButton(
                            onClick = {
                                val source = glossarySource.trim()
                                val target = glossaryTarget.trim()
                                if (source.isEmpty() || target.isEmpty()) {
                                    glossaryError = glossaryRequiredError
                                } else {
                                    onAddGlossary(source, target)
                                    glossaryNotice = glossaryAddedFormat.format(source, target)
                                    glossarySource = ""
                                    glossaryTarget = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.bubble_edit_save_only)) }
                    }
                }
            }

            Text(stringResource(R.string.bubble_edit_source_text_optional), style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                value = overrideText,
                onValueChange = { overrideText = it },
                label = { Text(stringResource(R.string.bubble_edit_text_to_send_to_translation)) },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = fontSizeText,
                    onValueChange = { fontSizeText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text(stringResource(R.string.bubble_edit_font_size_sp)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { fontSizeText = "" }) { Text(stringResource(R.string.bubble_edit_auto)) }
            }

            Text(stringResource(R.string.bubble_edit_inpainting_method), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = cleanMethod == null,
                    onClick = { cleanMethod = null },
                    label = { Text(stringResource(R.string.bubble_edit_auto)) },
                )
                FilterChip(
                    selected = cleanMethod == CleanMethod.SOLID,
                    onClick = { cleanMethod = CleanMethod.SOLID },
                    label = { Text(stringResource(R.string.bubble_edit_solid_fill)) },
                )
                FilterChip(
                    selected = cleanMethod == CleanMethod.TELEA,
                    onClick = { cleanMethod = CleanMethod.TELEA },
                    label = { Text("TELEA") },
                )
            }

            Text(stringResource(R.string.bubble_edit_bubble_type), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = type == null,
                    onClick = { type = null },
                    label = { Text(stringResource(R.string.bubble_edit_auto)) },
                )
                BubbleType.entries.forEach { entry ->
                    FilterChip(
                        selected = type == entry,
                        onClick = { type = entry },
                        label = { Text(entry.label()) },
                    )
                }
            }

            Button(
                onClick = {
                    outSave(
                        fontSizeText = fontSizeText,
                        cleanMethod = cleanMethod,
                        type = type,
                        overrideText = overrideText,
                        onSavePipeline = onSavePipeline,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.bubble_edit_apply_settings)) }
        }
    }
}

private fun outSave(
    fontSizeText: String,
    cleanMethod: CleanMethod?,
    type: BubbleType?,
    overrideText: String,
    onSavePipeline: (Float?, CleanMethod?, BubbleType?, String?) -> Unit,
) {
    val size = fontSizeText.trim().toFloatOrNull()?.takeIf { it > 0f }
    onSavePipeline(size, cleanMethod, type, overrideText.trim().ifBlank { null })
}

@Composable
private fun BubbleType.label(): String = stringResource(
    when (this) {
        BubbleType.BUBBLE -> R.string.bubble_edit_bubble
        BubbleType.FREE_TEXT -> R.string.bubble_edit_free_text
        BubbleType.SFX -> R.string.bubble_edit_sfx
    },
)
