package com.example.panelceviri.domain.translation

/**
 * Google ücretsiz HTTP uçları kısa sürede tekrar tekrar 429/403 döndüğünde
 * gereksiz denemeleri engelleyen soğuma.
 *
 * Tüm uçlar (`at`, `gtx`, `dict-chrome-ex`, `tw-ob`, `webapp`) hız sınırına
 * takıldıysa 5 dakika boyunca HTTP hiç denenmez; doğrudan sıcak WebView'a
 * geçilir. Böylece her baloncukta ölü uçların 10 isteği beklenmez.
 */
object GoogleHttpCooldown {

    const val COOLDOWN_MS: Long = 5 * 60 * 1000L

    @Volatile
    private var blockedUntil: Long = 0L

    fun isActive(now: Long = System.currentTimeMillis()): Boolean = now < blockedUntil

    fun remainingMillis(now: Long = System.currentTimeMillis()): Long =
        (blockedUntil - now).coerceAtLeast(0L)

    fun remainingSeconds(now: Long = System.currentTimeMillis()): Long =
        (remainingMillis(now) + 999L) / 1000L

    /** Tüm HTTP varyantları 429/403 ile düştü. */
    fun recordRateLimit(now: Long = System.currentTimeMillis()) {
        blockedUntil = now + COOLDOWN_MS
    }

    /** Bir HTTP isteği başarılı oldu; soğuma gerekmiyor. */
    fun clear() {
        blockedUntil = 0L
    }
}
