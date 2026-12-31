package com.fukivo.app.domain.translation

/**
 * LLM istemleri icin baglam olusturur.
 *
 * Yapay etiket kullanmaz (`[[PC_B_0]]` gibi). Baloncuklar dogal `\n\n`
 * paragraf ayraclariyla gonderilir; id bilgisi JSON protokolunde tasinir.
 */
object TranslationPromptBuilder {

    const val MAX_PREVIOUS_LINES = 5

    /** Onceki sayfadan en fazla 5 satiri ve seri sozlugunu birlestirir. */
    fun buildUserPrompt(request: TranslationRequest): String {
        val builder = StringBuilder()

        request.seriesTitle?.takeIf { it.isNotBlank() }?.let { title ->
            builder.append("Seri: ").append(title).append('\n')
        }

        builder.append("Kaynak dil: ").append(request.sourceLanguage)
            .append(" | Hedef dil: ")
            .append(TranslationLanguages.promptLabel(request.targetLanguage))
            .append('\n')

        val previous = request.previousLines
            .filter { it.isNotBlank() }
            .takeLast(MAX_PREVIOUS_LINES)
        if (previous.isNotEmpty()) {
            builder.append("\nOnceki sayfanin son cevirileri (baglam icin):\n")
            previous.forEach { builder.append("- ").append(it).append('\n') }
        }

        if (request.glossary.isNotEmpty()) {
            builder.append("\nKarakter/terim sozlugu (aynen kullan):\n")
            request.glossary.entries
                .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                .forEach { (source, target) ->
                    builder.append("- ").append(source).append(" => ").append(target).append('\n')
                }
        }

        val prepared = request.bubbles
            .filter { !it.isSfx || request.includeSfx }
            .map { bubble ->
                TranslationBubble(
                    id = bubble.id,
                    text = TranslationInputPreprocessor.preprocess(bubble.text, request.glossary),
                    isSfx = bubble.isSfx,
                    ocrConfidence = bubble.ocrConfidence,
                    croppedImage = bubble.croppedImage,
                )
            }

        builder.append("\nToplam ").append(prepared.size)
            .append(" baloncuk. Her baloncuk icin id ve ceviriyi koru.\n\n")
        prepared.forEach { bubble ->
            builder.append("id: ").append(bubble.id).append('\n')
            builder.append(bubble.text).append("\n\n")
        }

        return builder.toString().trimEnd()
    }
}
