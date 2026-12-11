package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationWebViewRunnerTest {

    @Test
    fun `basarili deneme gercek metni aynen dondurur`() = runBlocking {
        val result = TranslationWebViewRunner.run(
            attempt = { WebViewAttempt.Success("Merhaba, nasılsın?") },
            requestVerification = { false },
        )
        assertEquals("Merhaba, nasılsın?", result)
        assertTrue(result.isNotBlank())
    }

    @Test
    fun `dogrulama istemeyen hata aynen iletilir`() = runBlocking {
        var caught: TranslationException? = null
        try {
            TranslationWebViewRunner.run(
                attempt = {
                    WebViewAttempt.Failure(
                        TranslationErrorKind.TRANSIENT,
                        "zaman aşımı",
                        needsVerification = false,
                    )
                },
                requestVerification = { false },
            )
        } catch (error: TranslationException) {
            caught = error
        }
        assertEquals("zaman aşımı", caught?.message)
        assertEquals(TranslationErrorKind.TRANSIENT, caught?.kind)
    }

    @Test
    fun `onaylanan dogrulama sonrasi bir kez yeniden denenir`() = runBlocking {
        val calls = mutableListOf<Int>()
        val result = TranslationWebViewRunner.run(
            attempt = { index ->
                calls += index
                if (index == 0) {
                    WebViewAttempt.Failure(
                        TranslationErrorKind.BLOCKED,
                        "captcha",
                        needsVerification = true,
                    )
                } else {
                    WebViewAttempt.Success("Merhaba")
                }
            },
            requestVerification = { true },
        )
        assertEquals("Merhaba", result)
        assertEquals(listOf(0, 1), calls)
    }

    @Test
    fun `dogrulama reddedilirse iptal hatasi doner`() = runBlocking {
        var caught: TranslationException? = null
        try {
            TranslationWebViewRunner.run(
                attempt = {
                    WebViewAttempt.Failure(
                        TranslationErrorKind.BLOCKED,
                        "captcha",
                        needsVerification = true,
                    )
                },
                requestVerification = { false },
            )
        } catch (error: TranslationException) {
            caught = error
        }
        assertEquals(TranslationErrorKind.BLOCKED, caught?.kind)
        assertEquals("Çeviri doğrulaması iptal edildi.", caught?.message)
    }
}
