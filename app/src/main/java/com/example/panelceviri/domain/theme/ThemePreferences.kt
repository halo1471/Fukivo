package com.example.panelceviri.domain.theme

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
) {
    companion object {
        val DEFAULTS: ThemePreferences = ThemePreferences()
    }
}

/** Tercihten karanlık tema çözümü; [systemInDarkTheme] SYSTEM modunda kullanılır. */
fun ThemePreferences.resolvesToDark(systemInDarkTheme: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemInDarkTheme
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}
