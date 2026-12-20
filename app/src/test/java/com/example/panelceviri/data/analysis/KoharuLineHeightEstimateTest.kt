package com.example.panelceviri.data.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KoharuLineHeightEstimateTest {

    @Test
    fun `tek satir blokta kutu yuksekligi kullanilir`() {
        assertEquals(40, estimateKoharuLineHeight(boxHeight = 40, text = "HELLO"))
    }

    @Test
    fun `cok satirli blokta yukseklik satir sayisina bolunur`() {
        assertEquals(20, estimateKoharuLineHeight(boxHeight = 60, text = "A\nB\nC"))
    }

    @Test
    fun `tahmin makul araliga kirpilir ve hep pozitiftir`() {
        assertEquals(14, estimateKoharuLineHeight(boxHeight = 4, text = "A"))
        assertEquals(96, estimateKoharuLineHeight(boxHeight = 2000, text = "A"))
        assertTrue(estimateKoharuLineHeight(boxHeight = 100, text = "A\nB") > 0)
    }
}
