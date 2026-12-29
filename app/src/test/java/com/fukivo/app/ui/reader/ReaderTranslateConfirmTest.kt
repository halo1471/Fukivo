package com.fukivo.app.ui.reader

import com.fukivo.app.domain.translation.EngineProfile
import com.fukivo.app.domain.translation.TranslationEngineType
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTranslateConfirmTest {

    private fun profile(id: String, name: String, enabled: Boolean = true) =
        EngineProfile(id = id, name = name, type = TranslationEngineType.OPENAI, enabled = enabled).toSummary()

    @Test
    fun `onay etiketi her zaman telefon ici aktif motordur`() {
        val format = "Telefon içi çeviri · %1\$s"
        assertEquals(
            "Telefon içi çeviri · OpenAI",
            translateConfirmEngineLabel("Telefon içi çeviri", "OpenAI", format),
        )
        assertEquals(
            "Telefon içi çeviri · Gemini",
            translateConfirmEngineLabel("Telefon içi çeviri", "Gemini", format),
        )
    }

    @Test
    fun `aktif motor adi yoksa telefon ici ceviri yazar`() {
        val format = "Telefon içi çeviri · %1\$s"
        assertEquals("Telefon içi çeviri", translateConfirmEngineLabel("Telefon içi çeviri", null, format))
        assertEquals("Telefon içi çeviri", translateConfirmEngineLabel("Telefon içi çeviri", " ", format))
    }

    @Test
    fun `onay etiketi yerellestirilmis formatla uretilir`() {
        assertEquals(
            "On-device translation · OpenAI",
            translateConfirmEngineLabel(
                "On-device translation",
                "OpenAI",
                "On-device translation · %1\$s",
            ),
        )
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
