package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationBubble
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationRequest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeepLFreeTranslatorTest {

    private class FakeWebView(private val failingTexts: Set<String>) : WebViewTranslationEngine {
        var calls = 0

        override suspend fun translate(
            site: WebViewSite,
            text: String,
            sourceLanguage: String,
            targetLanguage: String,
        ): String {
            calls++
            if (text in failingTexts) {
                throw TranslationException(TranslationErrorKind.TRANSIENT, "bos yanit")
            }
            return "cevrilmis: $text"
        }
    }

    private fun translator(webView: FakeWebView) = DeepLFreeTranslator(
        profile = EngineProfile(
            id = "deepl-free",
            name = "DeepL (ücretsiz)",
            type = TranslationEngineType.DEEPL_FREE,
        ),
        http = OkHttpClient(),
        webViewFallback = webView,
    )

    private fun request(vararg entries: Pair<Int, String>) = TranslationRequest(
        bubbles = entries.map { (id, text) -> TranslationBubble(id = id, text = text) },
        sourceLanguage = "en",
        targetLanguage = "tr",
    )

    @Test
    fun `tek baloncuk hatasi digerlerini engellemez`() = runBlocking {
        val webView = FakeWebView(setOf("BAD"))
        val result = translator(webView).translate(
            request(1 to "BAD", 2 to "Hello", 3 to "World"),
        )
        assertEquals(listOf(2, 3), result.bubbles.map { it.id })
        assertEquals(3, webView.calls)
    }

    @Test
    fun `tum baloncuklar hataliyken hata firlatilir`() = runBlocking {
        val webView = FakeWebView(setOf("BAD", "WORSE"))
        var thrown = false
        try {
            translator(webView).translate(request(1 to "BAD", 2 to "WORSE"))
        } catch (expected: TranslationException) {
            thrown = true
        }
        assertTrue(thrown)
    }
}
