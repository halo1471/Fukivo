package com.example.panelceviri.domain.translation

/** Tum ceviri motorlarinin uydugu arayuz. */
interface Translator {
    val engineLabel: String

    /** Bu motor gorsel (kirpilmis baloncuk) girdisini destekliyor mu? */
    val supportsVision: Boolean

    /**
     * Bir sayfayi cevirir. Uygulama SFX/gorsel politikasini uygulayip
     * yalnizca gonderilecek baloncuklari buraya verir.
     */
    suspend fun translate(request: TranslationRequest): TranslationResult
}

/** Testlerde ve onizlemede kullanilan, ag erisimi olmayan motor. */
class FakeTranslator(
    private val transform: (TranslationRequest) -> TranslationResult = { request ->
        TranslationResult(
            bubbles = request.bubbles.map { bubble ->
                TranslationBubbleResult(id = bubble.id, text = "[${bubble.text}]")
            },
        )
    },
    override val engineLabel: String = "Sahte Motor",
    override val supportsVision: Boolean = true,
) : Translator {

    var lastRequest: TranslationRequest? = null
        private set

    var failure: Throwable? = null
        private set

    fun failWith(error: Throwable) {
        failure = error
    }

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        lastRequest = request
        failure?.let { throw it }
        return transform(request)
    }
}
