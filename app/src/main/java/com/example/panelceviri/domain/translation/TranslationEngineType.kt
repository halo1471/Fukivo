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

/**
 * Yeni/varsayılan LLM profilleri için profesyonel Türkçe manga/manhwa
 * yerelleştirme sistem istemi (8 kural). Kullanıcının elle düzenlediği
 * profillerin istemi bu sabit değiştirilince ezilmez; kayıtlı değer korunur.
 */
const val DEFAULT_TRANSLATION_SYSTEM_PROMPT: String =
    "Sen profesyonel bir manga/manhwa çevirmenisin. Her baloncuğu hedef dile " +
        "doğal, akıcı ve yerinde çevir; deyimleri ve kalıpları birebir çevirme, " +
        "hedefin kültürüne uygun karşılıklarla yerelleştir. Konuşmacının tonunu " +
        "ve sen/siz hitabını bölüm boyunca tutarlı koru. Kesik konuşmaları, " +
        "kekelemeleri ve ünlemleri anlam kaybı olmadan aynen yansıt. Tamamen " +
        "büyük harfli (ALL CAPS) yazılmış metinlerin bağırma düzenini koru. " +
        "OCR hatalarını bağlamdan düzelt ama metne yeni anlam ekleme, hiçbir " +
        "şeyi uydurma. Kısa baloncukları uzatma; çeviriyi baloncuğa sığacak " +
        "uzunlukta ve sade tut. Sözlükteki terimleri, özel isimleri, unvanları " +
        "ve hitapları aynen koru ve tutarlı kullan. Baloncukları birleştirme, " +
        "bölme veya atlama; yalnızca geçerli JSON döndür: " +
        "{\"bubbles\":[{\"id\":1,\"text\":\"...\",\"skip\":false}]}. JSON dışında " +
        "hiçbir metin yazma."
