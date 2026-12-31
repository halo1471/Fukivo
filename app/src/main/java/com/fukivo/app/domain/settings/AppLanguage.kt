package com.fukivo.app.domain.settings

/** Uygulama arayüz dili; [SYSTEM] cihaz dilini izler. */
enum class AppLanguage(val storageValue: String) {
    SYSTEM("system"),
    EN("en"),
    TR("tr"),
    ES("es"),
    DE("de"),
    RU("ru"),
    ;

    /** Açık seçimde kullanılan BCP 47 kodu; sistem dili için null. */
    val localeTag: String?
        get() = when (this) {
            SYSTEM -> null
            EN -> "en"
            TR -> "tr"
            ES -> "es"
            DE -> "de"
            RU -> "ru"
        }

    companion object {
        val OPTIONS: List<AppLanguage> = listOf(SYSTEM, EN, TR, ES, DE, RU)

        fun fromStorage(raw: String?): AppLanguage =
            OPTIONS.firstOrNull { it.storageValue == raw || it.name == raw } ?: SYSTEM
    }
}
