package com.fukivo.app.domain.theme

/** Özel tema için varsayılan tohum renk (ARGB). */
val DEFAULT_CUSTOM_THEME_COLOR: Int = 0xFFDF0090.toInt()

/** Uygulama teması çözünürlüğü: sistem, aydınlık veya karanlık. */
enum class ThemeMode(val label: String) {
    SYSTEM("Sistem"),
    LIGHT("Aydınlık"),
    DARK("Karanlık"),
}

/** Renk paleti seçenekleri. DYNAMIC, Android 12 altında DEFAULT'a düşer. */
enum class AppPalette(val label: String) {
    INK_PAPER("Mürekkep & Kâğıt"),
    OBSIDIAN_STUDIO("Obsidian Stüdyo"),
    DEFAULT("Lavanta"),
    DYNAMIC("Material You"),
    MIDNIGHT("Gece Yarısı"),
    EMERALD("Zümrüt"),
    AMBER("Kehribar"),
    ROSE("Gül"),
    MONOCHROME("Monokrom"),
    CUSTOM("Özel"),
}

/**
 * Görünüm tercihleri.
 *
 * [amoledBlack] yalnızca karanlık tema çözüldüğünde etkilidir; Aydınlık
 * modunda yok sayılır.
 */
data class ThemePreferences(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val palette: AppPalette = AppPalette.INK_PAPER,
    val amoledBlack: Boolean = false,
    val customThemeColor: Int = DEFAULT_CUSTOM_THEME_COLOR,
    val dragonBackgroundEnabled: Boolean = true,
    val dragonAccentMode: DragonAccentMode = DragonAccentMode.THEME,
) {
    companion object {
        val DEFAULTS: ThemePreferences = ThemePreferences()
    }
}

/** Ejderha katmanı vurgu rengi: tema paletini izler veya sabit orijinal mavidir. */
enum class DragonAccentMode(val label: String) {
    THEME("Tema Rengi"),
    ORIGINAL_BLUE("Orijinal Mavi"),
}

/** Tercihten karanlık tema çözümü; [systemInDarkTheme] SYSTEM modunda kullanılır. */
fun ThemePreferences.resolvesToDark(systemInDarkTheme: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemInDarkTheme
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}
