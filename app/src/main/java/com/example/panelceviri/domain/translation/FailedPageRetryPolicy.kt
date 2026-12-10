package com.example.panelceviri.domain.translation

/**
 * Bolum sonunda basarisiz sayfalari yeniden deneme politikasi.
 *
 * Ilk turda basarisiz sayfalar akisi bloklamaz. Bolum sonunda yalnizca gecici
 * hatalar (503/429/timeout/ag) en fazla [MAX_EXTRA_ROUNDS] ek tur denenir.
 */
object FailedPageRetryPolicy {

    const val MAX_EXTRA_ROUNDS = 2

    data class PageFailure(
        val pageId: String,
        val error: Throwable,
    )

    data class RetryPlan(
        val pageIds: List<String>,
        val round: Int,
    )

    fun shouldRetry(failure: PageFailure): Boolean =
        TranslationErrorClassifier.isRetryable(failure.error)

    /**
     * Verilen tur icin tekrar denenecek sayfalari sec.
     * [round] 1 tabanli; [MAX_EXTRA_ROUNDS] asilirsa bos plan doner.
     */
    fun planRound(failures: List<PageFailure>, round: Int): RetryPlan {
        if (round > MAX_EXTRA_ROUNDS) return RetryPlan(emptyList(), round)
        val ids = failures.filter { shouldRetry(it) }.map { it.pageId }.distinct()
        return RetryPlan(ids, round)
    }
}
