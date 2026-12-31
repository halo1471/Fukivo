package com.fukivo.app.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.material3.CircularProgressIndicator
import com.fukivo.app.R
import com.fukivo.app.domain.translation.EngineProfileSummary
import com.fukivo.app.domain.translation.TranslationSettings
import com.fukivo.app.ui.translation.SectionTitle
import com.fukivo.app.ui.translation.TranslationPreferencesSection

/** Okuyucu ayar sheet'indeki 4. "Ceviri" sekmesinin icerigi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderTranslationTabContent(
    settings: TranslationSettings,
    profiles: List<EngineProfileSummary>,
    glossary: Map<String, String>,
    seriesAvailable: Boolean,
    onUpdateSettings: (TranslationSettings) -> Unit,
    onActivateProfile: (String) -> Unit,
    onAddGlossary: (String, String) -> Unit,
    onRemoveGlossary: (String) -> Unit,
    onAnalyzeCurrentPage: (() -> Unit)? = null,
    onCancelAnalysis: (() -> Unit)? = null,
    onOpenBubbleEditor: (() -> Unit)? = null,
    onOpenPageBoundary: (() -> Unit)? = null,
    analysisInProgress: Boolean = false,
    analysisDetectorName: String? = null,
    analysisDiagnostic: String? = null,
    analysisDurationMs: Long? = null,
    analysisBubbleCount: Int = 0,
    analysisError: String? = null,
    renderLayerMode: com.fukivo.app.domain.render.RenderLayerMode =
        com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL,
    onRenderLayerModeChange: (com.fukivo.app.domain.render.RenderLayerMode) -> Unit = {},
    onLiveAutoTranslateChange: (Boolean) -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onOpenBubbleEditor != null || onOpenPageBoundary != null) {
            SectionTitle(stringResource(R.string.reader_tab_bubble_editor))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onOpenBubbleEditor != null) {
                    Button(
                        onClick = onOpenBubbleEditor,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.reader_tab_fullscreen_editor))
                    }
                }
                if (onOpenPageBoundary != null) {
                    OutlinedButton(
                        onClick = onOpenPageBoundary,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.reader_tab_page_boundary))
                    }
                }
            }
        }

        SectionTitle(stringResource(R.string.reader_tab_layer))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = renderLayerMode == com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL,
                onClick = {
                    onRenderLayerModeChange(com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL)
                },
                label = { Text(stringResource(R.string.reader_tab_original)) },
            )
            FilterChip(
                selected = renderLayerMode == com.fukivo.app.domain.render.RenderLayerMode.CLEANED,
                onClick = {
                    onRenderLayerModeChange(com.fukivo.app.domain.render.RenderLayerMode.CLEANED)
                },
                label = { Text(stringResource(R.string.reader_tab_cleaned)) },
            )
            FilterChip(
                selected = renderLayerMode == com.fukivo.app.domain.render.RenderLayerMode.RENDERED,
                onClick = {
                    onRenderLayerModeChange(com.fukivo.app.domain.render.RenderLayerMode.RENDERED)
                },
                label = { Text(stringResource(R.string.reader_tab_rendered)) },
            )
        }
        Text(
            text = stringResource(R.string.reader_tab_hold_on_the_page_to_preview_the_original_instant),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionTitle(stringResource(R.string.reader_tab_live_translation))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.reader_tab_live_auto_translation), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = stringResource(
                        R.string.reader_tab_translates_automatically_when_the_page_becomes_v,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.liveAutoTranslate,
                onCheckedChange = onLiveAutoTranslateChange,
            )
        }

        if (onAnalyzeCurrentPage != null) {
            SectionTitle(stringResource(R.string.reader_tab_bubble_analysis_debug))
            BubbleLegend()
            Button(
                onClick = onAnalyzeCurrentPage,
                enabled = !analysisInProgress,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (analysisInProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 8.dp).size(16.dp),
                    )
                    Text(stringResource(R.string.reader_tab_analyzing))
                } else {
                    Text(stringResource(R.string.reader_tab_analyze_this_page_debug))
                }
            }
            if (analysisInProgress && onCancelAnalysis != null) {
                TextButton(onClick = onCancelAnalysis) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.reader_tab_cancel),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(stringResource(R.string.reader_tab_cancel), modifier = Modifier.padding(start = 4.dp))
                }
            }
            if (analysisDetectorName != null || analysisDurationMs != null) {
                Text(
                    text = stringResource(
                        R.string.reader_tab_detector_line,
                        analysisDetectorName ?: "—",
                        analysisDurationMs ?: 0,
                        analysisBubbleCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            analysisDiagnostic?.takeIf { it.isNotBlank() }?.let { diagnostic ->
                Text(
                    text = diagnostic,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (diagnostic.startsWith("Hata:")) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            if (analysisError != null) {
                Text(
                    text = analysisError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        SectionTitle(stringResource(R.string.reader_tab_active_translation_engine))
        if (profiles.isEmpty()) {
            Text(
                text = stringResource(R.string.reader_tab_no_translation_engine_yet_add_one_from_settings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                profiles.forEach { profile ->
                    val selected = settings.activeProfileId == profile.id ||
                        (settings.activeProfileId.isNullOrBlank() &&
                            profile.id == profiles.firstOrNull()?.id)
                    FilterChip(
                        selected = selected,
                        onClick = { onActivateProfile(profile.id) },
                        enabled = profile.enabled,
                        label = { Text(profile.name) },
                    )
                }
            }
            if (profiles.none { it.enabled }) {
                Text(
                    text = stringResource(R.string.reader_tab_active_engine_is_disabled_enable_one_from_settin),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        TranslationPreferencesSection(
            settings = settings,
            onUpdate = onUpdateSettings,
            showSeriesNote = true,
            visionSupported = profiles.firstOrNull { it.id == settings.activeProfileId }?.supportsVision
                ?: profiles.firstOrNull { it.enabled }?.supportsVision,
            activeEngineType = (
                profiles.firstOrNull { it.id == settings.activeProfileId }
                    ?: profiles.firstOrNull { it.enabled }
                )?.type,
        )

        SectionTitle(stringResource(R.string.reader_tab_character_glossary_this_series))
        if (!seriesAvailable) {
            Text(
                text = stringResource(R.string.reader_tab_no_series_info_in_this_chapter_glossary_is_unava),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            var source by remember { mutableStateOf("") }
            var target by remember { mutableStateOf("") }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    label = { Text(stringResource(R.string.reader_tab_source_term)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text(stringResource(R.string.reader_tab_translation)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
            }
            Button(
                onClick = {
                    onAddGlossary(source, target)
                    source = ""
                    target = ""
                },
                enabled = source.isNotBlank() && target.isNotBlank(),
            ) { Text(stringResource(R.string.reader_tab_add_term)) }

            glossary.entries.sortedBy { it.key.lowercase() }.forEach { (key, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$key → $value",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                    )
                    TextButton(onClick = { onRemoveGlossary(key) }) { Text(stringResource(R.string.reader_tab_delete)) }
                }
            }
        }
    }
}
