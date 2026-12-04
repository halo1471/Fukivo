package com.example.panelceviri.data.download

/**
 * Referer davranışı: `noReferrer` ise hiç gönderilmez, değilse sayfa URL'si
 * gönderilir. 401/403 alındığında bir kez ters çevrilip yeniden denenir.
 * Saf tutulur; birim testi kolaydır.
 */
data class DownloadHeaderPlan(
    val includeReferer: Boolean,
) {
    fun flip(): DownloadHeaderPlan = copy(includeReferer = !includeReferer)
}

object DownloadHeaders {

    const val ACCEPT_VALUE = "image/avif,image/webp,image/*,*/*"

    fun initial(noReferrer: Boolean): DownloadHeaderPlan =
        DownloadHeaderPlan(includeReferer = !noReferrer)

    fun afterAuthFailure(plan: DownloadHeaderPlan): DownloadHeaderPlan = plan.flip()

    fun build(
        plan: DownloadHeaderPlan,
        pageUrl: String,
        userAgent: String,
        cookie: String?,
    ): Map<String, String> = buildMap {
        put("Accept", ACCEPT_VALUE)
        if (plan.includeReferer && pageUrl.isNotBlank()) {
            put("Referer", pageUrl)
        }
        if (userAgent.isNotBlank()) {
            put("User-Agent", userAgent)
        }
        if (!cookie.isNullOrBlank()) {
            put("Cookie", cookie)
        }
        // Origin bilerek gönderilmez.
    }
}
