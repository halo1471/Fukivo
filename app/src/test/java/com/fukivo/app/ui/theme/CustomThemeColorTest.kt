package com.fukivo.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.ThemePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CustomThemeColorTest {

    private val brightYellow = 0xFFFFFF00.toInt()
    private val darkNavy = 0xFF0A1A3A.toInt()
    private val magenta = 0xFFDF0090.toInt()

    private fun relativeLuminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val a = relativeLuminance(foreground)
        val b = relativeLuminance(background)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun onPairs(scheme: ColorScheme): List<Pair<String, Pair<Color, Color>>> = listOf(
        "primary" to (scheme.onPrimary to scheme.primary),
        "primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
        "secondary" to (scheme.onSecondary to scheme.secondary),
        "secondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
        "tertiary" to (scheme.onTertiary to scheme.tertiary),
        "tertiaryContainer" to (scheme.onTertiaryContainer to scheme.tertiaryContainer),
        "background" to (scheme.onBackground to scheme.background),
        "surface" to (scheme.onSurface to scheme.surface),
        "surfaceVariant" to (scheme.onSurfaceVariant to scheme.surfaceVariant),
        "error" to (scheme.onError to scheme.error),
        "errorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
    )

    @Test
    fun `buildCustomColorScheme generates at least 4_5 contrast for all on colors`() {
        for (seed in listOf(brightYellow, darkNavy, magenta)) {
            for (dark in listOf(false, true)) {
                for (amoled in listOf(false, true)) {
                    val scheme = buildCustomColorScheme(seed, dark = dark, amoled = amoled)
                    for ((role, pair) in onPairs(scheme)) {
                        val (foreground, background) = pair
                        val ratio = contrastRatio(foreground, background)
                        assertTrue(
                            "seed=${Integer.toHexString(seed)} dark=$dark amoled=$amoled $role contrast=$ratio",
                            ratio >= 4.5,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `buildCustomColorScheme shifts secondary and tertiary hue`() {
        val seedHue = rgbToHsv(magenta).hue
        val light = buildCustomColorScheme(magenta, dark = false, amoled = false)
        val secondaryHue = rgbToHsv(light.secondary.toArgb()).hue
        val tertiaryHue = rgbToHsv(light.tertiary.toArgb()).hue

        assertTrue(abs(hueDelta(seedHue, secondaryHue) - 28f) < 2f)
        assertTrue(abs(hueDelta(seedHue, tertiaryHue) + 28f) < 2f)
    }

    private fun hueDelta(from: Float, to: Float): Float {
        var delta = (to - from) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    @Test
    fun `amoled dark keeps pure black surfaces with dark gray containers`() {
        val scheme = buildCustomColorScheme(magenta, dark = true, amoled = true)

        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color(0xFF000000), scheme.surfaceContainerLowest)
        assertEquals(Color(0xFF0F1014), scheme.surfaceContainerLow)
        assertEquals(Color(0xFF16171C), scheme.surfaceContainer)
        assertEquals(Color(0xFF1E2027), scheme.surfaceContainerHigh)
        assertEquals(Color(0xFF262932), scheme.surfaceContainerHighest)
        assertEquals(Color(0xFF1C1E24), scheme.surfaceVariant)
        assertEquals(Color(0xFF2E313B), scheme.outlineVariant)
        assertTrue(relativeLuminance(scheme.surfaceContainerLow) < 0.05)
        assertTrue(relativeLuminance(scheme.surfaceContainerLow) > 0.0)
    }

    @Test
    fun `amoled flag does not blacken light scheme`() {
        val scheme = buildCustomColorScheme(magenta, dark = false, amoled = true)
        assertTrue(scheme.background != Color.Black)
        assertTrue(scheme.surface != Color.Black)
    }

    @Test
    fun `custom palette exists and default theme stays ink paper with magenta seed`() {
        assertEquals(AppPalette.INK_PAPER, ThemePreferences.DEFAULTS.palette)
        assertEquals(AppPalette.INK_PAPER, AppPalette.entries.first())
        assertEquals("Özel", AppPalette.CUSTOM.label)
        assertEquals(magenta, ThemePreferences.DEFAULTS.customThemeColor)
    }

    @Test
    fun `rgb hsv conversions handle primaries and roundtrip`() {
        assertEquals(HsvColor(0f, 1f, 1f), rgbToHsv(0xFFFF0000.toInt()))
        assertEquals(HsvColor(120f, 1f, 1f), rgbToHsv(0xFF00FF00.toInt()))
        assertEquals(HsvColor(240f, 1f, 1f), rgbToHsv(0xFF0000FF.toInt()))
        assertEquals(HsvColor(0f, 0f, 1f), rgbToHsv(0xFFFFFFFF.toInt()))

        assertEquals(0xFFFF0000.toInt(), hsvToArgb(HsvColor(0f, 1f, 1f)))
        assertEquals(0xFFFFFF00.toInt(), hsvToArgb(HsvColor(60f, 1f, 1f)))
        assertEquals(0xFFFF00FF.toInt(), hsvToArgb(HsvColor(300f, 1f, 1f)))
        assertEquals(0xFF000000.toInt(), hsvToArgb(HsvColor(210f, 0.4f, 0f)))

        val original = HsvColor(212f, 0.7f, 0.6f)
        val roundtrip = rgbToHsv(hsvToArgb(original))
        assertTrue(abs(roundtrip.hue - original.hue) < 1f)
        assertTrue(abs(roundtrip.saturation - original.saturation) < 0.02f)
        assertTrue(abs(roundtrip.value - original.value) < 0.01f)
    }

    @Test
    fun `hsv wheel offsets map hue clockwise and clamp outside radius`() {
        val (x0, y0) = hueSaturationToOffset(0f, 0.5f, 100f)
        assertTrue(abs(x0 - 50f) < 0.1f)
        assertTrue(abs(y0) < 0.1f)

        val (x90, y90) = hueSaturationToOffset(90f, 0.5f, 100f)
        assertTrue(abs(x90) < 0.1f)
        assertTrue(abs(y90 - 50f) < 0.1f)

        val (x180, y180) = hueSaturationToOffset(180f, 0.5f, 100f)
        assertTrue(abs(x180 + 50f) < 0.1f)
        assertTrue(abs(y180) < 0.1f)

        val (hue, sat) = offsetToHueSaturation(50f, 0f, 100f)
        assertTrue(abs(hue) < 0.1f)
        assertTrue(abs(sat - 0.5f) < 0.001f)

        val (hueDown, satDown) = offsetToHueSaturation(0f, 50f, 100f)
        assertTrue(abs(hueDown - 90f) < 0.1f)
        assertTrue(abs(satDown - 0.5f) < 0.001f)

        val (clampedHue, clampedSat) = offsetToHueSaturation(300f, 400f, 100f)
        assertTrue(abs(clampedHue - 53.13f) < 0.1f)
        assertTrue(abs(clampedSat - 1f) < 0.001f)

        val (centerHue, centerSat) = offsetToHueSaturation(0f, 0f, 100f)
        assertEquals(0f, centerHue)
        assertEquals(0f, centerSat)

        val angle = 37.5f
        val sat2 = 0.8f
        val (px, py) = hueSaturationToOffset(angle, sat2, 80f)
        val (backHue, backSat) = offsetToHueSaturation(px, py, 80f)
        assertTrue(abs(backHue - angle) < 0.1f)
        assertTrue(abs(backSat - sat2) < 0.001f)
    }

    @Test
    fun `hex parse and format accept rgb only and ignore invalid input`() {
        assertEquals(magenta, parseHexColor("#DF0090"))
        assertEquals(magenta, parseHexColor("df0090"))
        assertEquals(0xFFFFFFFF.toInt(), parseHexColor(" #ffffff "))
        assertNull(parseHexColor("#FFF"))
        assertNull(parseHexColor("#GG0000"))
        assertNull(parseHexColor("#12345Z"))
        assertNull(parseHexColor(""))

        assertEquals("#DF0090", formatHexColor(magenta))
        assertEquals("#000000", formatHexColor(0xFF000000.toInt()))
        assertEquals("#FFFFFF", formatHexColor(0xFFFFFFFF.toInt()))
        val parsed = parseHexColor(formatHexColor(0xFF123456.toInt()))
        assertNotNull(parsed)
        assertEquals(0xFF123456.toInt(), parsed)
    }

    @Test
    fun `contrast safe text picks black on bright yellow and white on dark navy`() {
        val yellowOn = contrastSafeOnColor(Color(brightYellow))
        val navyOn = contrastSafeOnColor(Color(darkNavy))

        assertEquals(Color.Black, yellowOn)
        assertEquals(Color.White, navyOn)
        assertTrue(contrastRatio(yellowOn, Color(brightYellow)) >= 4.5)
        assertTrue(contrastRatio(navyOn, Color(darkNavy)) >= 4.5)
    }

    @Test
    fun `presets contain six named palettes with five opaque colors`() {
        assertEquals(
            listOf("Sunset", "Outrun", "Sakura", "Ocean", "Matcha", "Raspberry"),
            CUSTOM_THEME_PRESETS.map { it.name },
        )
        for (preset in CUSTOM_THEME_PRESETS) {
            assertEquals("${preset.name} color count", 5, preset.colors.size)
            for (argb in preset.colors) {
                assertEquals("${preset.name} alpha", 0xFF, (argb ushr 24) and 0xFF)
            }
        }
    }
}
