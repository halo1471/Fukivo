package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationSettingsFontDefaultsTest {

    @Test
    fun `yeni varsayilanlar 11 ve 25`() {
        assertEquals(11f, TranslationSettings.DEFAULTS.overlayMinFontSize)
        assertEquals(25f, TranslationSettings.DEFAULTS.overlayMaxFontSize)
    }

    @Test
    fun `eski varsayilan kaydedilmis ayarlar okunurken yukseltilir`() {
        val upgraded = TranslationSettings(overlayMinFontSize = 5.5f, overlayMaxFontSize = 21f)
            .normalized()
        assertEquals(11f, upgraded.overlayMinFontSize)
        assertEquals(25f, upgraded.overlayMaxFontSize)
    }

    @Test
    fun `kullanici ayari ezilmez ancak acil taban 8 uygulanir`() {
        val custom = TranslationSettings(overlayMinFontSize = 6f, overlayMaxFontSize = 21f)
            .normalized()
        assertEquals(8f, custom.overlayMinFontSize)
        assertEquals(21f, custom.overlayMaxFontSize)
    }

    @Test
    fun `custom font seciliyken dosya korunur ve yerlesik fonta gecis calisir`() {
        val custom = TranslationSettings(
            overlayFont = TranslationFont.CUSTOM,
            customFontPath = "/data/user/0/com.example.panelceviri/files/fonts/custom_font.ttf",
            customFontName = "CCWildWords",
        ).normalized()
        assertEquals(TranslationFont.CUSTOM, custom.overlayFont)
        assertEquals("CCWildWords", custom.customFontName)

        val switched = custom.copy(overlayFont = TranslationFont.PATRICK_HAND).normalized()
        assertEquals(TranslationFont.PATRICK_HAND, switched.overlayFont)
        assertEquals(custom.customFontPath, switched.customFontPath)
        assertEquals("CCWildWords", switched.customFontName)

        val back = switched.copy(overlayFont = TranslationFont.CUSTOM).normalized()
        assertEquals(TranslationFont.CUSTOM, back.overlayFont)
        assertEquals(custom.customFontPath, back.customFontPath)
    }

    @Test
    fun `custom font yolu yoksa CUSTOM patrick hande doner`() {
        val broken = TranslationSettings(
            overlayFont = TranslationFont.CUSTOM,
            customFontPath = null,
        ).normalized()
        assertEquals(TranslationFont.PATRICK_HAND, broken.overlayFont)
        assertEquals(null, broken.customFontName)
    }
}
