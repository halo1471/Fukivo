package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.LlmBatchProtocol
import com.example.panelceviri.domain.translation.TranslationBubble
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationErrorClassifier
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationPromptBuilder
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException

/**
 * LLM tabanli motorlar icin ortak toplu ceviri yurutucusu.
 *
 * Akis:
 * 1. Toplu istek JSON modunda gonderilir.
 * 2. Saglayici JSON modunu desteklemiyorsa (HTTP 400) JSON modu kapatilip tekrar denenir.
 * 3. Yanit ```json citlerinden temizlenip ayristirilir.
 * 4. Bozuk JSON'da 2 deneme yapilir; hala basarisizsa baloncuklar tek tek cevrilir.
 * 5. 429/timeout gibi gecici hatalarda exponential backoff uygulanir.
 */
class LlmBatchExecutor(
    private val client: LlmChatClient,
    private val maxAttempts: Int = 3,
    private val baseBackoffMillis: Long = 500,
) {

    suspend fun translate(
        request: TranslationRequest,
        systemPrompt: String,
        temperature: Float,
        topP: Float = 0.85f,
        maxTokens: Int? = null,
    ): TranslationResult {
        val bubbles = request.bubbles.filter { request.includeSfx || !it.isSfx }
        if (bubbles.isEmpty()) {
            return TranslationResult(emptyList(), client.engineLabel)
        }

        val prepared = request.copy(bubbles = bubbles)
        val userPrompt = TranslationPromptBuilder.buildUserPrompt(prepared)
        val expectedIds = bubbles.map { it.id }

        var lastError: Throwable? = null
        repeat(2) {
            try {
                val raw = callWithRetry(systemPrompt, userPrompt, temperature, jsonMode = true, topP = topP, maxTokens = maxTokens)
                val parsed = LlmBatchProtocol.parse(raw, expectedIds)
                if (parsed != null) {
                    return TranslationResult(
                        bubbles = parsed.sortedBy { b -> b.id },
                        engineLabel = client.engineLabel,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (!TranslationErrorClassifier.isRetryable(error)) throw error
                lastError = error
            }
        }

        // Toplu ayristirma basarisiz: her baloncugu tek tek dene.
        val fallback = translateIndividually(prepared, systemPrompt, temperature, topP, maxTokens)
        if (fallback.isNotEmpty()) {
            return TranslationResult(fallback, client.engineLabel)
        }
        throw lastError ?: TranslationException(
            kind = TranslationErrorKind.PERMANENT,
            message = "Çeviri yanıtı ayrıştırılamadı.",
        )
    }

    private suspend fun translateIndividually(
        request: TranslationRequest,
        systemPrompt: String,
        temperature: Float,
        topP: Float = 0.85f,
        maxTokens: Int? = null,
    ): List<TranslationBubbleResult> = request.bubbles.map { bubble ->
        val single = request.copy(bubbles = listOf(bubble))
        val prompt = TranslationPromptBuilder.buildUserPrompt(single)
        runCatching {
            val raw = callWithRetry(systemPrompt, prompt, temperature, jsonMode = false, topP = topP, maxTokens = maxTokens)
            LlmBatchProtocol.parse(raw, listOf(bubble.id))?.firstOrNull()
        }.getOrNull() ?: TranslationBubbleResult(
            id = bubble.id,
            text = com.example.panelceviri.domain.translation.TranslationInputPreprocessor
                .preprocess(bubble.text, request.glossary),
        )
    }

    private suspend fun callWithRetry(
        systemPrompt: String,
        userPrompt: String,
        temperature: Float,
        jsonMode: Boolean,
        topP: Float = 0.85f,
        maxTokens: Int? = null,
    ): String {
        var useJsonMode = jsonMode
        var attempt = 0
        while (true) {
            try {
                return client.complete(systemPrompt, userPrompt, temperature, useJsonMode, topP, maxTokens)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: TranslationHttpException) {
                if (error.code == 400 && useJsonMode) {
                    useJsonMode = false
                    continue
                }
                if (TranslationErrorClassifier.isTransient(error.kind) && attempt < maxAttempts - 1) {
                    delay(backoff(attempt))
                    attempt++
                    continue
                }
                throw error
            } catch (error: Throwable) {
                if (TranslationErrorClassifier.isRetryable(error) && attempt < maxAttempts - 1) {
                    delay(backoff(attempt))
                    attempt++
                    continue
                }
                throw error
            }
        }
    }

    private fun backoff(attempt: Int): Long =
        (baseBackoffMillis * (1L shl attempt.coerceAtMost(4))).coerceAtMost(8_000L)
}
