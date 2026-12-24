package com.example.panelceviri.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.panelceviri.domain.reader.ReaderBackgroundMode
import com.example.panelceviri.domain.reader.ReaderReadingMode
import com.example.panelceviri.domain.reader.ReaderScreenOrientation
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderTapZone
import com.example.panelceviri.domain.reader.ReaderTransitionAnimation
import com.example.panelceviri.ui.components.ModernTabBar
import kotlin.math.roundToInt

/** Ayar düzenleme kapsamı. */
enum class ReaderSettingsScope { GLOBAL, SERIES }

/**
 * Ayar sayfası sekmeleri. İleride "Çeviri" sekmesi buraya yeni bir girdiyle eklenir;
 * kapsam/patch altyapısı değişmeden genişler.
 */
enum class ReaderSettingsTab(val label: String) {
    READING_MODE("Okuma modu"),
    GENERAL("Genel"),
    CUSTOM_FILTER("Özel filtre"),
    TRANSLATION("Çeviri"),
}

fun ReaderReadingMode.label(): String = when (this) {
    ReaderReadingMode.DEFAULT -> "Varsayılan"
    ReaderReadingMode.PAGED_LTR -> "Sayfalı LTR"
    ReaderReadingMode.PAGED_RTL -> "Sayfalı RTL"
    ReaderReadingMode.PAGED_VERTICAL -> "Sayfalı dikey"
    ReaderReadingMode.LONG_STRIP -> "Uzun şerit"
    ReaderReadingMode.SPACED_LONG_STRIP -> "Aralıklı uzun şerit"
}

fun ReaderScreenOrientation.label(): String = when (this) {
    ReaderScreenOrientation.DEFAULT -> "Varsayılan"
    ReaderScreenOrientation.FREE -> "Serbest"
    ReaderScreenOrientation.PORTRAIT -> "Portre"
    ReaderScreenOrientation.LANDSCAPE -> "Manzara"
    ReaderScreenOrientation.LOCKED_PORTRAIT -> "Kilitli portre"
    ReaderScreenOrientation.LOCKED_LANDSCAPE -> "Kilitli manzara"
    ReaderScreenOrientation.REVERSE_PORTRAIT -> "Ters portre"
}

fun ReaderBackgroundMode.label(): String = when (this) {
    ReaderBackgroundMode.AUTO -> "Otomatik"
    ReaderBackgroundMode.BLACK -> "Siyah"
    ReaderBackgroundMode.WHITE -> "Beyaz"
    ReaderBackgroundMode.GRAY -> "Gri"
}

fun ReaderTapZone.label(): String = when (this) {
    ReaderTapZone.OFF -> "Kapalı"
    ReaderTapZone.KINDLE -> "Kindle"
    ReaderTapZone.L -> "L"
    ReaderTapZone.EDGE -> "Kenar"
}

fun ReaderTransitionAnimation.label(): String = when (this) {
    ReaderTransitionAnimation.NONE -> "Yok"
    ReaderTransitionAnimation.FADE -> "Yumuşak"
    ReaderTransitionAnimation.SLIDE -> "Kaydırma"
}

