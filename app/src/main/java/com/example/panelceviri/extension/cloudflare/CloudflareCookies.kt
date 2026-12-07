package com.example.panelceviri.extension.cloudflare

/**
 * `cf_clearance` cerezini degerini disari sizdirmadan inceler.
 *
 * Deger yalnizca karsilastirma icin bellekte tutulur; loglanmaz, ekranda
 * gosterilmez ve Intent ile tasinmaz.
 */
internal object CloudflareCookies {

    const val CLEARANCE_NAME = "cf_clearance"

    /** `"a=1; cf_clearance=xyz"` -> `"xyz"`; yoksa null. */
    fun clearance(rawCookieHeader: String?): String? {
        if (rawCookieHeader.isNullOrBlank()) return null

        return rawCookieHeader
            .split(';')
            .asSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("$CLEARANCE_NAME=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * Cerez var mi ve onceki degerden farkli mi? Eski/bayat bir `cf_clearance`
     * basarili dogrulama sayilmaz.
     */
    fun isFresh(rawCookieHeader: String?, previousClearance: String?): Boolean {
        val current = clearance(rawCookieHeader) ?: return false
        return current != previousClearance
    }
}
