package com.example.panelceviri.ui.translation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import com.example.panelceviri.domain.translation.TranslationFont
import com.example.panelceviri.domain.translation.TranslationLanguages
import com.example.panelceviri.domain.translation.TranslationMode
import com.example.panelceviri.domain.translation.TranslationSettings
import kotlin.math.roundToInt

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

@Composable
fun LabeledSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
fun LanguagePicker(
    label: String,
    selectedCode: String,
    options: List<Pair<String, String>>,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(text = label, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { expanded = true }) {
            Text(TranslationLanguages.label(selectedCode))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (code, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        expanded = false
                        onSelected(code)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TranslationPreferencesSection(
    settings: TranslationSettings,
    onUpdate: (TranslationSettings) -> Unit,
    showSeriesNote: Boolean = false,
    visionSupported: Boolean? = null,
) {
    var showConsent by remember { mutableStateOf(false) }
    val imageModesEnabled = settings.imageSendingEnabled && settings.imageSendingConsent

    SectionTitle("Çeviri tercihleri")

    Text("Çeviri modu", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TranslationMode.entries.forEach { mode ->
            val requiresImage = mode != TranslationMode.TEXT_ONLY
            FilterChip(
                selected = settings.mode == mode,
                onClick = { onUpdate(settings.copy(mode = mode)) },
                enabled = !requiresImage || (imageModesEnabled && visionSupported != false),
                label = { Text(mode.label) },
            )
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LanguagePicker(
            label = "Kaynak dil",
            selectedCode = settings.sourceLanguage,
            options = TranslationLanguages.sourceOptions.map { it.code to it.label },
            onSelected = { onUpdate(settings.copy(sourceLanguage = it)) },
        )
        LanguagePicker(
            label = "Hedef dil",
            selectedCode = settings.targetLanguage,
            options = TranslationLanguages.targetOptions.map { it.code to it.label },
            onSelected = { onUpdate(settings.copy(targetLanguage = it)) },
        )
    }

    LabeledSwitch(
        label = "Ses efektlerini (SFX) çevir",
        subtitle = "Kapalıyken SFX baloncukları hiçbir motora gönderilmez.",
        checked = settings.translateSfx,
        onCheckedChange = { onUpdate(settings.copy(translateSfx = it)) },
    )
    if (settings.translateSfx) {
        LabeledSwitch(
            label = "SFX'i sil ve yerine yaz (deneysel)",
            checked = settings.replaceSfx,
            onCheckedChange = { onUpdate(settings.copy(replaceSfx = it)) },
        )
    }

    LabeledSwitch(
        label = "Başarısız sayfaları bölüm sonunda tekrar dene",
        subtitle = "Yalnızca geçici hatalar (503/429/zaman aşımı/ağ) en fazla 2 ek tur denenir.",
        checked = settings.autoRetryFailedPagesAtEnd,
        onCheckedChange = { onUpdate(settings.copy(autoRetryFailedPagesAtEnd = it)) },
    )

    LabeledSwitch(
        label = "Görsel gönderimi (deneysel)",
        subtitle = "Yalnızca kırpılmış baloncuk gönderilir; tam sayfa asla. Varsayılan kapalı.",
        checked = settings.imageSendingEnabled && settings.imageSendingConsent,
        onCheckedChange = { enabled ->
            if (enabled) {
                if (settings.imageSendingConsent) {
                    onUpdate(settings.copy(imageSendingEnabled = true))
                } else {
                    showConsent = true
                }
            } else {
                onUpdate(settings.copy(imageSendingEnabled = false))
            }
        },
    )

    if (visionSupported == false && settings.imageSendingEnabled) {
        Text(
            text = "Seçili motor görsel desteklemiyor; görsel gönderilmez. Metin modu kullanılır.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    Text("Çeviri yazı tipi", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TranslationFont.entries.forEach { font ->
            FilterChip(
                selected = settings.overlayFont == font,
                onClick = { onUpdate(settings.copy(overlayFont = font)) },
                label = { Text(font.label) },
            )
        }
    }
    Text(
        "Minimum yazı boyutu: ${(settings.overlayMinFontSize * 10).roundToInt() / 10f} sp",
        style = MaterialTheme.typography.bodySmall,
    )
    Slider(
        value = settings.overlayMinFontSize,
        onValueChange = {
            onUpdate(settings.copy(overlayMinFontSize = it.coerceAtMost(settings.overlayMaxFontSize)))
        },
        valueRange = 4f..settings.overlayMaxFontSize,
    )
    Text(
        "Maksimum yazı boyutu: ${(settings.overlayMaxFontSize * 10).roundToInt() / 10f} sp",
        style = MaterialTheme.typography.bodySmall,
    )
    Slider(
        value = settings.overlayMaxFontSize,
        onValueChange = {
            onUpdate(settings.copy(overlayMaxFontSize = it.coerceAtLeast(settings.overlayMinFontSize)))
        },
        valueRange = settings.overlayMinFontSize..32f,
    )

    if (showSeriesNote) {
        Text(
            text = "Bu tercihler geneldir. Karakter sözlüğü seriye özeldir.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showConsent) {
        AlertDialog(
            onDismissRequest = { showConsent = false },
            title = { Text("Görsel gönderimi izni") },
            text = {
                Text(
                    "Görsel modu açıldığında yalnızca kırpılmış baloncuk görseli " +
                        "(en uzun kenar en fazla 768 px, JPEG %80) seçili motora gönderilir. " +
                        "Tam sayfa veya tam ekran görseli hiçbir koşulda gönderilmez. " +
                        "Bu özellik varsayılan olarak kapalıdır ve yalnızca sizin onayınızla çalışır.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    showConsent = false
                    onUpdate(
                        settings.copy(
                            imageSendingEnabled = true,
                            imageSendingConsent = true,
                        ),
                    )
                }) { Text("Onaylıyorum") }
            },
            dismissButton = {
                TextButton(onClick = { showConsent = false }) { Text("Vazgeç") }
            },
        )
    }
}
