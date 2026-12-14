package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.TranslationErrorClassifier
import com.example.panelceviri.domain.translation.TranslationErrorKind
import java.io.IOException

/** Ceviri motorundan gelen HTTP hatasi. */
class TranslationHttpException(
    val code: Int,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    val kind: TranslationErrorKind get() = TranslationErrorClassifier.classifyHttp(code)
}

/** LLM sohbet tamamlama istemcisi; OpenAI/Gemini/yerel motorlar bunu uygular. */
interface LlmChatClient {
    val engineLabel: String

    /**
     * Tek bir sohbet tamamlama cagrisi yapar ve modelin ham metnini dondurur.
     * [jsonMode] true ise saglayiciya JSON modu bildirilir.
     * [topP] nucleus sampling esigi; [maxTokens] null ise sunucu varsayilani kullanilir.
     */
    suspend fun complete(
        systemPrompt: String,
        userPrompt: String,
        temperature: Float,
        jsonMode: Boolean,
        topP: Float = 0.85f,
        maxTokens: Int? = null,
    ): String
}
