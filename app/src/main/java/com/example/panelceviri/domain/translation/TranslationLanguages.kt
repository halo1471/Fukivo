package com.example.panelceviri.domain.translation

/** Ceviri dili; [code] ISO 639-1 benzeri kisa koddur. */
data class TranslationLanguage(
    val code: String,
    val label: String,
)

/** Kaynak/hedef dil listeleri ve etiketleri. */
object TranslationLanguages {

    val AUTO = TranslationLanguage("auto", "Otomatik")

    val ALL: List<TranslationLanguage> = listOf(
        TranslationLanguage("tr", "Türkçe"),
        TranslationLanguage("en", "İngilizce"),
        TranslationLanguage("ko", "Korece"),
        TranslationLanguage("ja", "Japonca"),
        TranslationLanguage("zh", "Çince"),
        TranslationLanguage("es", "İspanyolca"),
        TranslationLanguage("fr", "Fransızca"),
        TranslationLanguage("de", "Almanca"),
        TranslationLanguage("it", "İtalyanca"),
        TranslationLanguage("pt", "Portekizce"),
        TranslationLanguage("ru", "Rusça"),
        TranslationLanguage("ar", "Arapça"),
        TranslationLanguage("id", "Endonezce"),
        TranslationLanguage("th", "Tayca"),
        TranslationLanguage("vi", "Vietnamca"),
        TranslationLanguage("pl", "Lehçe"),
        TranslationLanguage("nl", "Hollandaca"),
        TranslationLanguage("uk", "Ukraynaca"),
        TranslationLanguage("hi", "Hintçe"),
        TranslationLanguage("fa", "Farsça"),
    )

    val sourceOptions: List<TranslationLanguage> = listOf(AUTO) + ALL
    val targetOptions: List<TranslationLanguage> = ALL

    fun label(code: String?): String {
        val clean = code?.trim().orEmpty()
        if (clean.isEmpty()) return AUTO.label
        return sourceOptions.firstOrNull { it.code == clean }?.label ?: clean
    }
}
