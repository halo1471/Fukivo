package com.fukivo.app.ui.reader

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fukivo.app.R
import com.fukivo.app.domain.reader.ReaderBackgroundMode
import com.fukivo.app.domain.reader.ReaderReadingMode
import com.fukivo.app.domain.reader.ReaderScreenOrientation
import com.fukivo.app.domain.reader.ReaderSettings
import com.fukivo.app.domain.reader.ReaderTapZone
import com.fukivo.app.domain.reader.ReaderTransitionAnimation
import com.fukivo.app.ui.components.ModernTabBar
import kotlin.math.roundToInt

/** Ayar düzenleme kapsamı. */
enum class ReaderSettingsScope { GLOBAL, SERIES }

/**
 * Ayar sayfası sekmeleri. İleride "Çeviri" sekmesi buraya yeni bir girdiyle eklenir;
 * kapsam/patch altyapısı değişmeden genişler.
 */
enum class ReaderSettingsTab(val labelRes: Int) {
    READING_MODE(R.string.reader_settings_tab_reading_mode),
    GENERAL(R.string.reader_settings_tab_general),
    CUSTOM_FILTER(R.string.reader_settings_tab_custom_filter),
    TRANSLATION(R.string.reader_settings_tab_translation),
}

@Composable
fun ReaderReadingMode.label(): String = stringResource(
    when (this) {
        ReaderReadingMode.DEFAULT -> R.string.reader_reading_default
        ReaderReadingMode.PAGED_LTR -> R.string.reader_reading_paged_ltr
        ReaderReadingMode.PAGED_RTL -> R.string.reader_reading_paged_rtl
        ReaderReadingMode.PAGED_VERTICAL -> R.string.reader_reading_paged_vertical
        ReaderReadingMode.LONG_STRIP -> R.string.reader_reading_long_strip
        ReaderReadingMode.SPACED_LONG_STRIP -> R.string.reader_reading_spaced_long_strip
    },
)

@Composable
fun ReaderScreenOrientation.label(): String = stringResource(
    when (this) {
        ReaderScreenOrientation.DEFAULT -> R.string.reader_orientation_default
        ReaderScreenOrientation.FREE -> R.string.reader_orientation_free
        ReaderScreenOrientation.PORTRAIT -> R.string.reader_orientation_portrait
        ReaderScreenOrientation.LANDSCAPE -> R.string.reader_orientation_landscape
        ReaderScreenOrientation.LOCKED_PORTRAIT -> R.string.reader_orientation_locked_portrait
        ReaderScreenOrientation.LOCKED_LANDSCAPE -> R.string.reader_orientation_locked_landscape
        ReaderScreenOrientation.REVERSE_PORTRAIT -> R.string.reader_orientation_reverse_portrait
    },
)

@Composable
fun ReaderBackgroundMode.label(): String = stringResource(
    when (this) {
        ReaderBackgroundMode.AUTO -> R.string.reader_background_auto
        ReaderBackgroundMode.BLACK -> R.string.reader_background_black
        ReaderBackgroundMode.WHITE -> R.string.reader_background_white
        ReaderBackgroundMode.GRAY -> R.string.reader_background_gray
    },
)

@Composable
fun ReaderTapZone.label(): String = stringResource(
    when (this) {
        ReaderTapZone.OFF -> R.string.reader_tap_off
        ReaderTapZone.KINDLE -> R.string.reader_tap_kindle
        ReaderTapZone.L -> R.string.reader_tap_l
        ReaderTapZone.EDGE -> R.string.reader_tap_edge
    },
)

