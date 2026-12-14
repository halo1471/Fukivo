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
    fun `cok kucuk gurultu kutusu elenir`() {
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false, bgVariance = null, bgSaturation = null,
                boxWidth = 30, boxHeight = 12,
            ),
        )
    }
}
