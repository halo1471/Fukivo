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

    /** Kullanıcı yanlış dile geçse bile geri dönebilsin diye sabit yerel ad. */
    val nativeName: String
        get() = when (this) {
            SYSTEM -> "System"
            EN -> "English"
            TR -> "Türkçe"
            ES -> "Español"
            DE -> "Deutsch"
            RU -> "Русский"
            FR -> "Français"
            PL -> "Polski"
            PT -> "Português"
            ZH_CN -> "简体中文"
            AR -> "العربية"
        }

    /** Parantez içi kısa kod etiketi. */
    val codeLabel: String
        get() = when (this) {
            SYSTEM -> "AUTO"
            EN -> "EN"
            TR -> "TR"
            ES -> "ES"
            DE -> "DE"
            RU -> "RU"
            FR -> "FR"
            PL -> "PL"
            PT -> "PT"
            ZH_CN -> "ZH-CN"
            AR -> "AR"
        }

    /** Liste satırı: "English (EN)". */
    fun optionLabel(): String = "$nativeName ($codeLabel)"

    companion object {
        val OPTIONS: List<AppLanguage> =
            listOf(SYSTEM, EN, TR, ES, DE, RU, FR, PL, PT, ZH_CN, AR)

        fun fromStorage(raw: String?): AppLanguage =
            OPTIONS.firstOrNull { it.storageValue == raw || it.name == raw } ?: SYSTEM
    }
}
