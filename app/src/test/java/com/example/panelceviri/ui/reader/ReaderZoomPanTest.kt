package com.example.panelceviri.ui.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderZoomPanTest {

    private val layout = Size(100f, 200f)

    @Test
    fun `olcek 1x ile 4x arasina kenetlenir`() {
        assertEquals(1f, ReaderZoomPan.clampScale(0.5f))
        assertEquals(1f, ReaderZoomPan.clampScale(1f))
        assertEquals(2.5f, ReaderZoomPan.clampScale(2.5f))
        assertEquals(4f, ReaderZoomPan.clampScale(4f))
        assertEquals(4f, ReaderZoomPan.clampScale(9f))
    }

    @Test
    fun `kaydirma yalnizca 1_01 altinda etkin`() {
        assertTrue(ReaderZoomPan.isScrollEnabled(1f))
        assertTrue(ReaderZoomPan.isScrollEnabled(1.01f))
        assertFalse(ReaderZoomPan.isScrollEnabled(1.02f))
        assertFalse(ReaderZoomPan.isScrollEnabled(2.5f))
        assertFalse(ReaderZoomPan.isScrollEnabled(4f))
    }

    @Test
    fun `pan icerik kenarini asamaz`() {
        // 2x: yatayda (200-100)/2=50, dikeyde (400-200)/2=100 sinir.
        val clamped = ReaderZoomPan.clampPan(Offset(500f, -500f), layout, 2f)
        assertEquals(50f, clamped.x)
        assertEquals(-100f, clamped.y)
    }

    @Test
    fun `1x olcekte pan sifirlanir`() {
        val clamped = ReaderZoomPan.clampPan(Offset(40f, 40f), layout, 1f)
        assertEquals(Offset.Zero, clamped)
    }

    @Test
    fun `zoom pivot noktasi ayni ekran konumunda tutar`() {
        val center = Offset(50f, 100f)
        val pivot = Offset(90f, 60f)
        // 1x -> 2.5x: pivottaki nokta merkezden (pivot-merkez)*(1-2.5) kayar.
        val moved = ReaderZoomPan.translationForZoom(Offset.Zero, 1f, 2.5f, pivot, center)
        assertEquals(Offset(-60f, 60f), moved)
    }

    @Test
    fun `cift dokunma hedefi 2_5x`() {
        assertEquals(2.5f, ReaderZoomPan.DOUBLE_TAP_SCALE)
        assertEquals(4f, ReaderZoomPan.MAX_SCALE)
        assertEquals(1f, ReaderZoomPan.MIN_SCALE)
    }
}
