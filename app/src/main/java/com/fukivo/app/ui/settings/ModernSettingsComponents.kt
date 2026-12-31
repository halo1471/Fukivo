package com.fukivo.app.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fukivo.app.R
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DEFAULT_CUSTOM_THEME_COLOR
import com.fukivo.app.domain.theme.ThemePreferences
import com.fukivo.app.domain.theme.resolvesToDark
import com.fukivo.app.ui.components.DragonThemeBackground
import com.fukivo.app.ui.components.ModernStatusPill
import com.fukivo.app.ui.theme.Amber40
import com.fukivo.app.ui.theme.DustyRose40
import com.fukivo.app.ui.theme.Emerald40
import com.fukivo.app.ui.theme.InkPaperPrimary40
import com.fukivo.app.ui.theme.Lavender40
import com.fukivo.app.ui.theme.Midnight40
import com.fukivo.app.ui.theme.Monochrome40
import com.fukivo.app.ui.theme.ObsidianPrimary80
import com.fukivo.app.ui.theme.Rose40
import com.fukivo.app.ui.theme.colorSchemeFor
import kotlin.math.roundToInt

enum class SystemSummaryTone { PRIMARY, SUCCESS, NEUTRAL }

data class SystemSummaryItem(
    val label: String,
    val value: String,
    val tone: SystemSummaryTone,
)

private data class SoftToneColors(val container: Color, val content: Color)

@Composable
private fun softToneColors(tone: SystemSummaryTone): SoftToneColors {
    val scheme = MaterialTheme.colorScheme
    return when (tone) {
        SystemSummaryTone.PRIMARY -> SoftToneColors(scheme.primaryContainer, scheme.onPrimaryContainer)
        SystemSummaryTone.NEUTRAL -> if (scheme.surface.luminance() < 0.5f) {
            SoftToneColors(Color(0xFF2B2B30), Color(0xFFD5D5DA))
        } else {
            SoftToneColors(scheme.surfaceVariant, scheme.onSurfaceVariant)
        }
        SystemSummaryTone.SUCCESS -> if (scheme.surface.luminance() < 0.5f) {
            SoftToneColors(Color(0xFF1D3A2A), Color(0xFFA6E7BC))
        } else {
            SoftToneColors(Color(0xFFDCF3E3), Color(0xFF1B5E20))
        }
    }
}

/** Sistem Özeti: hızlı durum hapları (OCR, LaMa, Koharu) tek tonal kartta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SystemSummaryCard(
    items: List<SystemSummaryItem>,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_system_summary),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items.forEach { item ->
                    val colors = softToneColors(item.tone)
                    ModernStatusPill(
                        text = "${item.label} · ${item.value}",
                        containerColor = colors.container,
                        contentColor = colors.content,
                    )
                }
            }
        }
    }
}

/** Yumuşak vurgulu bölüm başlığı: ince renk çubuğu + primary başlık. */
@Composable
fun SettingsSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Editorial kart grubu: 12.dp köşe, surfaceContainerLow zemin, ince çerçeve. */
@Composable
fun SettingsCardGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(content = content)
    }
}

/** Kart içi ince ayırıcı; satır ikonlarıyla hizalı girinti. */
@Composable
fun SettingsGroupDivider(startIndent: Dp = 16.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f),
    )
}

