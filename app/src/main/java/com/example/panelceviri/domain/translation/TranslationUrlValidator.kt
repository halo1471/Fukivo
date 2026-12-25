package com.example.panelceviri.domain.translation

import java.net.URI

/**
 * Ceviri uclari icin adres dogrulama.
 *
 * Kural:
 * - `https://` her zaman serbest.
 * - `http://` yalnizca localhost, loopback, emulator (10.0.2.2), RFC1918 ozel LAN
 *   ve Tailscale/CGNAT (100.64.0.0/10) adresleri icin serbest.
 * - Genel internete `http://` ile cikilamaz.
 * - URL icinde anahtar/parola tasiyan parametreler (`api_key`, `key`, `token`, ...) reddedilir.
 */
object TranslationUrlValidator {

    sealed interface Result {
        data object Allowed : Result
        data class Rejected(val reason: String) : Result
    }

    private val FORBIDDEN_QUERY_PARAMS = setOf(
        "api_key",
        "apikey",
        "key",
        "token",
        "access_token",
        "auth",
        "authorization",
        "password",
        "secret",
    )

    fun validate(rawUrl: String): Result {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return Result.Rejected("Adres bos olamaz.")

        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.Rejected("Adres gecersiz.")

        val scheme = uri.scheme?.lowercase()
            ?: return Result.Rejected("Adres http:// veya https:// ile baslamali.")

        if (scheme != "http" && scheme != "https") {
            return Result.Rejected("Yalnızca http ve https desteklenir.")
        }

        val host = uri.host?.lowercase()
        if (host.isNullOrBlank()) return Result.Rejected("Adresin sunucu adi eksik.")

        val query = uri.rawQuery.orEmpty()
        if (query.isNotBlank() && containsForbiddenParam(query)) {
            return Result.Rejected(
                "Anahtar URL'ye eklenmemeli. Anahtari ayri alana girin.",
            )
        }

        if (scheme == "http" && !isPrivateHost(host)) {
            return Result.Rejected(
                "Genel internet için https:// gerekli. http:// yalnızca yerel ağ adreslerinde kullanılabilir.",
            )
        }

        return Result.Allowed
    }

    /** Verilen ana makine ozel/yerel ag adresi mi? */
    fun isPrivateHost(host: String): Boolean {
        val clean = host.trim()
            .removePrefix("[")
            .removeSuffix("]")
            .substringBefore(':')
            .lowercase()
        if (clean.isEmpty()) return false
        if (clean == "localhost" || clean == "::1" || clean == "0.0.0.0") return true

        val parts = clean.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { part -> part.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false

        val (a, b) = octets[0] to octets[1]
        return when {
            // Loopback
            a == 127 -> true
            // RFC1918 10.0.0.0/8
            a == 10 -> true
            // Emulator host alias
            a == 10 && b == 2 -> true
            // RFC1918 172.16.0.0/12
            a == 172 && b in 16..31 -> true
            // RFC1918 192.168.0.0/16
            a == 192 && b == 168 -> true
            // Tailscale / CGNAT 100.64.0.0/10
            a == 100 && b in 64..127 -> true
            else -> false
        }
    }

    private fun containsForbiddenParam(rawQuery: String): Boolean =
        rawQuery.split('&').any { pair ->
            val name = pair.substringBefore('=').trim().lowercase()
            name in FORBIDDEN_QUERY_PARAMS
        }
}
