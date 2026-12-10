package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SfxPolicyTest {

    private val sfx = TranslationBubble(1, "BOOM", isSfx = true)
    private val dialog = TranslationBubble(2, "Hello")

    @Test
    fun `kapaliyken sfx hic gonderilmez`() {
        val result = SfxPolicy.filter(listOf(sfx, dialog), TranslationSettings(translateSfx = false))
        assertEquals(listOf(dialog), result)
    }

    @Test
    fun `acikken sfx gonderilir`() {
        val result = SfxPolicy.filter(listOf(sfx, dialog), TranslationSettings(translateSfx = true))
        assertEquals(listOf(sfx, dialog), result)
    }

    @Test
    fun `sil secenegi yalnizca sfx acikken gecerli`() {
        assertFalse(SfxPolicy.shouldRemoveOriginal(TranslationSettings(translateSfx = false, replaceSfx = true)))
        assertTrue(SfxPolicy.shouldRemoveOriginal(TranslationSettings(translateSfx = true, replaceSfx = true)))
    }
}