/** Hub kartı satırı: renkli ikon kutusu, başlık, özet, durum rozeti ve ok. */
@Composable
fun SettingsHubTile(
    icon: ImageVector,
    iconTint: Color,
    iconContainer: Color,
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!badgeText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Ferah switch satırı; opsiyonel ikon ve alt açıklama. */
@Composable
fun SettingsSwitchTile(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

/** Tek satır, eşit genişlikli tonal segment seçici; ✓ yalnız seçili öğede. */
@Composable
fun <T> SettingsSegmentedSelector(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val contentColor by animateColorAsState(
                targetValue = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "segmented-content",
            )
            val segmentColor by animateColorAsState(
                targetValue = if (isSelected) {
                    if (enabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                } else {
                    Color.Transparent
                },
                label = "segmented-container",
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(segmentColor)
                    .then(
                        if (isSelected) {
                            Modifier.border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(10.dp),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(option) },
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = label(option),
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun paletteSwatchColor(palette: AppPalette): Color = when (palette) {
    AppPalette.INK_PAPER -> InkPaperPrimary40
    AppPalette.OBSIDIAN_STUDIO -> ObsidianPrimary80
    AppPalette.DEFAULT -> Lavender40
    AppPalette.MIDNIGHT -> Midnight40
    AppPalette.EMERALD -> Emerald40
    AppPalette.AMBER -> Amber40
    AppPalette.ROSE -> Rose40
    AppPalette.MONOCHROME -> Monochrome40
    AppPalette.DYNAMIC -> Lavender40
    AppPalette.CUSTOM -> Color(DEFAULT_CUSTOM_THEME_COLOR)
}

/** Gerçek renk örnekli, yatay kaydırılabilir palet seçici: seçili dairede kalın halka + onay ikonu. */
@Composable
fun PaletteColorPickerRow(
    palettes: List<AppPalette>,
    selected: AppPalette,
    onSelect: (AppPalette) -> Unit,
    modifier: Modifier = Modifier,
    onCustomClick: (() -> Unit)? = null,
    customSelected: Boolean = selected == AppPalette.CUSTOM,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        palettes.filter { it != AppPalette.CUSTOM }.forEach { palette ->
            val isSelected = palette == selected
            val swatchBrush: Brush? = if (palette == AppPalette.DYNAMIC) {
                Brush.sweepGradient(
                    listOf(Lavender40, Midnight40, Emerald40, Amber40, Rose40, Lavender40),
                )
            } else {
                null
            }
            val swatchColor = paletteSwatchColor(palette)
            val checkTint = if (swatchColor.luminance() > 0.5f) Color.Black else Color.White
            Column(
                modifier = Modifier
                    .width(76.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(palette) },
                    )
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    width = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .padding(5.dp)
                        .clip(CircleShape)
                        .then(
                            if (swatchBrush != null) {
                                Modifier.background(brush = swatchBrush)
                            } else {
                                Modifier.background(color = swatchColor)
                            },
                        )
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = CircleShape,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = checkTint,
                            modifier = Modifier.size(18.dp),
                        )
                    } else if (palette == AppPalette.DYNAMIC) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = palette.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onCustomClick != null) {
            Column(
                modifier = Modifier
                    .width(76.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .selectable(
                        selected = customSelected,
                        role = Role.RadioButton,
                        onClick = onCustomClick,
                    )
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .then(
                            if (customSelected) {
                                Modifier.border(
                                    width = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .padding(5.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.sweepGradient(
                                listOf(
                                    Color.Red,
                                    Color.Yellow,
                                    Color.Green,
                                    Color.Cyan,
                                    Color.Blue,
                                    Color.Magenta,
                                    Color.Red,
                                ),
                            ),
                        )
                        .then(
                            if (customSelected) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = CircleShape,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.30f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = AppPalette.CUSTOM.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (customSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (customSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Seçili tema tercihini anında yansıtan mini okuyucu/baloncuk önizlemesi. */
@Composable
fun ThemeLivePreviewCard(
    preferences: ThemePreferences,
    modifier: Modifier = Modifier,
) {
    val previewScheme = colorSchemeFor(preferences)
    val darkResolved = preferences.resolvesToDark(isSystemInDarkTheme())
    val badgeText = if (preferences.amoledBlack && darkResolved) {
        stringResource(R.string.settings_preview_amoled_badge, preferences.palette.label)
    } else {
        preferences.palette.label
    }
    MaterialTheme(colorScheme = previewScheme) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = previewScheme.surfaceContainerLow.copy(alpha = 0.90f),
            border = BorderStroke(1.dp, previewScheme.outlineVariant.copy(alpha = 0.65f)),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_preview_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = previewScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    ModernStatusPill(
                        text = badgeText,
                        containerColor = previewScheme.secondaryContainer,
                        contentColor = previewScheme.onSecondaryContainer,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            width = 1.dp,
                            color = previewScheme.outlineVariant.copy(alpha = 0.50f),
                            shape = RoundedCornerShape(12.dp),
                        ),
                ) {
                    DragonThemeBackground(
                        preferences = preferences,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = previewScheme.surfaceContainerLow.copy(alpha = 0.90f),
                        border = BorderStroke(
                            1.dp,
                            previewScheme.outlineVariant.copy(alpha = 0.50f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(previewScheme.primary),
                            )
                            Text(
                                text = stringResource(R.string.settings_preview_dragon_accent),
                                style = MaterialTheme.typography.labelMedium,
                                color = previewScheme.onSurface,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(width = 64.dp, height = 84.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(previewScheme.surfaceContainerHighest)
                            .border(
                                width = 1.dp,
                                color = previewScheme.outlineVariant.copy(alpha = 0.50f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .padding(8.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(previewScheme.primaryContainer),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(previewScheme.secondaryContainer),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(previewScheme.onSurfaceVariant.copy(alpha = 0.45f)),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(previewScheme.onSurfaceVariant.copy(alpha = 0.35f)),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_preview_sample_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = previewScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.settings_preview_sample_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = previewScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = previewScheme.primary,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_preview_translation),
                                style = MaterialTheme.typography.labelMedium,
                                color = previewScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Kompakt AI model kartı: durum rozeti, isteğe bağlı anahtar ve alt şeritte Indir/Sil. */
@Composable
fun AiModelStatusCard(
    title: String,
    subtitle: String,
    sizeHint: String,
    isReady: Boolean,
    isDownloading: Boolean,
    progress: Float?,
    error: String?,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    toggleTitle: String? = null,
    toggleSubtitle: String? = null,
    toggleChecked: Boolean = false,
    onToggleChange: ((Boolean) -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                val badge = when {
                    isReady -> stringResource(R.string.settings_ready) to SystemSummaryTone.SUCCESS
                    isDownloading -> stringResource(R.string.settings_ai_status_downloading) to SystemSummaryTone.PRIMARY
                    else -> stringResource(R.string.settings_ai_status_not_downloaded) to SystemSummaryTone.NEUTRAL
                }
                val badgeColors = softToneColors(badge.second)
                ModernStatusPill(
                    text = badge.first,
                    containerColor = badgeColors.container,
                    contentColor = badgeColors.content,
                )
            }
            if (!error.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (onToggleChange != null && toggleTitle != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = toggleTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!toggleSubtitle.isNullOrBlank()) {
                            Text(
                                text = toggleSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = toggleChecked,
                        onCheckedChange = onToggleChange,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isDownloading) {
                    val value = (progress ?: 0f).coerceIn(0f, 1f)
                    val percent = (value * 100f).roundToInt()
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = sizeHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "%$percent",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(modifier = Modifier.height(5.dp))
                        LinearProgressIndicator(
                            progress = { value },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                        )
                    }
                } else {
                    Text(
                        text = sizeHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                val buttonPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                if (isReady) {
                    OutlinedButton(
                        onClick = onDelete,
                        contentPadding = buttonPadding,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.library_delete), style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onDownload,
                        enabled = !isDownloading,
                        contentPadding = buttonPadding,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = if (isDownloading) stringResource(R.string.settings_ai_downloading_dots) else stringResource(R.string.settings_ai_download),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
