package com.example.panelceviri.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.panelceviri.domain.theme.AppPalette
import com.example.panelceviri.domain.theme.ThemePreferences
import com.example.panelceviri.domain.theme.resolvesToDark

/** PanelCeviri köşe ölçeği: yumuşak kartlar ve tonal yüzeyler. */
val PanelCeviriShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Paletin üç ana rengi (açık/koyu varyantlar Color.kt'de tanımlı). */
private data class PaletteTones(val primary: Color, val secondary: Color, val tertiary: Color)

private fun lightTonesFor(palette: AppPalette): PaletteTones = when (palette) {
    AppPalette.MIDNIGHT -> PaletteTones(Midnight40, MidnightSecondary40, MidnightTertiary40)
    AppPalette.EMERALD -> PaletteTones(Emerald40, EmeraldSecondary40, EmeraldTertiary40)
    AppPalette.AMBER -> PaletteTones(Amber40, AmberSecondary40, AmberTertiary40)
    AppPalette.ROSE -> PaletteTones(Rose40, RoseSecondary40, RoseTertiary40)
    AppPalette.MONOCHROME -> PaletteTones(Monochrome40, MonochromeSecondary40, MonochromeTertiary40)
    else -> PaletteTones(Lavender40, Lilac40, DustyRose40)
}

private fun darkTonesFor(palette: AppPalette): PaletteTones = when (palette) {
    AppPalette.MIDNIGHT -> PaletteTones(Midnight80, MidnightSecondary80, MidnightTertiary80)
    AppPalette.EMERALD -> PaletteTones(Emerald80, EmeraldSecondary80, EmeraldTertiary80)
    AppPalette.AMBER -> PaletteTones(Amber80, AmberSecondary80, AmberTertiary80)
    AppPalette.ROSE -> PaletteTones(Rose80, RoseSecondary80, RoseTertiary80)
    AppPalette.MONOCHROME -> PaletteTones(Monochrome80, MonochromeSecondary80, MonochromeTertiary80)
    else -> PaletteTones(Lavender80, Lilac80, DustyRose80)
}

/**
 * Açık şema: container rolleri palet tonundan türetilir (beyaza açılmış açık ton).
 * Aksi halde M3 baseline lavantası kalır ve seçili haplar paleti yansıtamaz.
 */
internal fun lightSchemeFor(palette: AppPalette): ColorScheme {
    val tones = lightTonesFor(palette)
    return lightColorScheme(
        primary = tones.primary,
        secondary = tones.secondary,
        tertiary = tones.tertiary,
        primaryContainer = lerp(tones.primary, Color.White, 0.82f),
        onPrimaryContainer = lerp(tones.primary, Color.Black, 0.30f),
        secondaryContainer = lerp(tones.secondary, Color.White, 0.82f),
        onSecondaryContainer = lerp(tones.secondary, Color.Black, 0.30f),
        tertiaryContainer = lerp(tones.tertiary, Color.White, 0.82f),
        onTertiaryContainer = lerp(tones.tertiary, Color.Black, 0.30f),
        surfaceTint = tones.primary,
        surfaceVariant = lerp(tones.secondary, Color.White, 0.88f),
        onSurfaceVariant = lerp(tones.secondary, Color.Black, 0.55f),
        outline = lerp(tones.secondary, Color.Black, 0.45f),
    )
}

/** Koyu şema: container rolleri palet tonundan türetilir (siyaha koyulaşmış ton). */
internal fun darkSchemeFor(palette: AppPalette): ColorScheme {
    val tones = darkTonesFor(palette)
    return darkColorScheme(
        primary = tones.primary,
        secondary = tones.secondary,
        tertiary = tones.tertiary,
        primaryContainer = lerp(tones.primary, Color.Black, 0.72f),
        onPrimaryContainer = lerp(tones.primary, Color.White, 0.65f),
        secondaryContainer = lerp(tones.secondary, Color.Black, 0.72f),
        onSecondaryContainer = lerp(tones.secondary, Color.White, 0.65f),
        tertiaryContainer = lerp(tones.tertiary, Color.Black, 0.72f),
        onTertiaryContainer = lerp(tones.tertiary, Color.White, 0.65f),
        surfaceTint = tones.primary,
        surfaceVariant = lerp(tones.secondary, Color.Black, 0.78f),
        onSurfaceVariant = lerp(tones.secondary, Color.White, 0.55f),
        outline = lerp(tones.secondary, Color.White, 0.30f),
    )
}

/**
 * AMOLED: arka plan ve yüzey saf siyah kalır; container katmanları kart
 * hiyerarşisini korumak için kademeli koyu tonlara ayrılır. Seçili haplar
 * siyaha yakın palet tonuna çekilir, onContainer metinleri açık kalır.
 */
internal fun ColorScheme.withAmoledBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0F1014),
    surfaceContainer = Color(0xFF16171C),
    surfaceContainerHigh = Color(0xFF1E2027),
    surfaceContainerHighest = Color(0xFF262932),
    surfaceVariant = Color(0xFF1C1E24),
    outlineVariant = Color(0xFF2E313B),
    surfaceTint = Color.Black,
    primaryContainer = lerp(primary, Color.Black, 0.88f),
    onPrimaryContainer = lerp(primary, Color.White, 0.70f),
    secondaryContainer = lerp(secondary, Color.Black, 0.88f),
    onSecondaryContainer = lerp(secondary, Color.White, 0.70f),
    tertiaryContainer = lerp(tertiary, Color.Black, 0.88f),
    onTertiaryContainer = lerp(tertiary, Color.White, 0.70f),
)

@Composable
internal fun colorSchemeFor(preferences: ThemePreferences): ColorScheme {
    val darkTheme = preferences.resolvesToDark(isSystemInDarkTheme())
    val context = LocalContext.current
    val baseScheme = when {
        preferences.palette == AppPalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> darkSchemeFor(preferences.palette)
        else -> lightSchemeFor(preferences.palette)
    }
    // AMOLED yalnızca karanlık tema çözüldüğünde uygulanır.
    return if (preferences.amoledBlack && darkTheme) {
        baseScheme.withAmoledBlack()
    } else {
        baseScheme
    }
}

@Composable
fun PanelCeviriTheme(
    preferences: ThemePreferences = ThemePreferences.DEFAULTS,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = colorSchemeFor(preferences),
        typography = PanelCeviriTypography,
        shapes = PanelCeviriShapes,
        content = content,
    )
}
