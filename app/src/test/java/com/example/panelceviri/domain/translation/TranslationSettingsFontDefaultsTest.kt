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
}
