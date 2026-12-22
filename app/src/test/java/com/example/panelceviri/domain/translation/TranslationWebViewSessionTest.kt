package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationWebViewSessionTest {

    private val google = TranslationWebViewKey("google", "en", "tr")
    private val deepl = TranslationWebViewKey("deepl", "auto", "tr")

    @Test
    fun `ayni motor ve dil cifti sicak plan doner`() {
        var now = 1_000L
        val session = TranslationWebViewSession(clock = { now })

        assertEquals(TranslationWebViewPlan.COLD_LOAD, session.plan(google))
        session.onSuccess(google, "Hello")
        assertEquals("Hello", session.lastRequestedText)

        assertEquals(TranslationWebViewPlan.WARM, session.plan(google))
        assertEquals(
            TranslationWebViewPlan.WARM,
            session.plan(TranslationWebViewKey("google", "en", "tr")),
        )
        assertEquals(
            TranslationWebViewPlan.COLD_LOAD,
            session.plan(TranslationWebViewKey("google", "en", "de")),
        )
        assertEquals(TranslationWebViewPlan.COLD_LOAD, session.plan(deepl))
        now += 1_000L
        assertEquals(TranslationWebViewPlan.WARM, session.plan(google))
    }

    @Test
    fun `sayfa kaybolunca sonraki plan soguk olur`() {
        val session = TranslationWebViewSession(clock = { 5_000L })
        session.onSuccess(google, "Hello", "Merhaba")
        session.onPageLost()

        assertEquals(TranslationWebViewPlan.COLD_LOAD, session.plan(google))
        assertEquals(null, session.currentKey)
        assertEquals(null, session.lastRequestedText)
        assertEquals("Hello", session.lastSuccessfulSourceText)
        assertEquals("Merhaba", session.lastSuccessfulTargetText)
    }

    @Test
    fun `uc dakika bosta kalan oturum birakilir`() {
        var now = 0L
        val session = TranslationWebViewSession(clock = { now })
        session.onSuccess(google)

        now = TranslationWebViewSession.IDLE_TIMEOUT_MS - 1
        assertFalse(session.shouldRelease())
        now = TranslationWebViewSession.IDLE_TIMEOUT_MS
        assertTrue(session.shouldRelease())
    }

    @Test
    fun `bos oturum birakilmaz`() {
        val session = TranslationWebViewSession(clock = { 9_999_999L })
        assertFalse(session.shouldRelease())
    }
}
