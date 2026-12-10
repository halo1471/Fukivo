package com.example.panelceviri.domain.translation

/** Desteklenen ceviri motoru tipleri. */
enum class TranslationEngineType(val label: String) {
    OPENAI("OpenAI uyumlu"),
    GEMINI("Gemini"),
    LOCAL("Yerel LLM"),
    GOOGLE_FREE("Google (ücretsiz)"),
    DEEPL_FREE("DeepL (WebView)"),
    DEEPL_API("DeepL API"),
    MLKIT_OFFLINE("ML Kit (çevrimdışı)"),
    LIBRE_TRANSLATE("LibreTranslate"),
    ;

    val isLlm: Boolean get() = this == OPENAI || this == GEMINI || this == LOCAL

    val supportsVisionOption: Boolean get() = isLlm

    fun defaultBaseUrl(): String = when (this) {
        OPENAI -> "https://api.openai.com/v1"
        GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
        LOCAL -> "http://10.0.2.2:11434"
        GOOGLE_FREE -> "https://translate.googleapis.com"
        DEEPL_FREE -> "https://www.deepl.com/tr/translator"
        DEEPL_API -> "https://api-free.deepl.com"
        MLKIT_OFFLINE -> ""
        LIBRE_TRANSLATE -> "https://libretranslate.com"
    }

    fun defaultModel(): String = when (this) {
        OPENAI -> "gpt-4o-mini"
        GEMINI -> "gemini-1.5-flash"
        LOCAL -> "llama3.1"
        else -> ""
    }

    /** Kullanici tarafindan sunucu adresi girilebilen tipler. */
    fun usesBaseUrl(): Boolean = when (this) {
        GOOGLE_FREE, DEEPL_FREE, MLKIT_OFFLINE -> false
        else -> true
    }
}

/** Yerel LLM sunucu protokolu. */
enum class LocalApiMode(val label: String) {
    OPENAI_COMPATIBLE("OpenAI uyumlu (/v1/chat/completions)"),
    OLLAMA("Ollama (/api/chat)"),
}

const val DEFAULT_TRANSLATION_SYSTEM_PROMPT: String =
    "You are a professional manhwa translator. Translate every bubble faithfully " +
        "into the requested target language. Keep character names, honorifics and " +
        "titles consistent with the glossary. Do not merge, split or invent bubbles. " +
        "Return only valid JSON in the form " +
        "{\"bubbles\":[{\"id\":1,\"text\":\"...\",\"skip\":false}]}."
