package com.example.panelceviri.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderFullRenderDecodeTest {

    @Test
    fun `sinirlar icindeki sayfa ornekleme istemez`() {
        assertEquals(1, fullRenderSampleSize(800, 3000))
        assertEquals(1, fullRenderSampleSize(1600, 4096))
    }

    @Test
    fun `genis sayfa 2 ile kucultulur`() {
        assertEquals(2, fullRenderSampleSize(3000, 3000))
        assertEquals(4, fullRenderSampleSize(4000, 3000))
    }

    @Test
    fun `cok yuksek sayfa yukseklige gore kucultulur`() {
        assertEquals(2, fullRenderSampleSize(800, 5000))
        assertEquals(4, fullRenderSampleSize(800, 9000))
    }

    @Test
    fun `gecersiz boyut guvenli 1 doner`() {
        assertEquals(1, fullRenderSampleSize(0, 0))
        assertEquals(1, fullRenderSampleSize(-5, 100))
    }
}
