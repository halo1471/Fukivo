package com.fukivo.app.ui.theme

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
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DEFAULT_CUSTOM_THEME_COLOR
import com.fukivo.app.domain.theme.ThemePreferences
import com.fukivo.app.domain.theme.resolvesToDark
import kotlin.math.max

/** Fukivo köşe ölçeği: keskin-modern manga paneli hissi. */
val FukivoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp),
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
private fun inkPaperLightScheme(): ColorScheme = lightColorScheme(
    primary = InkPaperPrimary40,
    onPrimary = Color.White,
    secondary = InkPaperSecondary40,
    onSecondary = Color.White,
    tertiary = InkPaperTertiary40,
    onTertiary = Color.White,
    primaryContainer = lerp(InkPaperPrimary40, Color.White, 0.82f),
    onPrimaryContainer = lerp(InkPaperPrimary40, Color.Black, 0.30f),
    secondaryContainer = lerp(InkPaperSecondary40, Color.White, 0.82f),
    onSecondaryContainer = lerp(InkPaperSecondary40, Color.Black, 0.30f),
    tertiaryContainer = lerp(InkPaperTertiary40, Color.White, 0.82f),
    onTertiaryContainer = lerp(InkPaperTertiary40, Color.Black, 0.30f),
    background = InkPaperBackgroundLight,
    onBackground = InkPaperInkLight,
    surface = InkPaperSurfaceLight,
    onSurface = InkPaperInkLight,
    surfaceVariant = InkPaperSurfaceLight,
    onSurfaceVariant = Color(0xFF554F47),
    surfaceTint = InkPaperPrimary40,
    surfaceBright = InkPaperCardLight,
    surfaceDim = Color(0xFFE9E3D9),
    surfaceContainerLowest = InkPaperCardLight,
    surfaceContainerLow = InkPaperCardLight,
    surfaceContainer = InkPaperSurfaceLight,
    surfaceContainerHigh = Color(0xFFEFE9DF),
    surfaceContainerHighest = Color(0xFFE8E1D6),
    outline = Color(0xFF8A8276),
    outlineVariant = InkPaperBorderLight,
)

private fun inkPaperDarkScheme(): ColorScheme = darkColorScheme(
    primary = InkPaperPrimary80,
    onPrimary = InkPaperOnPrimaryDark,
    secondary = InkPaperSecondary80,
    onSecondary = Color(0xFF0F1D36),
    tertiary = InkPaperTertiary80,
    onTertiary = Color(0xFF2B1A0A),
    primaryContainer = lerp(InkPaperPrimary80, Color.Black, 0.72f),
    onPrimaryContainer = lerp(InkPaperPrimary80, Color.White, 0.65f),
    secondaryContainer = lerp(InkPaperSecondary80, Color.Black, 0.72f),
    onSecondaryContainer = lerp(InkPaperSecondary80, Color.White, 0.65f),
    tertiaryContainer = lerp(InkPaperTertiary80, Color.Black, 0.72f),
    onTertiaryContainer = lerp(InkPaperTertiary80, Color.White, 0.65f),
    background = InkPaperBackgroundDark,
    onBackground = InkPaperInkDark,
    surface = InkPaperBackgroundDark,
    onSurface = InkPaperInkDark,
    surfaceVariant = Color(0xFF1C1E24),
    onSurfaceVariant = Color(0xFFB8B2A8),
    surfaceTint = InkPaperPrimary80,
    surfaceBright = Color(0xFF20232A),
    surfaceDim = InkPaperBackgroundDark,
    surfaceContainerLowest = Color(0xFF0A0B0D),
    surfaceContainerLow = InkPaperCardDark,
    surfaceContainer = Color(0xFF1A1C22),
    surfaceContainerHigh = Color(0xFF20232A),
    surfaceContainerHighest = Color(0xFF272B33),
    outline = Color(0xFF7A7D87),
    outlineVariant = InkPaperBorderDark,
)

