package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.GoogleHttpCooldown
import com.example.panelceviri.domain.translation.TranslationBubble
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationRequest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoogleFreeTranslatorTest {

    @Before
    fun setUp() {
        GoogleHttpCooldown.clear()
    }

    @After
    fun tearDown() {
        GoogleHttpCooldown.clear()
    }

    @Test
    fun `tum http uclari 429 ise sonraki baloncuk dogrudan webview kullanir`() = runBlocking {
        var httpCalls = 0
        val webView = FakeWebView("Merhaba")
        val translator = GoogleFreeTranslator(
            profile = profile(),
            http = OkHttpClient(),
            webViewFallback = webView,
            executeHttp = {
                httpCalls++
                throw TranslationHttpException(429, "429")
            },
        )

        val result = translator.translate(
            TranslationRequest(
                bubbles = listOf(
                    TranslationBubble(id = 1, text = "Hello"),
                    TranslationBubble(id = 2, text = "How are you?"),
                ),
                sourceLanguage = "en",
                targetLanguage = "tr",
            ),
        )

        // 5 varyant × 2 host = 10 istek yalnızca ilk baloncukta denenir.
        assertEquals(10, httpCalls)
        assertEquals(listOf("Merhaba", "Merhaba"), result.bubbles.map { it.text })
        assertEquals(2, webView.calls)
        assertTrue(GoogleHttpCooldown.isActive())
    }

    @Test
    fun `soguma aktifken http hic denenmez`() = runBlocking {
        GoogleHttpCooldown.recordRateLimit()
        var httpCalls = 0
        val webView = FakeWebView("Merhaba")
        val translator = GoogleFreeTranslator(
            profile = profile(),
            http = OkHttpClient(),
            webViewFallback = webView,
            executeHttp = {
                httpCalls++
                "[]"
            },
        )

        val result = translator.translate(
            TranslationRequest(
                bubbles = listOf(TranslationBubble(id = 1, text = "Hello")),
                sourceLanguage = "en",
                targetLanguage = "tr",
            ),
        )

        assertEquals(0, httpCalls)
        assertEquals("Merhaba", result.bubbles.single().text)
        assertEquals(1, webView.calls)
    }

    private fun profile() = EngineProfile(
        id = "google-free",
        name = "Google (ücretsiz)",
        type = TranslationEngineType.GOOGLE_FREE,
    )

    private class FakeWebView(private val answer: String) : WebViewTranslationEngine {
        var calls = 0

        override suspend fun translate(
            site: WebViewSite,
            text: String,
            sourceLanguage: String,
            targetLanguage: String,
        ): String {
            calls++
            return answer
        }
    }
}
