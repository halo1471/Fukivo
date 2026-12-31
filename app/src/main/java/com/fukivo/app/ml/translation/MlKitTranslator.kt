package com.fukivo.app.ml.translation

import com.fukivo.app.domain.translation.EngineProfile
import com.fukivo.app.domain.translation.TranslationBubbleResult
import com.fukivo.app.domain.translation.TranslationErrorKind
import com.fukivo.app.domain.translation.TranslationException
import com.fukivo.app.domain.translation.TranslationRequest
import com.fukivo.app.domain.translation.TranslationResult
import com.fukivo.app.domain.translation.Translator
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ML Kit cevrimdisi motoru.
 *
 * Kaynak dil otomatik olamaz; cihazda ilgili dil paketi yoksa hata verir.
 */
class MlKitTranslator(
    private val profile: EngineProfile,
) : Translator {

    override val engineLabel: String = profile.name
    override val supportsVision: Boolean = false

    override suspend fun translate(request: TranslationRequest): TranslationResult =
        withContext(Dispatchers.Default) {
            val sourceCode = request.sourceLanguage
            if (sourceCode == "auto" || sourceCode.isBlank()) {
                throw TranslationException(
                    TranslationErrorKind.UNSUPPORTED,
                    "ML Kit çevrimdışı motoru otomatik kaynak dil desteklemez. Kaynak dili seçin.",
                )
            }
            val sourceLang = TranslateLanguage.fromLanguageTag(sourceCode)
                ?: throw TranslationException(
                    TranslationErrorKind.UNSUPPORTED,
                    "ML Kit bu kaynak dili desteklemiyor: $sourceCode",
                )
            val targetCode = com.fukivo.app.domain.translation.TranslationLanguages
                .mlKitTag(request.targetLanguage)
            val targetLang = TranslateLanguage.fromLanguageTag(targetCode)
                ?: throw TranslationException(
                    TranslationErrorKind.UNSUPPORTED,
                    "ML Kit bu hedef dili desteklemiyor: ${request.targetLanguage}",
                )

            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceLang)
                .setTargetLanguage(targetLang)
                .build()
            val translator = Translation.getClient(options)
            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitTask()
                val bubbles = request.bubbles.filter { request.includeSfx || !it.isSfx }
                val results = bubbles.map { bubble ->
                    val text = runCatching { translator.translate(bubble.text).awaitTask() }
                        .getOrElse { error ->
                            throw TranslationException(
                                TranslationErrorKind.TRANSIENT,
                                "ML Kit çevirisi başarısız: ${error.message}",
                                error,
                            )
                        }
                    TranslationBubbleResult(id = bubble.id, text = text)
                }
                TranslationResult(results, engineLabel)
            } finally {
                translator.close()
            }
        }
}