private fun obsidianStudioLightScheme(): ColorScheme = lightColorScheme(
    primary = ObsidianPrimary40,
    onPrimary = Color.White,
    secondary = ObsidianSecondary40,
    onSecondary = Color.White,
    tertiary = ObsidianTertiary40,
    onTertiary = Color.White,
    primaryContainer = lerp(ObsidianPrimary40, Color.White, 0.82f),
    onPrimaryContainer = lerp(ObsidianPrimary40, Color.Black, 0.30f),
    secondaryContainer = lerp(ObsidianSecondary40, Color.White, 0.82f),
    onSecondaryContainer = lerp(ObsidianSecondary40, Color.Black, 0.30f),
    tertiaryContainer = lerp(ObsidianTertiary40, Color.White, 0.82f),
    onTertiaryContainer = lerp(ObsidianTertiary40, Color.Black, 0.30f),
    background = ObsidianBackgroundLight,
    onBackground = ObsidianInkLight,
    surface = ObsidianBackgroundLight,
    onSurface = ObsidianInkLight,
    surfaceVariant = Color(0xFFEEF0F3),
    onSurfaceVariant = Color(0xFF4B5260),
    surfaceTint = ObsidianPrimary40,
    surfaceBright = ObsidianCardLight,
    surfaceDim = Color(0xFFE1E3E8),
    surfaceContainerLowest = ObsidianCardLight,
    surfaceContainerLow = ObsidianCardLight,
    surfaceContainer = Color(0xFFF1F2F4),
    surfaceContainerHigh = Color(0xFFE9EBEF),
    surfaceContainerHighest = Color(0xFFE1E4EA),
    outline = Color(0xFF7A808C),
    outlineVariant = ObsidianBorderLight,
)

private fun obsidianStudioDarkScheme(): ColorScheme = darkColorScheme(
    primary = ObsidianPrimary80,
    onPrimary = ObsidianOnPrimary80,
    secondary = ObsidianSecondary80,
    onSecondary = Color(0xFF12161D),
    tertiary = ObsidianTertiary80,
    onTertiary = Color(0xFF0A1B26),
    primaryContainer = lerp(ObsidianPrimary80, Color.Black, 0.72f),
    onPrimaryContainer = lerp(ObsidianPrimary80, Color.White, 0.65f),
    secondaryContainer = lerp(ObsidianSecondary80, Color.Black, 0.72f),
    onSecondaryContainer = lerp(ObsidianSecondary80, Color.White, 0.65f),
    tertiaryContainer = lerp(ObsidianTertiary80, Color.Black, 0.72f),
    onTertiaryContainer = lerp(ObsidianTertiary80, Color.White, 0.65f),
    background = ObsidianBackgroundDark,
    onBackground = ObsidianInkDark,
    surface = ObsidianBackgroundDark,
    onSurface = ObsidianInkDark,
    surfaceVariant = Color(0xFF1A1D24),
    onSurfaceVariant = Color(0xFFB4BBC6),
    surfaceTint = ObsidianPrimary80,
    surfaceBright = Color(0xFF1C2028),
    surfaceDim = ObsidianBackgroundDark,
    surfaceContainerLowest = Color(0xFF0E1014),
    surfaceContainerLow = ObsidianCardDark,
    surfaceContainer = Color(0xFF171A21),
    surfaceContainerHigh = Color(0xFF1C2028),
    surfaceContainerHighest = Color(0xFF222630),
    outline = Color(0xFF7E8694),
    outlineVariant = ObsidianBorderDark,
)