@Composable
fun ReaderTransitionAnimation.label(): String = stringResource(
    when (this) {
        ReaderTransitionAnimation.NONE -> R.string.reader_transition_none
        ReaderTransitionAnimation.FADE -> R.string.reader_transition_fade
        ReaderTransitionAnimation.SLIDE -> R.string.reader_transition_slide
    },
)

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
                    text = stringResource(R.string.reader_reader_settings),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.reader_close))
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
                        label = { Text(stringResource(R.string.reader_general)) },
                    )
                    FilterChip(
                        selected = scope == ReaderSettingsScope.SERIES,
                        onClick = { onScopeChange(ReaderSettingsScope.SERIES) },
                        enabled = seriesAvailable,
                        label = { Text(stringResource(R.string.reader_for_this_series)) },
                    )
                }
                if (scope == ReaderSettingsScope.SERIES && onResetSeries != null) {
                    TextButton(onClick = { resetKind = ResetKind.SERIES }) {
                        Text(stringResource(R.string.reader_reset_series_settings), color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (scope == ReaderSettingsScope.GLOBAL && onResetGlobal != null) {
                TextButton(onClick = { resetKind = ResetKind.GLOBAL }) {
                    Text(stringResource(R.string.reader_reset_global_settings))
                }
            }

            ModernTabBar(
                tabs = tabs.map { stringResource(it.labelRes) },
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
                    text = stringResource(R.string.reader_performance_battery_mode),
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modes = listOf(
                        "BALANCED" to stringResource(R.string.reader_balanced),
                        "BATTERY_SAVER" to stringResource(R.string.reader_battery_saver),
                        "MAX_QUALITY" to stringResource(R.string.reader_max_quality),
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
            title = { Text(if (isSeries) stringResource(R.string.reader_reset_series_settings) else stringResource(R.string.reader_reset_global_settings)) },
            text = {
                Text(
                    if (isSeries) {
                        stringResource(R.string.reader_all_overrides_for_this_series_are_deleted_global)
                    } else {
                        stringResource(R.string.reader_all_global_reader_settings_return_to_defaults)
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
                    Text(stringResource(R.string.reader_reset), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { resetKind = ResetKind.NONE }) { Text(stringResource(R.string.reader_cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingModeForm(values: ReaderSettings, onPatch: (ReaderSettings) -> Unit) {
    SectionTitle(stringResource(R.string.reader_reading_mode))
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
        label = stringResource(R.string.reader_minimum_width),
        valueText = "%${values.minWidthPercent}",
        value = values.minWidthPercent.toFloat(),
        valueRange = 50f..100f,
        onValueChange = { onPatch(values.copy(minWidthPercent = it.roundToInt())) },
    )

    SwitchRow(
        label = stringResource(R.string.reader_disable_zoom),
        subtitle = stringResource(R.string.reader_zoom_is_locked_to_1x),
        checked = values.disableZoom,
        onCheckedChange = { onPatch(values.copy(disableZoom = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_disable_double_tap_zoom),
        checked = values.disableDoubleTapZoom,
        onCheckedChange = { onPatch(values.copy(disableDoubleTapZoom = it)) },
    )

    HorizontalDivider()
    SectionTitle(stringResource(R.string.reader_screen_orientation))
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
        label = stringResource(R.string.reader_crop_borders),
        subtitle = stringResource(R.string.reader_applied_to_the_image_layer_only_the_file_is_not),
        checked = values.cropBorders,
        onCheckedChange = { onPatch(values.copy(cropBorders = it)) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneralForm(values: ReaderSettings, onPatch: (ReaderSettings) -> Unit) {
    SectionTitle(stringResource(R.string.reader_background))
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
        label = stringResource(R.string.reader_keep_screen_on),
        checked = values.keepScreenOn,
        onCheckedChange = { onPatch(values.copy(keepScreenOn = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_fullscreen),
        checked = values.fullscreen,
        onCheckedChange = { onPatch(values.copy(fullscreen = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_page_number_indicator),
        checked = values.showPageNumber,
        onCheckedChange = { onPatch(values.copy(showPageNumber = it)) },
    )

    HorizontalDivider()
    SectionTitle(stringResource(R.string.reader_tap_zones))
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
        label = stringResource(R.string.reader_invert_tap_zones),
        subtitle = stringResource(R.string.reader_swaps_forward_back_directions),
        checked = values.invertTapZones,
        enabled = values.tapZone != ReaderTapZone.OFF,
        onCheckedChange = { onPatch(values.copy(invertTapZones = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_volume_key_page_navigation),
        subtitle = stringResource(R.string.reader_works_only_while_the_reader_is_open),
        checked = values.volumeKeysNavigate,
        onCheckedChange = { onPatch(values.copy(volumeKeysNavigate = it)) },
    )

    HorizontalDivider()
    SectionTitle(stringResource(R.string.reader_transition))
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
        label = stringResource(R.string.reader_warn_on_chapter_transition),
        subtitle = stringResource(R.string.reader_ask_when_changing_chapters_via_tap_volume_keys),
        checked = values.warnOnChapterTransition,
        onCheckedChange = { onPatch(values.copy(warnOnChapterTransition = it)) },
    )
}

@Composable
private fun CustomFilterForm(values: ReaderSettings, onPatch: (ReaderSettings) -> Unit) {
    Text(
        text = stringResource(R.string.reader_filters_are_applied_to_the_image_layer_only_the),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    SliderRow(
        label = stringResource(R.string.reader_brightness),
        valueText = "${(values.brightness * 100).roundToInt()}",
        value = values.brightness * 100f,
        valueRange = -100f..100f,
        onValueChange = { onPatch(values.copy(brightness = it / 100f)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_grayscale),
        checked = values.grayscale,
        onCheckedChange = { onPatch(values.copy(grayscale = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.reader_invert),
        checked = values.invertColors,
        onCheckedChange = { onPatch(values.copy(invertColors = it)) },
    )

    HorizontalDivider()
    SectionTitle(stringResource(R.string.reader_color_overlay))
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
        label = stringResource(R.string.reader_red),
        valueText = "${(values.overlayRed * 100).roundToInt()}",
        value = values.overlayRed * 100f,
        valueRange = 0f..100f,
        onValueChange = { onPatch(values.copy(overlayRed = it / 100f)) },
    )
    SliderRow(
        label = stringResource(R.string.reader_green),
        valueText = "${(values.overlayGreen * 100).roundToInt()}",
        value = values.overlayGreen * 100f,
        valueRange = 0f..100f,
        onValueChange = { onPatch(values.copy(overlayGreen = it / 100f)) },
    )
    SliderRow(
        label = stringResource(R.string.reader_blue),
        valueText = "${(values.overlayBlue * 100).roundToInt()}",
        value = values.overlayBlue * 100f,
        valueRange = 0f..100f,
        onValueChange = { onPatch(values.copy(overlayBlue = it / 100f)) },
    )
    SliderRow(
        label = stringResource(R.string.reader_alpha),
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
    ) { Text(stringResource(R.string.reader_reset_custom_filter)) }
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
