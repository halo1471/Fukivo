package com.fukivo.app.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleTextStyleTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `koyu zeminde beyaz metin ve siyah stroke`() {
        val bg = argb(10, 10, 12)
        assertEquals(BubbleTextStyle.WHITE, BubbleTextStyle.resolveTextColor(bg))
        assertEquals(BubbleTextStyle.BLACK, BubbleTextStyle.strokeColorFor(BubbleTextStyle.WHITE))
    }

    @Test
    fun `acik zeminde koyu metin ve stroke yok`() {
        val bg = argb(245, 240, 230)
        assertEquals(BubbleTextStyle.DARK_TEXT, BubbleTextStyle.resolveTextColor(bg))
        val (text, stroke) = BubbleTextStyle.analyze(bg)
        assertEquals(BubbleTextStyle.DARK_TEXT, text)
        assertEquals(null, stroke)
    }

    @Test
    fun `analyze koyu zeminde beyaz metin ve siyah stroke uretir`() {
        val (text, stroke) = BubbleTextStyle.analyze(argb(8, 8, 10))
        assertEquals(BubbleTextStyle.WHITE, text)
        assertEquals(BubbleTextStyle.BLACK, stroke)
    }

    @Test
    fun `dokulu zeminde acik zemin de kontrast kontur uretir`() {
        val bg = argb(245, 240, 230)
        val (text, stroke) = BubbleTextStyle.analyze(bg, texturedBackground = true)
        assertEquals(BubbleTextStyle.DARK_TEXT, text)
        assertEquals(BubbleTextStyle.WHITE, stroke)
        val (_, plainStroke) = BubbleTextStyle.analyze(bg, texturedBackground = false)
        assertEquals(null, plainStroke)
    }

    @Test
    fun `seffaf pikseller baskin rengi kirletemez`() {
        // Kenar halkası şeffaf siyah (0x00000000), içi beyaz: baskın beyaz kalmalı.
        val white = argb(250, 250, 250)
        val pixels = IntArray(100) { i ->
            val x = i % 10
            val y = i / 10
            val onBorder = x < 2 || y < 2 || x >= 8 || y >= 8
            if (onBorder) 0 else white
        }
        val dominant = BubbleTextStyle.dominantBorderColor(pixels, 10, 10)
        // Opak piksel yoksa beyaz döner -> düz koyu metin, strokesuz.
        val (text, stroke) = BubbleTextStyle.analyze(dominant)
        assertEquals(BubbleTextStyle.DARK_TEXT, text)
        assertEquals(null, stroke)
    }

    @Test
    fun `seffaf kenarli siyah yamada zemin siyahtan cozulur ve metin beyaz olur`() {
        val black = argb(0, 0, 0)
        val pixels = IntArray(100) { i ->
            val x = i % 10
            val y = i / 10
            val onBorder = x < 2 || y < 2 || x >= 8 || y >= 8
            if (onBorder) 0 else black
        }
        assertEquals(BubbleTextStyle.BLACK, BubbleTextStyle.dominantBorderColor(pixels, 10, 10))
        val (text, stroke) = BubbleTextStyle.analyze(BubbleTextStyle.BLACK)
        assertEquals(BubbleTextStyle.WHITE, text)
        assertEquals(BubbleTextStyle.BLACK, stroke)
        val (_, texturedStroke) = BubbleTextStyle.analyze(
            BubbleTextStyle.BLACK,
            texturedBackground = true,
        )
        org.junit.Assert.assertNotNull(texturedStroke)
    }

    @Test
    fun `siyah zemin ve kirmizi harf kirmizi metin ile beyaz stroke uretir`() {
        val bg = argb(10, 10, 12)
        val red = argb(229, 80, 80)
        val pixels = IntArray(64) { red }
        val mask = BooleanArray(64) { true }
        val sampled = BubbleTextStyle.sampleChromaticInkColor(pixels, mask, bg)
        org.junit.Assert.assertNotNull(sampled)
        sampled!!
        assertTrue((sampled shr 16 and 0xFF) > 180)
        assertTrue((sampled shr 8 and 0xFF) < 130)
        val (text, stroke) = BubbleTextStyle.analyze(bg, sampledInkColor = sampled)
        assertEquals(sampled, text)
        assertEquals(BubbleTextStyle.WHITE, stroke)
    }

    @Test
    fun `beyaz zemin ve siyah harf renk orneklemez mevcut davranis korunur`() {
        val bg = argb(250, 250, 250)
        val black = argb(17, 17, 17)
        val pixels = IntArray(64) { black }
        val mask = BooleanArray(64) { true }
        assertEquals(null, BubbleTextStyle.sampleChromaticInkColor(pixels, mask, bg))
        val (text, stroke) = BubbleTextStyle.analyze(bg)
        assertEquals(BubbleTextStyle.DARK_TEXT, text)
        assertEquals(null, stroke)
    }

    @Test
    fun `beyaz zemin ve kirmizi harf kirmizi metin ile yuksek kontrastli stroke uretir`() {
        val bg = argb(250, 250, 250)
        val red = argb(229, 80, 80)
        val pixels = IntArray(64) { red }
        val mask = BooleanArray(64) { true }
        val sampled = BubbleTextStyle.sampleChromaticInkColor(pixels, mask, bg)
        org.junit.Assert.assertNotNull(sampled)
        val (text, stroke) = BubbleTextStyle.analyze(bg, sampledInkColor = sampled)
        assertEquals(sampled, text)
        org.junit.Assert.assertNotNull(stroke)
        assertEquals(BubbleTextStyle.BLACK, stroke)
    }

    @Test
    fun `jpeg renk gurultulu gri harfler yanlis renk secmez`() {
        val bg = argb(245, 245, 245)
        // Yaklasik %10 chroma: gri tonlar hafif renkli gurultu icerir.
        val noise = intArrayOf(
            argb(120, 108, 132),
            argb(132, 120, 108),
            argb(112, 128, 116),
            argb(140, 128, 120),
        )
        val pixels = IntArray(64) { noise[it % noise.size] }
        val mask = BooleanArray(64) { true }
        assertEquals(null, BubbleTextStyle.sampleChromaticInkColor(pixels, mask, bg))
    }

    @Test
    fun `beyaz baloncuk siyah harf ve sizan kirmizi arka plan cizgileri siyahi kirletmez`() {
        val bg = argb(250, 250, 250)
        val black = argb(15, 15, 15)
        val red = argb(220, 60, 70)
        // Maskeye sızan kırmızı arka plan çizgileri azınlıkta; siyah harf gövdeleri baskın.
        val pixels = IntArray(100) { i -> if (i < 62) black else red }
        val mask = BooleanArray(100) { true }
        val sampled = BubbleTextStyle.sampleChromaticInkColor(pixels, mask, bg)
        assertNull(sampled)
        val (text, stroke) = BubbleTextStyle.analyze(bg, sampledInkColor = sampled)
        assertEquals(BubbleTextStyle.DARK_TEXT, text)
        assertNull(stroke)
    }

    @Test
    fun `siyah altigen zeminde gercek kirmizi harfler kirmizi ve beyaz kontur korur`() {
        val bg = argb(8, 8, 10)
        val red = argb(230, 70, 75)
        // Maskede yalnız kırmızı harf gövdeleri; siyah zemin maskeye girmez.
        val pixels = IntArray(100) { i -> if (i < 36) red else bg }
        val mask = BooleanArray(100) { i -> i < 36 }
        val sampled = BubbleTextStyle.sampleChromaticInkColor(pixels, mask, bg)
        assertNotNull(sampled)
        val (text, stroke) = BubbleTextStyle.analyze(bg, sampledInkColor = sampled)
        assertEquals(sampled, text)
        assertEquals(BubbleTextStyle.WHITE, stroke)
    }

    @Test
    fun `dagitik iki farkli doygun ton tek baskin murekkep sayilmaz`() {
        val bg = argb(250, 250, 250)
        val red = argb(220, 60, 70)
        val blue = argb(50, 60, 220)
        val pixels = IntArray(100) { i -> if (i < 50) red else blue }
        val mask = BooleanArray(100) { true }
        assertNull(BubbleTextStyle.sampleChromaticInkColor(pixels, mask, bg))
    }

    @Test
    fun `kenar halkasi baskin rengi ortalar`() {
        // 10x10: kenar halkası beyaz, içi siyah -> baskın beyaz -> metin siyah.
        val white = argb(250, 250, 250)
        val black = argb(0, 0, 0)
        val pixels = IntArray(100) { i ->
            val x = i % 10
            val y = i / 10
            if (x in 2..7 && y in 2..7) black else white
        }
        val dominant = BubbleTextStyle.dominantBorderColor(pixels, 10, 10)
        assertEquals(BubbleTextStyle.DARK_TEXT, BubbleTextStyle.resolveTextColor(dominant))

        // Kenar halkası siyah, içi beyaz -> baskın siyah -> metin beyaz.
        val inverted = IntArray(100) { i ->
            val x = i % 10
            val y = i / 10
            if (x in 2..7 && y in 2..7) white else black
        }
        val dominantDark = BubbleTextStyle.dominantBorderColor(inverted, 10, 10)
        assertEquals(BubbleTextStyle.WHITE, BubbleTextStyle.resolveTextColor(dominantDark))
    }
}
