package eu.kanade.tachiyomi.network

import java.io.IOException

/**
 * Cloudflare challenge doğrulaması gerektiren ya da doğrulama sonrasında site
 * tarafından yine reddedilen istek.
 *
 * Düz `HTTP 403/503` yanıtlarından ayrılması için tiplenmiştir: arayüz yalnızca
 * bu istisna (veya sarmalayan bir [IOException]'ın nedeni) gördüğünde
 * "Tarayıcıda doğrula" aksiyonunu gösterir.
 */
class CloudflareChallengeException(message: String) : IOException(message)
