package com.example.panelceviri.domain.capture

import java.net.URI
import java.net.URL

/**
 * Yakalama sırasında kullanılan URL kuralları. Android framework'üne bağımlı değildir.
 */
object CaptureUrls {

    private val ABSOLUTE_URL = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")
    private val WHITESPACE = Regex("\\s+")

    /** Kullanıcının yazdığı adresi yüklenebilir biçime getirir. */
    fun normalizeInput(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) return ""
        if (value.startsWith("//")) return "https:$value"
        if (ABSOLUTE_URL.matches(value)) return value
        return "https://$value"
    }

    /**
     * [rawUrl] göreli ise [baseUrl] tabanında mutlak hale getirir.
     * `data:` ve `blob:` adresleri olduğu gibi korunur.
     */
    fun absolutize(baseUrl: String, rawUrl: String?): String? {
        val raw = rawUrl
            ?.trim()
            ?.trim('"', '\'')
            ?.takeIf { it.isNotEmpty() && it != "about:blank" }
            ?: return null

        val lower = raw.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("blob:")) return raw
        if (ABSOLUTE_URL.matches(raw) && !raw.startsWith("//")) return raw

        return try {
            URI(baseUrl).resolve(raw).toString()
        } catch (_: Exception) {
            runCatching { URL(URL(baseUrl), raw).toString() }.getOrNull()
        }
    }

    /** `srcset` içinden en büyük genişliği (yoksa en yüksek yoğunluğu) seçer. */
    fun bestFromSrcset(srcset: String?): String? {
        val candidates = parseSrcset(srcset)
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull(
            compareBy<SrcSetCandidate>(
                { it.width ?: -1 },
                { it.density ?: -1.0 },
            ),
        )?.url
    }

    fun parseSrcset(srcset: String?): List<SrcSetCandidate> {
        if (srcset.isNullOrBlank()) return emptyList()
        return srcset.split(',')
            .mapNotNull { part ->
                val pieces = part.trim().split(WHITESPACE, limit = 2)
                val url = pieces.firstOrNull()?.trim().orEmpty()
                if (url.isEmpty()) return@mapNotNull null
                val descriptor = pieces.getOrNull(1)?.trim().orEmpty()
                val width = descriptor.takeIf { it.endsWith("w") }
                    ?.dropLast(1)
                    ?.toIntOrNull()
                val density = descriptor.takeIf { it.endsWith("x") }
                    ?.dropLast(1)
                    ?.toDoubleOrNull()
                SrcSetCandidate(url = url, width = width, density = density)
            }
    }

    /** Sırayı bozmadan tekrarlanan ve boş adresleri eler. */
    fun dedupe(urls: List<String?>): List<String> {
        val seen = LinkedHashSet<String>()
        urls.forEach { raw ->
            val value = raw?.trim().orEmpty()
            if (value.isNotEmpty() && value != "about:blank") seen.add(value)
        }
        return seen.toList()
    }

    /**
     * Doğal boyutu bilinmeyen (0) görseller korunur; bilinen ve [minimum] altında
     * olanlar elenir.
     */
    fun isLargeEnough(width: Int, height: Int, minimum: Int = 300): Boolean =
        width <= 0 || height <= 0 || (width >= minimum && height >= minimum)

    /**
     * Boyut filtresi. Görsel yüklendiyse doğal boyut, yüklenmediyse öznitelik/üst
     * kapsayıcıdan tahmin edilen boyut kullanılır. Hiçbir ölçü yoksa görsel korunur.
     */
    fun passesSizeFilter(
        naturalWidth: Int,
        naturalHeight: Int,
        attributeWidth: Int,
        attributeHeight: Int,
        minimum: Int = 300,
    ): Boolean = when {
        naturalWidth > 0 && naturalHeight > 0 ->
            naturalWidth >= minimum && naturalHeight >= minimum
        attributeWidth > 0 && attributeHeight > 0 ->
            attributeWidth >= minimum && attributeHeight >= minimum
        else -> true
    }

    data class SrcSetCandidate(
        val url: String,
        val width: Int?,
        val density: Double?,
    )
}
