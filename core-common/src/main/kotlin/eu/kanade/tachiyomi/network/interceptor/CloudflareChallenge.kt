package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Response

/**
 * Cloudflare challenge yanitini tanir.
 *
 * Tek resmi sinyal `cf-mitigated: challenge` basligidir
 * (https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/detect-response/).
 * `Server` basligi varsa Cloudflare olmalidir; yoksa baslik tek basina yeterlidir.
 *
 * Duz 403/503 yanitlari (erisim engeli, hatali istek vb.) challenge sayilmaz;
 * interceptor bu yanitlara hicbir sekilde karismaz.
 */
internal object CloudflareChallenge {

    private val SERVER_VALUES = setOf("cloudflare", "cloudflare-nginx")

    fun isChallenge(code: Int, cfMitigated: String?, server: String?): Boolean {
        if (code != 403 && code != 503) return false
        if (!cfMitigated.equals(CHALLENGE_HEADER_VALUE, ignoreCase = true)) return false

        val serverValue = server?.lowercase()
        return serverValue == null || serverValue in SERVER_VALUES
    }

    private const val CHALLENGE_HEADER_VALUE = "challenge"
}

internal fun Response.isCloudflareChallenge(): Boolean =
    CloudflareChallenge.isChallenge(code, header("cf-mitigated"), header("Server"))
