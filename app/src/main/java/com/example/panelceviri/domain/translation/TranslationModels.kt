package com.example.panelceviri.domain.translation

/** Cevirilecek tek bir baloncuk/paragraf. */
data class TranslationBubble(
    val id: Int,
    val text: String,
    val isSfx: Boolean = false,
    val ocrConfidence: Float = 1f,
    /** Yalnizca kirpilmis baloncuk gorseli; tam sayfa asla. */
    val croppedImage: TranslationImage? = null,
)

/** Kirpilmis baloncuk gorseli (en uzun kenar max 768 px, JPEG %80). */
data class TranslationImage(
    val bytes: ByteArray,
    val mimeType: String = "image/jpeg",
    val width: Int,
    val height: Int,
) {
    init {
        require(width > 0 && height > 0) { "Gorsel boyutu gecersiz." }
    }

    val longestEdge: Int get() = maxOf(width, height)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TranslationImage) return false
        return mimeType == other.mimeType &&
            width == other.width &&
            height == other.height &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

/** Bir sayfanin ceviri istegi. */
data class TranslationRequest(
    val bubbles: List<TranslationBubble>,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "tr",
    val previousLines: List<String> = emptyList(),
    val glossary: Map<String, String> = emptyMap(),
    val seriesTitle: String? = null,
    val includeSfx: Boolean = false,
)

/** Motorun dondurdugu tek baloncuk sonucu. */
data class TranslationBubbleResult(
    val id: Int,
    val text: String,
    val skip: Boolean = false,
)

/** Bir sayfa icin ceviri sonucu. */
data class TranslationResult(
    val bubbles: List<TranslationBubbleResult>,
    val engineLabel: String? = null,
)

/** Sayfa bazli kalici hata. */
class TranslationException(
    val kind: TranslationErrorKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Hata sinifi; tekrar denenebilir mi karari buradan cikar. */
enum class TranslationErrorKind {
    TRANSIENT,
    PERMANENT,
    BLOCKED,
    UNSUPPORTED,
}
