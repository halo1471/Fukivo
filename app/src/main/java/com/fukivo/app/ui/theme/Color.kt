package com.fukivo.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// INK_PAPER (Mürekkep & Kâğıt — Editorial Manga)
val InkPaperPrimary40 = Color(0xFFC83226)
val InkPaperSecondary40 = Color(0xFF2B4570)
val InkPaperTertiary40 = Color(0xFF6F4B2A)
val InkPaperPrimary80 = Color(0xFFEF5B4C)
val InkPaperSecondary80 = Color(0xFF9DB7E8)
val InkPaperTertiary80 = Color(0xFFD9A87C)
val InkPaperBackgroundLight = Color(0xFFFAF7F2)
val InkPaperSurfaceLight = Color(0xFFF4EFE6)
val InkPaperCardLight = Color(0xFFFFFDF9)
val InkPaperBorderLight = Color(0xFFE0D9CE)
val InkPaperInkLight = Color(0xFF141414)
val InkPaperBackgroundDark = Color(0xFF0E0F12)
val InkPaperCardDark = Color(0xFF16181D)
val InkPaperBorderDark = Color(0xFF2A2D36)
val InkPaperInkDark = Color(0xFFF2EFE9)
val InkPaperOnPrimaryDark = Color(0xFF1A0C0A)

// OBSIDIAN_STUDIO (Obsidian Stüdyo — Minimalist Webtoon)
val ObsidianPrimary40 = Color(0xFF9A6700)
val ObsidianSecondary40 = Color(0xFF334155)
val ObsidianTertiary40 = Color(0xFF475569)
val ObsidianPrimary80 = Color(0xFFE5A93B)
val ObsidianSecondary80 = Color(0xFFA7B4C8)
val ObsidianTertiary80 = Color(0xFF8FC7E8)
val ObsidianOnPrimary80 = Color(0xFF1A1406)
val ObsidianBackgroundDark = Color(0xFF0B0C0F)
val ObsidianCardDark = Color(0xFF13151B)
val ObsidianBorderDark = Color(0xFF252832)
val ObsidianInkDark = Color(0xFFF0F2F5)
val ObsidianBackgroundLight = Color(0xFFF7F7F8)
val ObsidianCardLight = Color(0xFFFFFFFF)
val ObsidianBorderLight = Color(0xFFE2E4EA)
val ObsidianInkLight = Color(0xFF14161A)

// DEFAULT (Lavanta)
val Lavender40 = Color(0xFF5F56C8)
val Lavender80 = Color(0xFFC3BFF5)
val Lilac40 = Color(0xFF756AB3)
val Lilac80 = Color(0xFFA79BD8)
val DustyRose40 = Color(0xFF946484)
val DustyRose80 = Color(0xFFD3A6C9)

// MIDNIGHT (Gece Yarısı)
val Midnight40 = Color(0xFF1D4ED8)
val Midnight80 = Color(0xFF93C5FD)
val MidnightSecondary40 = Color(0xFF475569)
val MidnightSecondary80 = Color(0xFF94A3B8)
val MidnightTertiary40 = Color(0xFF0369A1)
val MidnightTertiary80 = Color(0xFF7DD3FC)

// EMERALD (Zümrüt)
val Emerald40 = Color(0xFF047857)
val Emerald80 = Color(0xFF6EE7B7)
val EmeraldSecondary40 = Color(0xFF3F6212)
val EmeraldSecondary80 = Color(0xFFA3E635)
val EmeraldTertiary40 = Color(0xFF0F766E)
val EmeraldTertiary80 = Color(0xFF5EEAD4)

// AMBER (Kehribar)
val Amber40 = Color(0xFFB45309)
val Amber80 = Color(0xFFFBBF24)
val AmberSecondary40 = Color(0xFF92400E)
val AmberSecondary80 = Color(0xFFF59E0B)
val AmberTertiary40 = Color(0xFFA16207)
val AmberTertiary80 = Color(0xFFFDE047)

// ROSE (Gül)
val Rose40 = Color(0xFFBE123C)
val Rose80 = Color(0xFFFDA4AF)
val RoseSecondary40 = Color(0xFF9F1239)
val RoseSecondary80 = Color(0xFFF9A8D4)
val RoseTertiary40 = Color(0xFFC026D3)
val RoseTertiary80 = Color(0xFFF0ABFC)

// MONOCHROME (Monokrom)
val Monochrome40 = Color(0xFF404040)
val Monochrome80 = Color(0xFFD4D4D4)
val MonochromeSecondary40 = Color(0xFF525252)
val MonochromeSecondary80 = Color(0xFFA3A3A3)
val MonochromeTertiary40 = Color(0xFF737373)
val MonochromeTertiary80 = Color(0xFFBFBFBF)

// Geriye dönük uyumluluk için eski isimler DEFAULT palete işaret eder.
val Blue40 = Lavender40
val Blue80 = Lavender80
val Teal40 = Lilac40
val Teal80 = Lilac80
val Amber40Legacy = DustyRose40
val Amber80Legacy = DustyRose80

