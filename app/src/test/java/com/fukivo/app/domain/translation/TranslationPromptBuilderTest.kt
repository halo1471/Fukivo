package com.fukivo.app.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationPromptBuilderTest {

    @Test
    fun `onceki son bes satir ve sozluk isteme eklenir`() {
        val request = TranslationRequest(
            bubbles = listOf(TranslationBubble(1, "Hello")),
            sourceLanguage = "en",
            targetLanguage = "tr",
            previousLines = listOf("a", "b", "c", "d", "e", "f"),
            glossary = mapOf("dokja" to "Dokja"),
            seriesTitle = "Test Serisi",
        )
        val prompt = TranslationPromptBuilder.buildUserPrompt(request)
        assertTrue(prompt.contains("Test Serisi"))
        assertTrue(prompt.contains("Dokja"))
        assertTrue(prompt.contains("- e"))
        assertTrue(prompt.contains("- f"))
        assertEquals(false, prompt.contains("- a"))
    }

    @Test
    fun `yapay etiket kullanilmaz`() {
        val request = TranslationRequest(bubbles = listOf(TranslationBubble(1, "Hello")))
        val prompt = TranslationPromptBuilder.buildUserPrompt(request)
        assertEquals(false, prompt.contains("[[PC_B_"))
    }

    @Test
    fun `zh-CN hedefi acik etiketle ve DeepL ile ML Kit kodlarina eslenir`() {
        val request = TranslationRequest(
            bubbles = listOf(TranslationBubble(1, "Hello")),
            targetLanguage = "zh-CN",
        )
        val prompt = TranslationPromptBuilder.buildUserPrompt(request)
        assertTrue(prompt.contains("Simplified Chinese (zh-CN)"))
        assertEquals("zh", TranslationLanguages.deepLTargetCode("zh-CN"))
        assertEquals("zh", TranslationLanguages.deepLTargetCode("zh-Hans"))
        assertEquals("zh", TranslationLanguages.mlKitTag("zh-CN"))
        assertEquals("zh", TranslationLanguages.mlKitTag("zh-Hans"))
        assertTrue(TranslationLanguages.isMlKitSupported("zh-CN"))
        assertEquals(false, TranslationLanguages.isMlKitSupported("xx-YY"))
    }

    @Test
    fun `sfx kapaliyken isteme girmez`() {
        val request = TranslationRequest(
            bubbles = listOf(
                TranslationBubble(1, "Hello"),
                TranslationBubble(2, "BOOM", isSfx = true),
            ),
            includeSfx = false,
        )
        val prompt = TranslationPromptBuilder.buildUserPrompt(request)
        assertEquals(false, prompt.contains("BOOM"))
    }
}
