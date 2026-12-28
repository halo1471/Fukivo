package com.fukivo.app.ml.translation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationWebViewTimerGateTest {

    @Test
    fun `ceviri surerken arka plan timerlari durdurmaz`() {
        val gate = TranslationWebViewTimerGate()

        gate.beginTranslation()

        assertFalse(gate.onBackgrounded())
        assertTrue(gate.endTranslation())
        assertTrue(gate.canReleaseIdle())
    }

    @Test
    fun `ceviri yokken arka plan timerlari durdurur`() {
        val gate = TranslationWebViewTimerGate()

        assertTrue(gate.onBackgrounded())
    }

    @Test
    fun `on planda biten ceviri timerlari durdurmaz`() {
        val gate = TranslationWebViewTimerGate()

        gate.beginTranslation()
        gate.onForegrounded()

        assertFalse(gate.endTranslation())
    }

    @Test
    fun `arka planda baslayan ceviri bitince timerlar durur`() {
        val gate = TranslationWebViewTimerGate()

        assertTrue(gate.onBackgrounded())
        gate.beginTranslation()
        assertFalse(gate.onBackgrounded())
        assertTrue(gate.endTranslation())
    }

    @Test
    fun `aktif ceviri varken bos bırakma engellenir`() {
        val gate = TranslationWebViewTimerGate()

        gate.beginTranslation()
        gate.onBackgrounded()

        assertFalse(gate.canReleaseIdle())
        gate.endTranslation()
        assertTrue(gate.canReleaseIdle())
    }
}