// Özel tema: saf JVM test edilebilir HSV / polar / hex yardımcıları.
data class HsvColor(val hue: Float, val saturation: Float, val value: Float)

internal fun normalizeHue(hue: Float): Float {
    val mod = hue % 360f
    return if (mod < 0f) mod + 360f else mod
}

internal fun rgbToHsv(argb: Int): HsvColor {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val rawHue = when {
        delta == 0f -> 0f
        max == r -> ((g - b) / delta) % 6f
        max == g -> ((b - r) / delta) + 2f
        else -> ((r - g) / delta) + 4f
    }
    val hue = normalizeHue(rawHue * 60f)
    val saturation = if (max == 0f) 0f else delta / max
    return HsvColor(hue, saturation.coerceIn(0f, 1f), max.coerceIn(0f, 1f))
}

internal fun hsvToArgb(hsv: HsvColor): Int {
    val h = normalizeHue(hsv.hue)
    val s = hsv.saturation.coerceIn(0f, 1f)
    val v = hsv.value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun channel(value: Float): Int = ((value + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(r1) shl 16) or (channel(g1) shl 8) or channel(b1)
}

internal fun hsvToColor(hsv: HsvColor): Color = Color(hsvToArgb(hsv))

internal fun Color.toHsvColor(): HsvColor = rgbToHsv(toArgb())

internal fun hueSaturationToOffset(
    hueDegrees: Float,
    saturation: Float,
    radius: Float,
): Pair<Float, Float> {
    val radians = Math.toRadians(normalizeHue(hueDegrees).toDouble())
    val r = radius * saturation.coerceIn(0f, 1f)
    return (r * cos(radians)).toFloat() to (r * sin(radians)).toFloat()
}

internal fun offsetToHueSaturation(
    dx: Float,
    dy: Float,
    radius: Float,
): Pair<Float, Float> {
    if (radius <= 0f) return 0f to 0f
    val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
    val clamped = distance.coerceAtMost(radius)
    val saturation = (clamped / radius).coerceIn(0f, 1f)
    val hue = if (clamped == 0f) {
        0f
    } else {
        normalizeHue(Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat())
    }
    return hue to saturation
}

internal fun formatHexColor(argb: Int): String =
    String.format(Locale.ROOT, "#%06X", argb and 0x00FFFFFF)

internal fun parseHexColor(raw: String): Int? {
    val value = raw.trim().removePrefix("#")
    if (value.length != 6) return null
    if (value.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    val rgb = value.toIntOrNull(16) ?: return null
    return 0xFF000000.toInt() or rgb
}

internal fun relativeLuminance(color: Color): Double {
    fun linear(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
}

internal fun contrastRatio(foreground: Color, background: Color): Double {
    val a = relativeLuminance(foreground)
    val b = relativeLuminance(background)
    return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
}

internal fun contrastSafeOnColor(background: Color): Color =
    if (contrastRatio(Color.Black, background) >= contrastRatio(Color.White, background)) {
        Color.Black
    } else {
        Color.White
    }

internal data class CustomThemePreset(val name: String, val colors: List<Int>)

internal val CUSTOM_THEME_PRESETS: List<CustomThemePreset> = listOf(
    CustomThemePreset(
        name = "Sunset",
        colors = listOf(
            0xFFFF6B35.toInt(),
            0xFFF7931E.toInt(),
            0xFFFFD166.toInt(),
            0xFFC1121F.toInt(),
            0xFF6A040F.toInt(),
        ),
    ),
    CustomThemePreset(
        name = "Outrun",
        colors = listOf(
            0xFFFF2A6D.toInt(),
            0xFFD300C5.toInt(),
            0xFF7A04EB.toInt(),
            0xFF05D9E8.toInt(),
            0xFF01012B.toInt(),
        ),
    ),
    CustomThemePreset(
        name = "Sakura",
        colors = listOf(
            0xFFFFB7C5.toInt(),
            0xFFF48FB1.toInt(),
            0xFFEC407A.toInt(),
            0xFFAD1457.toInt(),
            0xFFFCE4EC.toInt(),
        ),
    ),
    CustomThemePreset(
        name = "Ocean",
        colors = listOf(
            0xFF0077B6.toInt(),
            0xFF00B4D8.toInt(),
            0xFF90E0EF.toInt(),
            0xFF023E8A.toInt(),
            0xFFCAF0F8.toInt(),
        ),
    ),
    CustomThemePreset(
        name = "Matcha",
        colors = listOf(
            0xFF6B8E23.toInt(),
            0xFFA3B18A.toInt(),
            0xFFD4E09B.toInt(),
            0xFF3C5A2A.toInt(),
            0xFFF0F3BD.toInt(),
        ),
    ),
    CustomThemePreset(
        name = "Raspberry",
        colors = listOf(
            0xFFDF0090.toInt(),
            0xFFC2185B.toInt(),
            0xFFE91E63.toInt(),
            0xFF880E4F.toInt(),
            0xFFF8BBD0.toInt(),
        ),
    ),
)
