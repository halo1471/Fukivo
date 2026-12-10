package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.Translator
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.OkHttpClient

/** Profil tipine gore uygun ceviri motorunu olusturur. */
@Singleton
class TranslatorFactory @Inject constructor(
    @com.example.panelceviri.di.TranslationHttpClient private val http: OkHttpClient,
    private val webViewController: TranslationWebViewController,
) {

    fun create(profile: EngineProfile): Translator = when (profile.type) {
        TranslationEngineType.OPENAI -> OpenAiTranslator(profile, http)
        TranslationEngineType.GEMINI -> GeminiTranslator(profile, http)
        TranslationEngineType.LOCAL -> LocalTranslator(profile, http)
        TranslationEngineType.GOOGLE_FREE ->
            GoogleFreeTranslator(profile, http, WebViewFallback(webViewController))
        TranslationEngineType.DEEPL_FREE ->
            DeepLFreeTranslator(profile, http, WebViewFallback(webViewController))
        TranslationEngineType.DEEPL_API -> DeepLApiTranslator(profile, http)
        TranslationEngineType.MLKIT_OFFLINE -> MlKitTranslator(profile)
        TranslationEngineType.LIBRE_TRANSLATE -> LibreTranslateTranslator(profile, http)
    }

    private class WebViewFallback(
        private val controller: TranslationWebViewController,
    ) : WebViewTranslationEngine {
        override suspend fun translate(
            site: WebViewSite,
            text: String,
            sourceLanguage: String,
            targetLanguage: String,
        ): String = controller.translate(site, text, sourceLanguage, targetLanguage)
    }
}
