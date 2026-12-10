package com.example.panelceviri.domain.translation

/**
 * WebView tabanlı ücretsiz motorlarda doğrulama (challenge) sonrası
 * yeniden deneme politikası.
 *
 * Doğrulama yalnızca motor gerçekten engel bildirdiğinde istenir ve
 * kullanıcı onayladığında çeviri aynı WebView üzerinde **bir kez** baştan
 * denenir. İkinci başarısızlıkta tekrar doğrulama istenmez; hata raporlanır.
 */
object TranslationWebViewRetry {

    const val MAX_VERIFICATION_ATTEMPTS = 1

    /** Bu başarısızlıkta doğrulama ekranı gösterilmeli mi? */
    fun shouldOfferVerification(attempt: Int, needsVerification: Boolean): Boolean =
        needsVerification && attempt < MAX_VERIFICATION_ATTEMPTS

    /**
     * Kullanıcı kararı sonrası sıradaki deneme numarası.
     * `null` ise akış iptal edilir.
     */
    fun nextAttempt(attempt: Int, approved: Boolean): Int? =
        if (approved) attempt + 1 else null
}
