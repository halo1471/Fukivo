package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationWebViewRetry

/** WebView denemesinin sonucu; Android bagimliligi olmadan test edilebilir. */
internal sealed interface WebViewAttempt {
    data class Success(val text: String) : WebViewAttempt

    data class Failure(
        val kind: TranslationErrorKind,
        val detail: String,
        val needsVerification: Boolean,
    ) : WebViewAttempt
}

/**
 * WebView deneme/doğrulama döngüsü.
 *
 * Başarılı denemenin metni **olduğu gibi** döndürülür; boş string'e düşürülmez
 * ve `withLock`/`withContext` sınırları arasında kaybolmaz. Doğrulama yalnızca
 * motor gerçek bir engel bildirdiğinde ve tek kez istenir.
 */
internal object TranslationWebViewRunner {

    suspend fun run(
        attempt: suspend (attemptIndex: Int) -> WebViewAttempt,
        requestVerification: suspend (detail: String) -> Boolean,
    ): String {
        var attemptIndex = 0
        while (true) {
            when (val outcome = attempt(attemptIndex)) {
                is WebViewAttempt.Success -> return outcome.text
                is WebViewAttempt.Failure -> {
                    if (TranslationWebViewRetry.shouldOfferVerification(
                            attemptIndex,
                            outcome.needsVerification,
                        )
                    ) {
                        val approved = requestVerification(outcome.detail)
                        val next = TranslationWebViewRetry.nextAttempt(attemptIndex, approved)
                        if (next != null) {
                            attemptIndex = next
                            continue
                        }
                        throw TranslationException(
                            TranslationErrorKind.BLOCKED,
                            "Çeviri doğrulaması iptal edildi.",
                        )
                    }
                    throw TranslationException(outcome.kind, outcome.detail)
                }
            }
        }
    }
}