internal fun lightSchemeFor(palette: AppPalette): ColorScheme = when (palette) {
    AppPalette.INK_PAPER -> inkPaperLightScheme()
    AppPalette.OBSIDIAN_STUDIO -> obsidianStudioLightScheme()
    AppPalette.CUSTOM -> buildCustomColorScheme(DEFAULT_CUSTOM_THEME_COLOR, dark = false, amoled = false)
    else -> {
        val tones = lightTonesFor(palette)
        lightColorScheme(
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
}

/** Koyu şema: container rolleri palet tonundan türetilir (siyaha koyulaşmış ton). */
internal fun darkSchemeFor(palette: AppPalette): ColorScheme = when (palette) {
    AppPalette.INK_PAPER -> inkPaperDarkScheme()
    AppPalette.OBSIDIAN_STUDIO -> obsidianStudioDarkScheme()
    AppPalette.CUSTOM -> buildCustomColorScheme(DEFAULT_CUSTOM_THEME_COLOR, dark = true, amoled = false)
    else -> {
        val tones = darkTonesFor(palette)
        darkColorScheme(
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

/**
 * Kullanıcının seçtiği tohum renkten M3 şeması üretir. Metin renkleri WCAG
 * kontrastına göre (siyah/beyaz) seçilir; secondary ve tertiary tonları
 * tohum hue'sundan türetilir. AMOLED yalnızca karanlıkta uygulanır.
 */
internal fun buildCustomColorScheme(
    seedArgb: Int,
    dark: Boolean,
    amoled: Boolean,
): ColorScheme {
    val seed = Color(seedArgb)
    val seedHsv = rgbToHsv(seedArgb)
    val value = if (dark) max(seedHsv.value, 0.78f) else seedHsv.value
    val primary = if (dark) hsvToColor(seedHsv.copy(value = value)) else seed
    val secondary = hsvToColor(
        seedHsv.copy(hue = normalizeHue(seedHsv.hue + 28f), value = value),
    )
    val tertiary = hsvToColor(
        seedHsv.copy(hue = normalizeHue(seedHsv.hue - 28f), value = value),
    )

    val scheme = if (!dark) {
        val primaryContainer = lerp(primary, Color.White, 0.82f)
        val secondaryContainer = lerp(secondary, Color.White, 0.82f)
        val tertiaryContainer = lerp(tertiary, Color.White, 0.82f)
        val surface = lerp(seed, Color.White, 0.94f)
        val onSurface = Color(0xFF141414)
        val onSurfaceVariant = Color(0xFF474747)
        lightColorScheme(
            primary = primary,
            onPrimary = contrastSafeOnColor(primary),
            secondary = secondary,
            onSecondary = contrastSafeOnColor(secondary),
            tertiary = tertiary,
            onTertiary = contrastSafeOnColor(tertiary),
            primaryContainer = primaryContainer,
            onPrimaryContainer = contrastSafeOnColor(primaryContainer),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = contrastSafeOnColor(secondaryContainer),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = contrastSafeOnColor(tertiaryContainer),
            background = lerp(seed, Color.White, 0.96f),
            onBackground = onSurface,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = lerp(secondary, Color.White, 0.88f),
            onSurfaceVariant = onSurfaceVariant,
            surfaceTint = primary,
            surfaceBright = lerp(seed, Color.White, 0.98f),
            surfaceDim = lerp(seed, Color.White, 0.86f),
            surfaceContainerLowest = lerp(seed, Color.White, 0.97f),
            surfaceContainerLow = lerp(seed, Color.White, 0.94f),
            surfaceContainer = lerp(seed, Color.White, 0.92f),
            surfaceContainerHigh = lerp(seed, Color.White, 0.90f),
            surfaceContainerHighest = lerp(seed, Color.White, 0.88f),
            outline = lerp(secondary, Color.Black, 0.45f),
            outlineVariant = lerp(seed, Color.White, 0.74f),
        )
    } else {
        val primaryContainer = lerp(primary, Color.Black, 0.72f)
        val secondaryContainer = lerp(secondary, Color.Black, 0.72f)
        val tertiaryContainer = lerp(tertiary, Color.Black, 0.72f)
        val onSurface = Color(0xFFF2EFE9)
        darkColorScheme(
            primary = primary,
            onPrimary = contrastSafeOnColor(primary),
            secondary = secondary,
            onSecondary = contrastSafeOnColor(secondary),
            tertiary = tertiary,
            onTertiary = contrastSafeOnColor(tertiary),
            primaryContainer = primaryContainer,
            onPrimaryContainer = contrastSafeOnColor(primaryContainer),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = contrastSafeOnColor(secondaryContainer),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = contrastSafeOnColor(tertiaryContainer),
            background = lerp(seed, Color.Black, 0.86f),
            onBackground = onSurface,
            surface = lerp(seed, Color.Black, 0.88f),
            onSurface = onSurface,
            surfaceVariant = lerp(secondary, Color.Black, 0.78f),
            onSurfaceVariant = Color(0xFFC9C5C0),
            surfaceTint = primary,
            surfaceBright = lerp(seed, Color.Black, 0.72f),
            surfaceDim = lerp(seed, Color.Black, 0.86f),
            surfaceContainerLowest = lerp(seed, Color.Black, 0.92f),
            surfaceContainerLow = lerp(seed, Color.Black, 0.86f),
            surfaceContainer = lerp(seed, Color.Black, 0.82f),
            surfaceContainerHigh = lerp(seed, Color.Black, 0.78f),
            surfaceContainerHighest = lerp(seed, Color.Black, 0.74f),
            outline = lerp(secondary, Color.White, 0.30f),
            outlineVariant = lerp(seed, Color.Black, 0.62f),
        )
    }
    return if (dark && amoled) scheme.withAmoledBlack() else scheme
}

@Composable
internal fun colorSchemeFor(preferences: ThemePreferences): ColorScheme {
    val darkTheme = preferences.resolvesToDark(isSystemInDarkTheme())
    if (preferences.palette == AppPalette.CUSTOM) {
        return buildCustomColorScheme(
            seedArgb = preferences.customThemeColor,
            dark = darkTheme,
            amoled = preferences.amoledBlack && darkTheme,
        )
    }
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
fun FukivoTheme(
    preferences: ThemePreferences = ThemePreferences.DEFAULTS,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = colorSchemeFor(preferences),
        typography = FukivoTypography,
        shapes = FukivoShapes,
        content = content,
    )
}
