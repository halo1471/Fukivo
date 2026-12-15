package com.example.panelceviri.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import androidx.compose.material3.CircularProgressIndicator
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import com.example.panelceviri.domain.translation.EngineProfileSummary
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.ui.translation.SectionTitle
import com.example.panelceviri.ui.translation.TranslationPreferencesSection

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
    onOpenBubbleEditor: (() -> Unit)? = null,
    onOpenPageBoundary: (() -> Unit)? = null,
    analysisInProgress: Boolean = false,
    analysisDetectorName: String? = null,
    analysisDiagnostic: String? = null,
    analysisDurationMs: Long? = null,
    analysisBubbleCount: Int = 0,
    analysisError: String? = null,
    renderLayerMode: com.example.panelceviri.domain.render.RenderLayerMode =
        com.example.panelceviri.domain.render.RenderLayerMode.ORIGINAL,
    onRenderLayerModeChange: (com.example.panelceviri.domain.render.RenderLayerMode) -> Unit = {},
    onLiveAutoTranslateChange: (Boolean) -> Unit = {},
    /** Aşama 13.1: algılama modu seçimi (Ayarlar ile aynı store). */
    detectionPipelineMode: DetectionPipelineMode = DetectionPipelineMode.ASCON_MLKIT,
    detectionModeInstallable: Map<DetectionPipelineMode, Boolean> = emptyMap(),
    includeTextFree: Boolean = false,
    onDetectionPipelineModeChange: (DetectionPipelineMode) -> Unit = {},
    onIncludeTextFreeChange: (Boolean) -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onOpenBubbleEditor != null || onOpenPageBoundary != null) {
            SectionTitle("Baloncuk düzenleyici")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onOpenBubbleEditor != null) {
                    Button(
                        onClick = onOpenBubbleEditor,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Tam ekran düzenleyici")
                    }
                }
                if (onOpenPageBoundary != null) {
                    OutlinedButton(
                        onClick = onOpenPageBoundary,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Sayfa sınırı")
                    }
                }
            }
        }

        SectionTitle("Katman")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = renderLayerMode == com.example.panelceviri.domain.render.RenderLayerMode.ORIGINAL,
                onClick = {
                    onRenderLayerModeChange(com.example.panelceviri.domain.render.RenderLayerMode.ORIGINAL)
                },
                label = { Text("Orijinal") },
            )
            FilterChip(
                selected = renderLayerMode == com.example.panelceviri.domain.render.RenderLayerMode.CLEANED,
                onClick = {
                    onRenderLayerModeChange(com.example.panelceviri.domain.render.RenderLayerMode.CLEANED)
                },
                label = { Text("Temizlenmiş") },
            )
            FilterChip(
                selected = renderLayerMode == com.example.panelceviri.domain.render.RenderLayerMode.RENDERED,
                onClick = {
                    onRenderLayerModeChange(com.example.panelceviri.domain.render.RenderLayerMode.RENDERED)
                },
                label = { Text("Yerleştirilmiş") },
            )
        }
        Text(
            text = "Sayfaya basılı tutunca anlık orijinal görünür.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionTitle("Algılama")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DetectionPipelineMode.entries.forEach { mode ->
                val installable = detectionModeInstallable[mode] ?: false
                val blocked = mode.needsAnyModel && !installable
                FilterChip(
                    selected = detectionPipelineMode == mode,
                    enabled = !blocked,
                    onClick = { onDetectionPipelineModeChange(mode) },
                    label = { Text(mode.displayName + if (blocked) " ⬇" else "") },
                )
            }
        }
        Text(
            text = when {
                detectionPipelineMode.requiresPaddle -> "Paddle det/rec kullanılır; modeller eksikse yedeğe düşülür. Eksik indirme: Ayarlar > Çeviri > Algılama."
                detectionPipelineMode.requiresLegacyOnnxAsset && (detectionModeInstallable[detectionPipelineMode] != true) ->
                    "APK içinde eski ONNX modeli yok; ML Kit yedeği çalışır."
                else -> "Modeller Ayarlar > Çeviri > Algılama bölümünden indirilir."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Anlatım ve baloncuk dışı yazıları da algıla (text_free)",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
            )
            Switch(checked = includeTextFree, onCheckedChange = onIncludeTextFreeChange)
        }

        SectionTitle("Canlı çeviri")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Canlı otomatik çeviri", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Sayfa görünür olduğunda otomatik çevrilir (yalnızca indirilmiş " +
                        "bölümlerde). Varsayılan olarak kapalıdır.",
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
            SectionTitle("Baloncuk analizi (debug)")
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
                    Text("Analiz ediliyor...")
                } else {
                    Text("Bu sayfayı analiz et (debug)")
                }
            }
            if (analysisDetectorName != null || analysisDurationMs != null) {
                Text(
                    text = "Dedektör: ${analysisDetectorName ?: "—"} · " +
                        "Süre: ${analysisDurationMs ?: 0} ms · $analysisBubbleCount baloncuk",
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

        SectionTitle("Aktif çeviri motoru")
        if (profiles.isEmpty()) {
            Text(
                text = "Henüz çeviri motoru yok. Ayarlar > Çeviri Motorları bölümünden ekleyin.",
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
                    text = "Aktif motor devre dışı. Ayarlar'dan bir motoru etkinleştirin.",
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
        )

        SectionTitle("Karakter sözlüğü (bu seri)")
        if (!seriesAvailable) {
            Text(
                text = "Bu bölümde seri bilgisi yok; sözlük kullanılamıyor.",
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
                    label = { Text("Kaynak terim") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("Çeviri") },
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
            ) { Text("Terim ekle") }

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
                    TextButton(onClick = { onRemoveGlossary(key) }) { Text("Sil") }
                }
            }
        }
    }
}
