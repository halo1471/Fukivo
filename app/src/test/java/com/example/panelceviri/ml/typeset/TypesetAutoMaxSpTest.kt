package com.example.panelceviri.ml.typeset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aşama 13 punto bandı: sert üst tavan (sayfa genişliğinin %4.5'i) ve yumuşak
 * alt taban (%2.6). Eski davranışta `maxLineHeightPx` uzun bir satırda dev
 * pankart yazısı üretiyordu (Sayfa 23); artık tavan sayfa genişliğine bağlı.
 */
class TypesetAutoMaxSpTest {

    private fun auto(
        pageWidthPx: Int,
        overlayMinSp: Float = 8f,
        overlayMaxSp: Float = 25f,
        maxLineHeightPx: Int = 0,
    ): Float = TypesetLayoutEngine.autoMaxSp(
        pageWidthPx = pageWidthPx,
        pageScale = TypesetLayoutEngine.pageScaleFor(pageWidthPx),
        overlayMinSp = overlayMinSp,
        overlayMaxSp = overlayMaxSp,
        maxLineHeightPx = maxLineHeightPx,
    )

    @Test
    fun `1080px sayfada sert tavan 48_6px`() {
        assertEquals(1080f * 0.045f, auto(1080), 0.01f)
    }

    @Test
    fun `dev satir yuksekligi tavani asmaz`() {
        // Eski kod: max(15*scale, 300*1.35) = 405px => dev yazı.
        val size = auto(1080, maxLineHeightPx = 300)
        assertEquals(1080f * 0.045f, size, 0.01f)
    }

    @Test
    fun `kucuk sayfada ayar ust siniri kazanir`() {
        // 360px * 0.045 = 16.2px < 25sp * 1.0 => tavan 16.2
        assertEquals(16.2f, auto(360), 0.01f)
    }

    @Test
    fun `sonuc asla ayar ust sinirinin olceklenmisini asmaz`() {
        for (width in listOf(320, 360, 720, 1080, 1440, 2160)) {
            val scale = TypesetLayoutEngine.pageScaleFor(width)
            val size = auto(width, overlayMinSp = 11f, overlayMaxSp = 25f, maxLineHeightPx = 400)
            assertTrue("width=$width size=$size", size <= 25f * scale + 0.001f)
        }
    }

    @Test
    fun `yumusak taban cok kucuk degere inmeyi engeller`() {
        // Kısa satır yüksekliği (8px) tavanı tabanın altına çekmemeli.
        val size = auto(1080, maxLineHeightPx = 8)
        val softFloor = 1080f * 0.026f
        val ceiling = 1080f * 0.045f
        assertTrue("size=$size", size >= softFloor - 0.001f)
        assertTrue("size=$size", size <= ceiling + 0.001f)
    }

    @Test
    fun `ayar ust siniri sert tavanin altindaysa ayar kazanir`() {
        val size = auto(1080, overlayMinSp = 4f, overlayMaxSp = 10f)
        assertEquals(10f * TypesetLayoutEngine.pageScaleFor(1080), size, 0.01f)
    }
}
