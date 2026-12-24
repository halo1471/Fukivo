package com.example.panelceviri.ui.translation

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.TextView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.panelceviri.domain.translation.TranslationFont
import com.example.panelceviri.ml.typeset.AndroidTypesetter
import com.example.panelceviri.domain.translation.TranslationLanguages
import com.example.panelceviri.domain.translation.TranslationMode
import com.example.panelceviri.domain.translation.TranslationSettings
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    LabeledSwitch(
        label = "Baloncuk dışı yazıları (text_free) çevir",
        subtitle = "Kapalıyken baloncuk bölgesi doğrulanmamış serbest yazılar çevrilmez/temizlenmez.",
        checked = settings.translateFreeText,
        onCheckedChange = { onUpdate(settings.copy(translateFreeText = it)) },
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
    val activeFont = settings.overlayFont
    val activeFontName = when {
        activeFont == TranslationFont.CUSTOM -> settings.customFontName ?: "Özel Font"
        else -> activeFont.label
    }
    var showFontSheet by remember { mutableStateOf(false) }
    Surface(
        onClick = { showFontSheet = true },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = activeFontName,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Değiştir ›",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            FontPreviewText(
                font = activeFont,
                customFontPath = settings.customFontPath.takeIf { activeFont == TranslationFont.CUSTOM },
            )
        }
    }
    if (showFontSheet) {
        FontPickerSheet(
            settings = settings,
            onUpdate = onUpdate,
            onDismiss = { showFontSheet = false },
        )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FontPickerSheet(
    settings: TranslationSettings,
    onUpdate: (TranslationSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var errorText by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) { copyCustomFont(context, uri) }
            result.fold(
                onSuccess = { loaded ->
                    errorText = null
                    onUpdate(
                        settings.copy(
                            customFontPath = loaded.path,
                            customFontName = loaded.displayName,
                            overlayFont = TranslationFont.CUSTOM,
                        ),
                    )
                },
                onFailure = {
                    errorText = "Font y\u00fcklenemedi: .ttf veya .otf dosyas\u0131 se\u00e7in."
                },
            )
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("\u00c7eviri Yaz\u0131 Tipi", style = MaterialTheme.typography.titleMedium)
            errorText?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (!settings.customFontPath.isNullOrBlank()) {
                CustomFontRow(
                    settings = settings,
                    selected = settings.overlayFont == TranslationFont.CUSTOM,
                    onSelect = { onUpdate(settings.copy(overlayFont = TranslationFont.CUSTOM)) },
                    onReplace = { launcher.launch(arrayOf("*/*")) },
                    onRemove = {
                        val path = settings.customFontPath
                        scope.launch(Dispatchers.IO) { path?.let { runCatching { File(it).delete() } } }
                        onUpdate(
                            settings.copy(
                                customFontPath = null,
                                customFontName = null,
                                overlayFont = if (settings.overlayFont == TranslationFont.CUSTOM) {
                                    TranslationFont.PATRICK_HAND
                                } else {
                                    settings.overlayFont
                                },
                            ),
                        )
                    },
                )
            }

            val builtIns = TranslationFont.entries.filter { it != TranslationFont.CUSTOM }
            builtIns.chunked(2).forEach { rowFonts ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowFonts.forEach { font ->
                        FontChoiceCard(
                            font = font,
                            label = font.label,
                            selected = settings.overlayFont == font,
                            customFontPath = null,
                            modifier = Modifier.weight(1f),
                            onClick = { onUpdate(settings.copy(overlayFont = font)) },
                        )
                    }
                    if (rowFonts.size == 1) {
                        androidx.compose.foundation.layout.Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            OutlinedButton(
                onClick = { launcher.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("\u00d6zel Font Y\u00fckle (.ttf/.otf)") }
        }
    }
}

@Composable
private fun CustomFontRow(
    settings: TranslationSettings,
    selected: Boolean,
    onSelect: () -> Unit,
    onReplace: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val label = settings.customFontName ?: settings.customFontPath?.substringAfterLast('/') ?: "\u00d6zel Font"
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Se\u00e7ili",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                FontPreviewText(font = TranslationFont.CUSTOM, customFontPath = settings.customFontPath)
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "\u00d6zel font se\u00e7enekleri",
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Fontu de\u011fi\u015ftir") },
                        onClick = {
                            menuOpen = false
                            onReplace()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Kald\u0131r", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuOpen = false
                            onRemove()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FontChoiceCard(
    font: TranslationFont,
    label: String,
    selected: Boolean,
    customFontPath: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Se\u00e7ili",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            FontPreviewText(font = font, customFontPath = customFontPath)
        }
    }
}

/** Font se\u00e7ene\u011fini kendi ger\u00e7ek Android Typeface'i ile k\u0131sa T\u00fcrk\u00e7e \u00f6rnekle \u00f6nizler. */
@Composable
private fun FontPreviewText(font: TranslationFont, customFontPath: String? = null) {
    val context = LocalContext.current
    val typeface = remember(font, customFontPath) { previewTypeface(context, font, customFontPath) }
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    AndroidView(
        factory = { ctx ->
            TextView(ctx).apply {
                textSize = 18f
                includeFontPadding = false
            }
        },
        update = { view ->
            view.text = "\u015eey\u2026 \u011e/\u0130/\u0131 haz\u0131r!"
            view.setTextColor(textColor)
            view.typeface = typeface
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun previewTypeface(
    context: android.content.Context,
    font: TranslationFont,
    customFontPath: String?,
): android.graphics.Typeface {
    val boldSans = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    if (font == TranslationFont.CUSTOM) {
        val path = customFontPath?.trim()?.takeIf { it.isNotEmpty() } ?: return boldSans
        return runCatching { android.graphics.Typeface.createFromFile(File(path)) }.getOrNull() ?: boldSans
    }
    val assetPath = AndroidTypesetter.assetPathFor(font)
    if (assetPath != null) {
        return runCatching {
            android.graphics.Typeface.createFromAsset(context.assets, assetPath)
        }.getOrNull() ?: boldSans
    }
    return when (font) {
        TranslationFont.SERIF -> android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
        TranslationFont.MONOSPACE -> android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
        else -> boldSans
    }
}

private data class LoadedCustomFont(val path: String, val displayName: String)

/** SAF belgesini uygulama i\u00e7i fonts klas\u00f6r\u00fcne kopyalar; uzant\u0131 do\u011frulan\u0131r. */
private fun copyCustomFont(context: android.content.Context, uri: Uri): Result<LoadedCustomFont> = runCatching {
    var displayName = ""
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (nameIndex >= 0 && cursor.moveToFirst()) {
            displayName = cursor.getString(nameIndex).orEmpty()
        }
    }
    val extension = displayName.substringAfterLast('.', "").lowercase()
    require(extension == "ttf" || extension == "otf") { "Ge\u00e7ersiz font uzant\u0131s\u0131: $displayName" }
    val dir = File(context.filesDir, "fonts").apply { mkdirs() }
    val target = File(dir, "custom_font.$extension")
    val input = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Dosya a\u00e7\u0131lamad\u0131")
    input.use { stream ->
        target.outputStream().use { out -> stream.copyTo(out) }
    }
    val shownName = displayName.substringBeforeLast('.').trim().ifBlank { "\u00d6zel Font" }
    LoadedCustomFont(path = target.absolutePath, displayName = shownName)
}
