package com.example.panelceviri.domain.analysis

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundTextIgnoreTest {

    @Test
    fun `duz beyaz baloncuk asla elenmez`() {
        assertFalse(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 5f, bgSaturation = 0f,
                boxWidth = 200, boxHeight = 60,
            ),
        )
    }

    @Test
    fun `duz siyah kartvizit asla elenmez`() {
        assertFalse(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 4f, bgSaturation = 0.02f,
                boxWidth = 160, boxHeight = 50,
            ),
        )
    }

    @Test
    fun `dokulu renkli arka plan tabela yazisi elenir`() {
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 90f, bgSaturation = 0.5f,
                boxWidth = 180, boxHeight = 50,
            ),
        )
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 50f, bgSaturation = 0.45f,
                boxWidth = 180, boxHeight = 50,
            ),
        )
    }

    @Test
    fun `kapali baloncuğu olan dokulu zemin korunur`() {
        assertFalse(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = true, bgVariance = 120f, bgSaturation = 0.6f,
                boxWidth = 180, boxHeight = 50,
            ),
        )
    }

    @Test
    fun `koyu duz zeminde kucuk menu yazisi elenir, buyuk kartvizit satiri korunur`() {
        // Kafe menüsü: koyu tahta (lum 40), küçük satır yüksekliği (18 < 1080*0.022=23.8).
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 6f, bgSaturation = 0.02f,
                boxWidth = 120, boxHeight = 40,
                bgLum = 40f, fgSaturation = 0.05f, pageWidthPx = 1080, maxLineHeightPx = 18,
            ),
        )
        // Sayfa 17 kartvizit ana metni: koyu zemin ama satır yüksekliği büyük (40px).
        assertFalse(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 5f, bgSaturation = 0.02f,
                boxWidth = 300, boxHeight = 80,
                bgLum = 10f, fgSaturation = 0.1f, pageWidthPx = 1080, maxLineHeightPx = 40,
            ),
        )
    }

    @Test
    fun `neon tabela harfleri yuksek fg doygunluguyla elenir`() {
        // Dokulu neon duvar: elenir.
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 90f, bgSaturation = 0.05f,
                boxWidth = 200, boxHeight = 50,
                bgLum = 200f, fgSaturation = 0.62f, pageWidthPx = 1080, maxLineHeightPx = 34,
            ),
        )
        // Yeni kural: duz zeminli (variance < 20) yuksek fg doygunlugu korunur.
        assertFalse(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = 8f, bgSaturation = 0.05f,
                boxWidth = 200, boxHeight = 50,
                bgLum = 200f, fgSaturation = 0.62f, pageWidthPx = 1080, maxLineHeightPx = 34,
            ),
        )
    }

    @Test
    fun `kontur dogrulansa bile koyu zeminde kucuk baski elenir buyuk metin korunur`() {
        // Dokulu koyu zeminde küçük satırlar elenir.
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = true, bgVariance = 30f, bgSaturation = 0.05f,
                boxWidth = 300, boxHeight = 90,
                bgLum = 25f, fgSaturation = 0.1f, pageWidthPx = 1080, maxLineHeightPx = 14,
            ),
        )
        // Düz koyu zemin (variance < 20) küçük satırlar: yeni kural korur.
        assertFalse(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = true, bgVariance = 6f, bgSaturation = 0.05f,
                boxWidth = 300, boxHeight = 90,
                bgLum = 25f, fgSaturation = 0.1f, pageWidthPx = 1080, maxLineHeightPx = 14,
            ),
        )
        // Koyu baloncukta büyük beyaz metin korunur.
        assertFalse(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = true, bgVariance = 6f, bgSaturation = 0.05f,
                boxWidth = 300, boxHeight = 90,
                bgLum = 25f, fgSaturation = 0.05f, pageWidthPx = 1080, maxLineHeightPx = 40,
            ),
        )
    }

    @Test
    fun `cok kucuk gurultu kutusu elenir`() {
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = null, bgSaturation = null,
                boxWidth = 30, boxHeight = 12,
            ),
        )
    }
}
