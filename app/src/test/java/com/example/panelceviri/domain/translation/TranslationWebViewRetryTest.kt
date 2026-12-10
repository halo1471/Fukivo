package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationWebViewRetryTest {

    @Test
    fun `dogrulama yalnizca gercek engelde ve tek kez istenir`() {
        assertTrue(TranslationWebViewRetry.shouldOfferVerification(0, needsVerification = true))
        assertFalse(TranslationWebViewRetry.shouldOfferVerification(1, needsVerification = true))
        assertFalse(TranslationWebViewRetry.shouldOfferVerification(0, needsVerification = false))
    }

    @Test
    fun `onay sonrasi bir kez yeniden denenir`() {
        assertEquals(1, TranslationWebViewRetry.nextAttempt(0, approved = true))
    }

    @Test
    fun `iptal akisi sonlandirir`() {
        assertNull(TranslationWebViewRetry.nextAttempt(0, approved = false))
    }
}
