package com.example.panelceviri.domain.translation

/** Ceviri modu. Gorsel modlar varsayilan olarak kapalidir. */
enum class TranslationMode(val label: String) {
    TEXT_ONLY("Yalnız metin"),
    IMAGE_AND_TEXT("Görsel + metin"),
    AUTO_FALLBACK("Otomatik (düşük OCR güveninde görsel)"),
    ;
}

/** Ceviri katmani yazi tipi. */
enum class TranslationFont(val label: String) {
    PATRICK_HAND("Patrick Hand"),
    DEFAULT("Varsayılan"),
    SANS_SERIF("Sans serif"),
    SERIF("Serif"),
    MONOSPACE("Monospace"),
    COMIC_RELIEF("Comic Relief"),
    BALSAMIQ_SANS("Balsamiq Sans"),
    ITIM("Itim"),
    ;
}

/** Ceviri, gizlilik, SFX ve tekrar deneme tercihleri. */
data class TranslationSettings(
    val activeProfileId: String? = null,
    val mode: TranslationMode = TranslationMode.TEXT_ONLY,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "tr",
    val translateSfx: Boolean = false,
    val replaceSfx: Boolean = false,
    /** Baloncuk dışı serbest yazıları (text_free) çevir; varsayılan kapalı. */
    val translateFreeText: Boolean = false,
    val autoRetryFailedPagesAtEnd: Boolean = true,
    /** Okuyucudaki canlı otomatik çeviri; kullanıcı açmadıkça kapalıdır. */
    val liveAutoTranslate: Boolean = false,
    val imageSendingEnabled: Boolean = false,
    val imageSendingConsent: Boolean = false,
    val overlayFont: TranslationFont = TranslationFont.PATRICK_HAND,
    /** Yerleştirme noktasının otomatik alt sınırı (sp). */
    val overlayMinFontSize: Float = 11f,
    /** Yerleştirme noktasının otomatik üst sınırı (sp); her zaman min <= max. */
    val overlayMaxFontSize: Float = 25f,
    /** Kullanıcının SAF ile yüklediği özel font dosyasının yolu (cihaza özel). */
    val customFontPath: String? = null,
) {

    fun normalized(): TranslationSettings {
        val cleanSource = sourceLanguage.trim().ifBlank { "auto" }
        val cleanTarget = targetLanguage.trim().ifBlank { "tr" }.let {
            if (it == "auto") "tr" else it
        }
        val cleanMode = when {
            !imageSendingEnabled || !imageSendingConsent -> TranslationMode.TEXT_ONLY
            else -> mode
        }
        // Eski varsayılanlar (min<=5.5 ve max==21) kayıtsız yükseltilir;
        // kullanıcı ayarı sıfırlamadan yeni punto sınırlarını görür.
        val upgradedMin = if (overlayMinFontSize <= 5.5f && overlayMaxFontSize == 21f) {
            11f
        } else {
            overlayMinFontSize
        }
        val upgradedMax = if (overlayMinFontSize <= 5.5f && overlayMaxFontSize == 21f) {
            25f
        } else {
            overlayMaxFontSize
        }
        val cleanMinFontSize = upgradedMin.coerceIn(8f, 32f)
        val cleanMaxFontSize = upgradedMax.coerceIn(cleanMinFontSize, 32f)
        return copy(
            customFontPath = customFontPath?.trim()?.takeIf { it.isNotEmpty() },
            activeProfileId = activeProfileId?.trim()?.takeIf { it.isNotEmpty() },
            mode = cleanMode,
            sourceLanguage = cleanSource,
            targetLanguage = cleanTarget,
            replaceSfx = replaceSfx && translateSfx,
            overlayMinFontSize = cleanMinFontSize,
            overlayMaxFontSize = cleanMaxFontSize,
        )
    }

    companion object {
        val DEFAULTS: TranslationSettings = TranslationSettings()
    }
}
