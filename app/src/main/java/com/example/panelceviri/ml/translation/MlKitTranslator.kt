package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.Translator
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
            val targetLang = TranslateLanguage.fromLanguageTag(request.targetLanguage)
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
