package com.fukivo.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.fukivo.app.domain.theme.DragonAccentMode
import kotlin.math.max
import kotlin.math.min

/** Orijinal ejderha mavisi: açık temada koyu çelik mavi, koyu temada açık mavi. */
val DragonOriginalBlueLight: Color = Color(0xFF5E86A4)
val DragonOriginalBlueDark: Color = Color(0xFF7AA7C7)

private const val DRAGON_MIN_ACCENT_CONTRAST = 3.0f

private fun dragonAccentContrast(a: Color, b: Color): Float {
    val first = a.luminance()
    val second = b.luminance()
    return (max(first, second) + 0.05f) / (min(first, second) + 0.05f)
}

/**
 * Ejderha vurgu katmanı için çözülmüş rengi döndürür.
 *
 * ORIGINAL_BLUE sabit orijinal tonları kullanır. THEME, tema primary rengini
 * kullanır; arka planla en az 3:1 kontrast yoksa koyu temada beyaza, açık
 * temada siyaha doğru yeterince karıştırılır. AMOLED'de zemin saf siyahtır.
 */
fun resolvedDragonAccentColor(
    accentMode: DragonAccentMode,
    darkTheme: Boolean,
    amoled: Boolean,
    themePrimary: Color,
    background: Color,
): Color {
    if (accentMode == DragonAccentMode.ORIGINAL_BLUE) {
        return if (darkTheme || amoled) DragonOriginalBlueDark else DragonOriginalBlueLight
    }
    val effectiveBackground = if (amoled) Color.Black else background
    if (dragonAccentContrast(themePrimary, effectiveBackground) >= DRAGON_MIN_ACCENT_CONTRAST) {
        return themePrimary
    }
    val target = if (
        dragonAccentContrast(Color.White, effectiveBackground) >=
        dragonAccentContrast(Color.Black, effectiveBackground)
    ) {
        Color.White
    } else {
        Color.Black
    }
    var low = 0f
    var high = 1f
    repeat(12) {
        val mid = (low + high) / 2f
        if (dragonAccentContrast(lerp(themePrimary, target, mid), effectiveBackground) >=
            DRAGON_MIN_ACCENT_CONTRAST
        ) {
            high = mid
        } else {
            low = mid
        }
    }
    return lerp(themePrimary, target, high)
}
