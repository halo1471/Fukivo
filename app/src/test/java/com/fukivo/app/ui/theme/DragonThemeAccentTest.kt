package com.fukivo.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DragonAccentMode
import com.fukivo.app.domain.theme.ThemeMode
import com.fukivo.app.domain.theme.ThemePreferences
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DragonThemeAccentTest {

    private fun relativeLuminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val lumA = relativeLuminance(foreground)
        val lumB = relativeLuminance(background)
        return (max(lumA, lumB) + 0.05) / (min(lumA, lumB) + 0.05)
    }

    @Test
    fun `orijinal mavi acik ve koyu sabit tonlari doner`() {
        val lightPrimary = Color(0xFFC83226)
        assertEquals(
            Color(0xFF5E86A4),
            resolvedDragonAccentColor(
                accentMode = DragonAccentMode.ORIGINAL_BLUE,
                darkTheme = false,
                amoled = false,
                themePrimary = lightPrimary,
                background = Color(0xFFFAF7F2),
            ),
        )
        assertEquals(
            Color(0xFF7AA7C7),
            resolvedDragonAccentColor(
                accentMode = DragonAccentMode.ORIGINAL_BLUE,
                darkTheme = true,
                amoled = false,
                themePrimary = lightPrimary,
                background = Color(0xFF0E0F12),
            ),
        )
        assertEquals(
            Color(0xFF7AA7C7),
            resolvedDragonAccentColor(
                accentMode = DragonAccentMode.ORIGINAL_BLUE,
                darkTheme = true,
                amoled = true,
                themePrimary = Color.Black,
                background = Color.Black,
            ),
        )
    }

    @Test
    fun `tema rengi yeterli kontrastta dogrudan primary doner`() {
        val primary = Color(0xFFC83226)
        assertEquals(
            primary,
            resolvedDragonAccentColor(
                accentMode = DragonAccentMode.THEME,
                darkTheme = false,
                amoled = false,
                themePrimary = primary,
                background = Color(0xFFFAF7F2),
            ),
        )
    }

    @Test
    fun `koyu temada cok karanlik tema rengi otomatik acilir`() {
        val darkPrimary = Color(0xFF050505)
        val background = Color(0xFF0E0F12)
        val resolved = resolvedDragonAccentColor(
            accentMode = DragonAccentMode.THEME,
            darkTheme = true,
            amoled = false,
            themePrimary = darkPrimary,
            background = background,
        )
        assertNotEquals(darkPrimary, resolved)
        assertTrue(
            "Kontrast >= 3 olmali: ${contrastRatio(resolved, background)}",
            contrastRatio(resolved, background) >= 3.0,
        )
    }

    @Test
    fun `AMOLED siyah zeminde cok karanlik tema rengi acilir`() {
        val resolved = resolvedDragonAccentColor(
            accentMode = DragonAccentMode.THEME,
            darkTheme = true,
            amoled = true,
            themePrimary = Color(0xFF101010),
            background = Color.Black,
        )
        assertTrue(contrastRatio(resolved, Color.Black) >= 3.0)
    }

    @Test
    fun `acik temada cok parlak ozel renk koyulastirilir`() {
        val background = Color(0xFFFAF7F2)
        val brightPrimary = Color(0xFFFFFF00)
        val resolved = resolvedDragonAccentColor(
            accentMode = DragonAccentMode.THEME,
            darkTheme = false,
            amoled = false,
            themePrimary = brightPrimary,
            background = background,
        )
        assertNotEquals(brightPrimary, resolved)
        assertTrue(
            "Kontrast >= 3 olmali: ${contrastRatio(resolved, background)}",
            contrastRatio(resolved, background) >= 3.0,
        )
    }

    @Test
    fun `tum paletlerde tema rengi ve ozel renk okunabilir kontrast verir`() {
        val customColors = listOf(0xFF050505, 0xFFFFFF00, 0xFFDF0090, 0xFF00FFCC).map(::Color)
        for (palette in AppPalette.entries) {
            for (dark in listOf(false, true)) {
                val prefs = ThemePreferences(
                    mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT,
                    palette = palette,
                    customThemeColor = 0xFFDF0090.toInt(),
                )
                val scheme = if (palette == AppPalette.CUSTOM) {
                    buildCustomColorScheme(prefs.customThemeColor, dark = dark, amoled = false)
                } else if (dark) {
                    darkSchemeFor(palette)
                } else {
                    lightSchemeFor(palette)
                }
                val primaryCandidates = if (palette == AppPalette.CUSTOM) {
                    customColors
                } else {
                    listOf(scheme.primary)
                }
                for (primary in primaryCandidates) {
                    val resolved = resolvedDragonAccentColor(
                        accentMode = DragonAccentMode.THEME,
                        darkTheme = dark,
                        amoled = false,
                        themePrimary = primary,
                        background = scheme.background,
                    )
                    assertTrue(
                        "$palette dark=$dark primary=$primary kontrasti: " +
                            contrastRatio(resolved, scheme.background),
                        contrastRatio(resolved, scheme.background) >= 3.0,
                    )
                }
                val amoledBg = Color.Black
                val amoledScheme = if (dark) scheme.withAmoledBlack() else scheme
                val resolvedAmoled = resolvedDragonAccentColor(
                    accentMode = DragonAccentMode.THEME,
                    darkTheme = dark,
                    amoled = dark,
                    themePrimary = scheme.primary,
                    background = if (dark) amoledBg else scheme.background,
                )
                assertTrue(
                    "$palette AMOLED dark=$dark kontrast: " +
                        contrastRatio(resolvedAmoled, if (dark) amoledBg else scheme.background),
                    contrastRatio(
                        resolvedAmoled,
                        if (dark) amoledBg else scheme.background,
                    ) >= 3.0,
                )
                assertEquals(amoledScheme.background, if (dark) Color.Black else scheme.background)
            }
        }
    }
}
