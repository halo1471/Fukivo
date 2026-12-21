package com.example.panelceviri.ui.reader

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationEngineType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTranslateConfirmTest {

    private fun profile(id: String, name: String, enabled: Boolean = true) =
        EngineProfile(id = id, name = name, type = TranslationEngineType.OPENAI, enabled = enabled).toSummary()

    @Test
    fun `onay etiketi her zaman telefon ici aktif motordur`() {
        assertEquals("Telefon içi çeviri · OpenAI", translateConfirmEngineLabel("OpenAI"))
        assertEquals("Telefon içi çeviri · Gemini", translateConfirmEngineLabel("Gemini"))
    }

    @Test
    fun `aktif motor adi yoksa telefon ici ceviri yazar`() {
        assertEquals("Telefon içi çeviri", translateConfirmEngineLabel(null))
        assertEquals("Telefon içi çeviri", translateConfirmEngineLabel(" "))
    }

    @Test
    fun `onay metni kapsam ve motoru birlikte gosterir`() {
        val message = translateConfirmMessage("Telefon içi çeviri · OpenAI")
        assertTrue(message.contains("Aktif sayfa"))
        assertTrue(message.contains("Telefon içi çeviri · OpenAI"))
    }

    @Test
    fun `aktif motor secili etkin profil yoksa ilk etkin profili secer`() {
        val profiles = listOf(
            profile("a", "Kapalı", enabled = false),
            profile("b", "Seçili"),
            profile("c", "Yedek"),
        )
        assertEquals("Seçili", activeTranslationEngineName(profiles, "b"))
        assertEquals("Seçili", activeTranslationEngineName(profiles, "yok"))
        assertEquals("Seçili", activeTranslationEngineName(profiles, "a"))
        assertEquals(
            null,
            activeTranslationEngineName(listOf(profile("x", "Kapalı", enabled = false)), "x"),
        )
    }
}
