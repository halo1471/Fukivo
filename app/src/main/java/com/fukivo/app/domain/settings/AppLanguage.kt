package com.fukivo.app.domain.settings

/** Uygulama arayüz dili; [SYSTEM] cihaz dilini izler. */
enum class AppLanguage(val storageValue: String) {
    SYSTEM("system"),
    TR("tr"),
    EN("en"),
    ;

    /** Açık seçimde kullanılan BCP 47 kodu; sistem dili için null. */
    val localeTag: String?
        get() = when (this) {
            SYSTEM -> null
            TR -> "tr"
            EN -> "en"
        }

    companion object {
        val OPTIONS: List<AppLanguage> = listOf(SYSTEM, TR, EN)

        fun fromStorage(raw: String?): AppLanguage =
            OPTIONS.firstOrNull { it.storageValue == raw || it.name == raw } ?: SYSTEM
    }
}