private enum class ResetKind { NONE, SERIES, GLOBAL }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderSettingsSheet(
    values: ReaderSettings,
    scope: ReaderSettingsScope,
    onScopeChange: (ReaderSettingsScope) -> Unit,
    onPatch: (ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    showScopeToggle: Boolean = true,
    seriesAvailable: Boolean = true,
    onResetSeries: (() -> Unit)? = null,
    onResetGlobal: (() -> Unit)? = null,
    translationContent: (@Composable () -> Unit)? = null,
    performanceMode: String? = null,
    onPerformanceModeChange: ((String) -> Unit)? = null,
) {
    var selectedTab by remember { mutableStateOf(ReaderSettingsTab.READING_MODE) }
    var resetKind by remember { mutableStateOf(ResetKind.NONE) }
    val tabs = ReaderSettingsTab.entries.filter {
        it != ReaderSettingsTab.TRANSLATION || translationContent != null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Okuyucu ayarları",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Kapat")
                }
            }

            if (showScopeToggle) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = scope == ReaderSettingsScope.GLOBAL,
                        onClick = { onScopeChange(ReaderSettingsScope.GLOBAL) },
                        label = { Text("Genel") },
                    )
                    FilterChip(
                        selected = scope == ReaderSettingsScope.SERIES,
                        onClick = { onScopeChange(ReaderSettingsScope.SERIES) },
                        enabled = seriesAvailable,
                        label = { Text("Bu seri için") },
                    )
                }
                if (scope == ReaderSettingsScope.SERIES && onResetSeries != null) {
                    TextButton(onClick = { resetKind = ResetKind.SERIES }) {
                        Text("Seri ayarlarını sıfırla", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (scope == ReaderSettingsScope.GLOBAL && onResetGlobal != null) {
                TextButton(onClick = { resetKind = ResetKind.GLOBAL }) {
                    Text("Genel ayarları sıfırla")
                }
            }

            ModernTabBar(
                tabs = tabs.map { it.label },
                selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
                onSelect = { index -> selectedTab = tabs[index] },
                scrollable = true,
            )

            when (selectedTab) {
                ReaderSettingsTab.READING_MODE -> ReadingModeForm(values, onPatch)
                ReaderSettingsTab.GENERAL -> GeneralForm(values, onPatch)
                ReaderSettingsTab.CUSTOM_FILTER -> CustomFilterForm(values, onPatch)
                ReaderSettingsTab.TRANSLATION -> translationContent?.invoke()
            }

            // Hizli erisim: okuma ekranindan cikmadan performans/pil modu.
            if (performanceMode != null && onPerformanceModeChange != null) {
                Text(
                    text = "Performans / Pil modu",
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modes = listOf(
                        "BALANCED" to "Dengeli",
                        "BATTERY_SAVER" to "Pil Tasarrufu",
                        "MAX_QUALITY" to "Maks. Kalite",
                    )
                    modes.forEach { (value, label) ->
                        FilterChip(
                            selected = performanceMode == value,
                            onClick = { onPerformanceModeChange(value) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
    }

    if (resetKind != ResetKind.NONE) {
        val isSeries = resetKind == ResetKind.SERIES
        AlertDialog(
            onDismissRequest = { resetKind = ResetKind.NONE },
            title = { Text(if (isSeries) "Seri ayarlarını sıfırla" else "Genel ayarları sıfırla") },
            text = {
                Text(
                    if (isSeries) {
                        "Bu seriye özel tüm geçersiz kılmalar silinir; genel ayarlar geri gelir."
                    } else {
                        "Tüm genel okuyucu ayarları varsayılanlara döner."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        resetKind = ResetKind.NONE
                        if (isSeries) onResetSeries?.invoke() else onResetGlobal?.invoke()
                    },
                ) {
                    Text("Sıfırla", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { resetKind = ResetKind.NONE }) { Text("İptal") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingModeForm(values: ReaderSettings, onPatch: (ReaderSettings) -> Unit) {
    SectionTitle("Okuma modu")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderReadingMode.entries.forEach { mode ->
            FilterChip(
                selected = values.readingMode == mode,
                onClick = { onPatch(values.copy(readingMode = mode)) },
                label = { Text(mode.label()) },
            )
        }
    }

    SliderRow(
        label = "En az genişlik",
        valueText = "%${values.minWidthPercent}",
        value = values.minWidthPercent.toFloat(),
        valueRange = 50f..100f,
        onValueChange = { onPatch(values.copy(minWidthPercent = it.roundToInt())) },
    )

    SwitchRow(
        label = "Uzaklaştırmayı kapat",
        subtitle = "Yakınlaştırma 1x'e kilitlenir",
        checked = values.disableZoom,
        onCheckedChange = { onPatch(values.copy(disableZoom = it)) },
    )
    SwitchRow(
        label = "Çift dokunmayı kapat",
        checked = values.disableDoubleTapZoom,
        onCheckedChange = { onPatch(values.copy(disableDoubleTapZoom = it)) },
    )

    HorizontalDivider()
    SectionTitle("Ekran yönü")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderScreenOrientation.entries.forEach { orientation ->
            FilterChip(
                selected = values.screenOrientation == orientation,
                onClick = { onPatch(values.copy(screenOrientation = orientation)) },
                label = { Text(orientation.label()) },
            )
        }
    }

    HorizontalDivider()
    SwitchRow(
        label = "Kenarları kırp",
        subtitle = "Yalnızca görüntü katmanında uygulanır; dosya değişmez",
        checked = values.cropBorders,
        onCheckedChange = { onPatch(values.copy(cropBorders = it)) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneralForm(values: ReaderSettings, onPatch: (ReaderSettings) -> Unit) {
    SectionTitle("Arka plan")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderBackgroundMode.entries.forEach { mode ->
            FilterChip(
                selected = values.backgroundMode == mode,
                onClick = { onPatch(values.copy(backgroundMode = mode)) },
                label = { Text(mode.label()) },
            )
        }
    }

    SwitchRow(
        label = "Ekranı açık tut",
        checked = values.keepScreenOn,
        onCheckedChange = { onPatch(values.copy(keepScreenOn = it)) },
    )
    SwitchRow(
        label = "Tam ekran",
        checked = values.fullscreen,
        onCheckedChange = { onPatch(values.copy(fullscreen = it)) },
    )
    SwitchRow(
        label = "Sayfa numarası göstergesi",
        checked = values.showPageNumber,
        onCheckedChange = { onPatch(values.copy(showPageNumber = it)) },
    )

    HorizontalDivider()
    SectionTitle("Dokunma bölgeleri")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderTapZone.entries.forEach { zone ->
            FilterChip(
                selected = values.tapZone == zone,
                onClick = { onPatch(values.copy(tapZone = zone)) },
                label = { Text(zone.label()) },
            )
        }
    }
    SwitchRow(
        label = "Dokunma bölgelerini tersine çevir",
        subtitle = "İleri/geri yönleri takas eder",
        checked = values.invertTapZones,
        enabled = values.tapZone != ReaderTapZone.OFF,
        onCheckedChange = { onPatch(values.copy(invertTapZones = it)) },
    )
    SwitchRow(
        label = "Ses tuşlarıyla sayfa geçişi",
        subtitle = "Yalnızca okuyucu açıkken çalışır",
        checked = values.volumeKeysNavigate,
        onCheckedChange = { onPatch(values.copy(volumeKeysNavigate = it)) },
    )

    HorizontalDivider()
    SectionTitle("Geçiş")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderTransitionAnimation.entries.forEach { animation ->
            FilterChip(
                selected = values.transitionAnimation == animation,
                onClick = { onPatch(values.copy(transitionAnimation = animation)) },
                label = { Text(animation.label()) },
            )
        }
    }
    SwitchRow(
        label = "Bölüm geçişinde uyar",
        subtitle = "Dokunma/ses ile bölüm değiştirirken sor",
        checked = values.warnOnChapterTransition,
        onCheckedChange = { onPatch(values.copy(warnOnChapterTransition = it)) },
    )
}

@Composable
private fun CustomFilterForm(values: ReaderSettings, onPatch: (ReaderSettings) -> Unit) {
    Text(
        text = "Filtreler yalnızca görüntü katmanına uygulanır; orijinal dosya değişmez.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    SliderRow(
        label = "Parlaklık",
        valueText = "${(values.brightness * 100).roundToInt()}",
        value = values.brightness * 100f,
        valueRange = -100f..100f,
        onValueChange = { onPatch(values.copy(brightness = it / 100f)) },
    )
    SwitchRow(
        label = "Gri tonlama",
        checked = values.grayscale,
        onCheckedChange = { onPatch(values.copy(grayscale = it)) },
    )
    SwitchRow(
        label = "Ters çevir",
        checked = values.invertColors,
        onCheckedChange = { onPatch(values.copy(invertColors = it)) },
    )

    HorizontalDivider()
    SectionTitle("Renk bindirme")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .background(
                Color(
                    red = values.overlayRed.coerceIn(0f, 1f),
                    green = values.overlayGreen.coerceIn(0f, 1f),
                    blue = values.overlayBlue.coerceIn(0f, 1f),
                    alpha = values.overlayAlpha.coerceIn(0f, 1f),
                ),
            ),
    )
    SliderRow(
        label = "Kırmızı",
        valueText = "${(values.overlayRed * 100).roundToInt()}",
        value = values.overlayRed * 100f,
        valueRange = 0f..100f,
        onValueChange = { onPatch(values.copy(overlayRed = it / 100f)) },
    )
    SliderRow(
        label = "Yeşil",
        valueText = "${(values.overlayGreen * 100).roundToInt()}",
        value = values.overlayGreen * 100f,
        valueRange = 0f..100f,
        onValueChange = { onPatch(values.copy(overlayGreen = it / 100f)) },
    )
    SliderRow(
        label = "Mavi",
        valueText = "${(values.overlayBlue * 100).roundToInt()}",
        value = values.overlayBlue * 100f,
        valueRange = 0f..100f,
        onValueChange = { onPatch(values.copy(overlayBlue = it / 100f)) },
    )
    SliderRow(
        label = "Alfa",
        valueText = "${(values.overlayAlpha * 100).roundToInt()}",
        value = values.overlayAlpha * 100f,
        valueRange = 0f..100f,
        onValueChange = { onPatch(values.copy(overlayAlpha = it / 100f)) },
    )

    TextButton(
        onClick = {
            onPatch(
                values.copy(
                    brightness = 0f,
                    grayscale = false,
                    invertColors = false,
                    overlayRed = 0f,
                    overlayGreen = 0f,
                    overlayBlue = 0f,
                    overlayAlpha = 0f,
                ),
            )
        },
    ) { Text("Özel filtreyi sıfırla") }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(text = valueText, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange)
    }
}
