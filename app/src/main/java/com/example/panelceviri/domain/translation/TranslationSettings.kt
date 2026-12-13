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
    val autoRetryFailedPagesAtEnd: Boolean = true,
    /** Okuyucudaki canlı otomatik çeviri; kullanıcı açmadıkça kapalıdır. */
    val liveAutoTranslate: Boolean = false,
    val imageSendingEnabled: Boolean = false,
    val imageSendingConsent: Boolean = false,
    val overlayFont: TranslationFont = TranslationFont.PATRICK_HAND,
    val overlayFontSize: Float = 16f,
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
        return copy(
            activeProfileId = activeProfileId?.trim()?.takeIf { it.isNotEmpty() },
            mode = cleanMode,
            sourceLanguage = cleanSource,
            targetLanguage = cleanTarget,
            replaceSfx = replaceSfx && translateSfx,
            overlayFontSize = overlayFontSize.coerceIn(10f, 32f),
        )
    }

    companion object {
        val DEFAULTS: TranslationSettings = TranslationSettings()
    }
}
