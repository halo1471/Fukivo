package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailedPageRetryPolicyTest {

    @Test
    fun `gecici hatalar tekrar denenir kalici hatalar denenmez`() {
        val transient = FailedPageRetryPolicy.PageFailure(
            "p1",
            TranslationException(TranslationErrorKind.TRANSIENT, "503"),
        )
        val permanent = FailedPageRetryPolicy.PageFailure(
            "p2",
            TranslationException(TranslationErrorKind.PERMANENT, "400"),
        )
        assertTrue(FailedPageRetryPolicy.shouldRetry(transient))
        assertFalse(FailedPageRetryPolicy.shouldRetry(permanent))
    }

    @Test
    fun `en fazla iki ek tur planlanir`() {
        val failures = listOf(
            FailedPageRetryPolicy.PageFailure(
                "p1",
                TranslationException(TranslationErrorKind.TRANSIENT, "timeout"),
            ),
        )
        assertEquals(listOf("p1"), FailedPageRetryPolicy.planRound(failures, round = 1).pageIds)
        assertEquals(listOf("p1"), FailedPageRetryPolicy.planRound(failures, round = 2).pageIds)
        assertTrue(FailedPageRetryPolicy.planRound(failures, round = 3).pageIds.isEmpty())
    }

    @Test
    fun `gecici http kodlari siniflandirilir`() {
        assertEquals(TranslationErrorKind.TRANSIENT, TranslationErrorClassifier.classifyHttp(503))
        assertEquals(TranslationErrorKind.TRANSIENT, TranslationErrorClassifier.classifyHttp(429))
        assertEquals(TranslationErrorKind.TRANSIENT, TranslationErrorClassifier.classifyHttp(408))
        assertEquals(TranslationErrorKind.PERMANENT, TranslationErrorClassifier.classifyHttp(400))
        assertEquals(TranslationErrorKind.PERMANENT, TranslationErrorClassifier.classifyHttp(401))
    }
}
