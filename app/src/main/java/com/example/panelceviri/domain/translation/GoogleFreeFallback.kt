package com.example.panelceviri.domain.translation

/**
 * Google ucretsiz cevirisinde deneme sirasi.
 *
 * `at` istemcisi bu aglarda 429/403 almayan tek varyant oldugu icin basta
 * denenir. Ardindan `gtx` -> `dict-chrome-ex` -> `tw-ob` -> `webapp` gelir;
 * biri basarili olursa digerlerine gecilmez. Hepsi basarisizsa WebView
 * yedegine dusulur.
 */
object GoogleFreeFallback {

    val ORDER: List<String> = listOf("at", "gtx", "dict-chrome-ex", "tw-ob", "webapp")

    data class Attempt<T>(val variant: String, val value: T)

    /**
     * [attempt] her varyant icin calisir; `null` basarisizlik demektir.
     * Ilk basarili degeri dondurur, hepsi basarisizsa `null`.
     */
    suspend fun <T : Any> runFirstSuccess(
        attempt: suspend (variant: String) -> T?,
    ): Attempt<T>? {
        for (variant in ORDER) {
            val value = runCatching { attempt(variant) }.getOrNull() ?: continue
            return Attempt(variant, value)
        }
        return null
    }
}
