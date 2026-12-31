package com.fukivo.app.domain.settings

/** Uygulama arayüz dili; [SYSTEM] cihaz dilini izler. */
enum class AppLanguage(val storageValue: String) {
    SYSTEM("system"),
    EN("en"),
    TR("tr"),
    ES("es"),
    DE("de"),
    RU("ru"),
    FR("fr"),
    PL("pl"),
    PT("pt"),
    ZH_CN("zh-CN"),
    AR("ar"),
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
            FR -> "fr"
            PL -> "pl"
            PT -> "pt"
            ZH_CN -> "zh-CN"
            AR -> "ar"
        }

    companion object {
        val OPTIONS: List<AppLanguage> =
            listOf(SYSTEM, EN, TR, ES, DE, RU, FR, PL, PT, ZH_CN, AR)

        fun fromStorage(raw: String?): AppLanguage =
            OPTIONS.firstOrNull { it.storageValue == raw || it.name == raw } ?: SYSTEM
    }
}
