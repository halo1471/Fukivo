package com.example.panelceviri.domain.reader

/** Okuyucunun karanlık/aydınlık tercihi. [SYSTEM] uygulama temasını izler. */
enum class ReaderThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    /** [systemDark] verildiğinde bu modun karanlık olup olmadığını döndürür. */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}
