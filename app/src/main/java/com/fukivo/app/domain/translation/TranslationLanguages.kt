package com.fukivo.app.domain.translation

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
        TranslationLanguage("zh-CN", "Çince"),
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
        val canonical = canonicalChineseCode(clean)
        return sourceOptions.firstOrNull { it.code == canonical }?.label ?: clean
    }

    /** DeepL hedef kodu: Basitlestirilmis Cince turevleri `zh` olur. */
    fun deepLTargetCode(code: String): String {
        val clean = code.trim().lowercase().replace('_', '-')
        return when (clean) {
            "zh", "zh-cn", "zh-hans", "zh-sg" -> "zh"
            else -> clean
        }
    }

    /** ML Kit dil etiketi: Cince turevleri `zh` olur. */
    fun mlKitTag(code: String): String {
        val clean = code.trim().lowercase().replace('_', '-')
        return when {
            clean == "zh" || clean.startsWith("zh-") -> "zh"
            else -> clean.substringBefore('-')
        }
    }

    private val ML_KIT_SUPPORTED = setOf(
        "af", "ar", "be", "bg", "bn", "ca", "cs", "cy", "da", "de", "el", "en",
        "eo", "es", "et", "fa", "fi", "fr", "ga", "gl", "gu", "he", "hi", "hr",
        "hu", "id", "is", "it", "ja", "kn", "ko", "lt", "lv", "mk", "mr", "ms",
        "nl", "no", "pl", "pt", "ro", "ru", "sk", "sl", "sq", "sv", "sw", "ta",
        "te", "th", "tl", "tr", "uk", "ur", "vi", "zh",
    )

    fun isMlKitSupported(code: String): Boolean = mlKitTag(code) in ML_KIT_SUPPORTED

    /** LLM isteminde kullanilan acik hedef dil etiketi. */
    fun promptLabel(code: String): String = when {
        deepLTargetCode(code) == "zh" -> "Simplified Chinese (zh-CN)"
        else -> code.trim()
    }

    private fun canonicalChineseCode(code: String): String =
        if (deepLTargetCode(code) == "zh") "zh-CN" else code
}
