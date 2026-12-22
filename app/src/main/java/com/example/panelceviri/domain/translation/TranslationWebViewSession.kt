package com.example.panelceviri.domain.translation

/**
 * Gizli WebView'da hangi motorun ve dil çiftinin yüklü olduğunu izleyen saf
 * oturum durumu.
 *
 * Amaç: aynı motor + aynı dil çiftinde her çeviri çağrısında tüm siteyi
 * `loadUrl` ile sıfırdan yüklememek. Oturum yalnızca "sayfa hazır mı" bilgisini
 * tutar; **metin önbelleği değildir**. Aynı metin tekrar gelse bile DOM
 * temizle/yaz/oku akışı gerçekten çalışır.
 */
data class TranslationWebViewKey(
    val site: String,
    val sourceLanguage: String,
    val targetLanguage: String,
)

enum class TranslationWebViewPlan {
    /** Sayfa yüklü değil veya dil çifti değişti: `loadUrl` gerekir. */
    COLD_LOAD,

    /** Aynı site + dil çifti yüklü: yalnızca DOM'a yaz ve oku. */
    WARM,
}

class TranslationWebViewSession(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idleTimeoutMs: Long = IDLE_TIMEOUT_MS,
) {

    private var loadedKey: TranslationWebViewKey? = null
    private var lastUsedAt: Long = 0L

    /**
     * Son başarılı çevirinin kaynak metni. Yalnızca "aynı metin yeniden
     * istendi" durumunu ayırt etmek için tutulur; çeviri önbelleği değildir.
     * DOM her çağrıda temizlenip yeniden yazılır.
     */
    private var lastSourceText: String? = null

    /**
     * Önceki başarılı isteğin hedef çıktısı. Sayfa kaybolsa bile bellekte kalır:
     * WebView eski DOM çıktısını geri getirirse aynı değer asla yeni çeviri
     * sayılmaz.
     */
    private var completedSourceText: String? = null
    private var completedTargetText: String? = null

    val currentKey: TranslationWebViewKey?
        get() = loadedKey

    val lastRequestedText: String?
        get() = lastSourceText

    /** Son başarılı isteğin kaynak/hedef çifti; oturum sayfası kaybolunca da korunur. */
    val lastSuccessfulSourceText: String?
        get() = completedSourceText

    val lastSuccessfulTargetText: String?
        get() = completedTargetText

    /** İstenen iş için tam yükleme mi, sıcak oturum mu gerekiyor? */
    fun plan(requested: TranslationWebViewKey): TranslationWebViewPlan {
        val current = loadedKey
        return if (current != null && current == requested) {
            TranslationWebViewPlan.WARM
        } else {
            TranslationWebViewPlan.COLD_LOAD
        }
    }

    /** Başarılı çeviri sonrası sayfanın hâlâ doğru dil çiftinde olduğunu işaretler. */
    fun onSuccess(
        requested: TranslationWebViewKey,
        sourceText: String? = null,
        targetText: String? = null,
    ) {
        loadedKey = requested
        lastSourceText = sourceText
        if (!sourceText.isNullOrBlank() && !targetText.isNullOrBlank()) {
            completedSourceText = sourceText
            completedTargetText = targetText
        }
        lastUsedAt = clock()
    }

    /** Sayfa kayboldu/geçersizleşti; sonraki çağrı tam yükleme yapar. */
    fun onPageLost() {
        loadedKey = null
        lastSourceText = null
        lastUsedAt = 0L
    }

    /** Bellek için WebView boşaltılmalı mı? (varsayılan 3 dk boşta) */
    fun shouldRelease(): Boolean {
        if (loadedKey == null) return false
        return clock() - lastUsedAt >= idleTimeoutMs
    }

    companion object {
        const val IDLE_TIMEOUT_MS: Long = 3 * 60 * 1000L
    }
}
