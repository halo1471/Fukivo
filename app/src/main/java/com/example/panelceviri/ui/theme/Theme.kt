package com.example.panelceviri.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.panelceviri.domain.theme.AppPalette
import com.example.panelceviri.domain.theme.ThemePreferences
import com.example.panelceviri.domain.theme.resolvesToDark

private fun lightSchemeFor(palette: AppPalette): ColorScheme = when (palette) {
    AppPalette.MIDNIGHT -> lightColorScheme(
        primary = Midnight40, secondary = MidnightSecondary40, tertiary = MidnightTertiary40,
    )
    AppPalette.EMERALD -> lightColorScheme(
        primary = Emerald40, secondary = EmeraldSecondary40, tertiary = EmeraldTertiary40,
    )
    AppPalette.AMBER -> lightColorScheme(
        primary = Amber40, secondary = AmberSecondary40, tertiary = AmberTertiary40,
    )
    AppPalette.ROSE -> lightColorScheme(
        primary = Rose40, secondary = RoseSecondary40, tertiary = RoseTertiary40,
    )
    AppPalette.MONOCHROME -> lightColorScheme(
        primary = Monochrome40, secondary = MonochromeSecondary40, tertiary = MonochromeTertiary40,
    )
    else -> lightColorScheme(
        primary = Lavender40, secondary = Lilac40, tertiary = DustyRose40,
    )
}

private fun darkSchemeFor(palette: AppPalette): ColorScheme = when (palette) {
    AppPalette.MIDNIGHT -> darkColorScheme(
        primary = Midnight80, secondary = MidnightSecondary80, tertiary = MidnightTertiary80,
    )
    AppPalette.EMERALD -> darkColorScheme(
        primary = Emerald80, secondary = EmeraldSecondary80, tertiary = EmeraldTertiary80,
    )
    AppPalette.AMBER -> darkColorScheme(
        primary = Amber80, secondary = AmberSecondary80, tertiary = AmberTertiary80,
    )
    AppPalette.ROSE -> darkColorScheme(
        primary = Rose80, secondary = RoseSecondary80, tertiary = RoseTertiary80,
    )
    AppPalette.MONOCHROME -> darkColorScheme(
        primary = Monochrome80, secondary = MonochromeSecondary80, tertiary = MonochromeTertiary80,
    )
    else -> darkColorScheme(
        primary = Lavender80, secondary = Lilac80, tertiary = DustyRose80,
    )
}

/** AMOLED: tüm yüzey katmanları saf siyah (#000000). */
private fun ColorScheme.withAmoledBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerHigh = Color.Black,
    surfaceContainerHighest = Color.Black,
)

@Composable
fun PanelCeviriTheme(
    preferences: ThemePreferences = ThemePreferences.DEFAULTS,
    content: @Composable () -> Unit,
) {
    val darkTheme = preferences.resolvesToDark(isSystemInDarkTheme())
    val context = LocalContext.current
    val baseScheme = when {
        preferences.palette == AppPalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> darkSchemeFor(preferences.palette)
        else -> lightSchemeFor(preferences.palette)
    }
    // AMOLED yalnızca karanlık tema çözüldüğünde uygulanır.
    val colorScheme = if (preferences.amoledBlack && darkTheme) {
        baseScheme.withAmoledBlack()
    } else {
        baseScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
