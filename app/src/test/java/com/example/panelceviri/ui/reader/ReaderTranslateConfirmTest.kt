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
    fun `koharu tam mod etiketi`() {
        assertEquals(
            "Koharu PC Bridge (Tam Mod)",
            translateConfirmEngineLabel(
                koharuBridgeEnabled = true,
                koharuBridgeFullPipeline = true,
                activeProfileName = "OpenAI",
            ),
        )
    }

    @Test
    fun `koharu kopru acik tam mod kapali etiketi`() {
        assertEquals(
            "Koharu PC Bridge (Algılama + OCR) + Telefon içi çeviri",
            translateConfirmEngineLabel(
                koharuBridgeEnabled = true,
                koharuBridgeFullPipeline = false,
                activeProfileName = null,
            ),
        )
    }

    @Test
    fun `telefon ici ceviri etiketi aktif profili gosterir`() {
        assertEquals(
            "Telefon içi çeviri · Gemini",
            translateConfirmEngineLabel(
                koharuBridgeEnabled = false,
                koharuBridgeFullPipeline = true,
                activeProfileName = "Gemini",
            ),
        )
        assertEquals(
            "Telefon içi çeviri",
            translateConfirmEngineLabel(
                koharuBridgeEnabled = false,
                koharuBridgeFullPipeline = true,
                activeProfileName = " ",
            ),
        )
    }

    @Test
    fun `onay metni kapsam ve motoru birlikte gosterir`() {
        val message = translateConfirmMessage("Koharu PC Bridge (Tam Mod)")
        assertTrue(message.contains("Aktif sayfa"))
        assertTrue(message.contains("Koharu PC Bridge (Tam Mod)"))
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
