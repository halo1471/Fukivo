package com.fukivo.app.ui.splash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FukivoSplashControllerTest {

    @Test
    fun `baslangicta gorunur`() {
        val controller = FukivoSplashController()
        assertTrue(controller.visible)
        assertFalse(controller.closing)
        assertEquals(1f, controller.fadeAlpha, 0.001f)
        assertEquals(0f, controller.elapsedMs, 0.001f)
    }

    @Test
    fun `skip aninda fade baslatir ve 300 ms sonra gizlenir`() {
        val controller = FukivoSplashController()
        controller.skip()
        assertTrue(controller.visible)
        assertTrue(controller.closing)
        assertEquals(1f, controller.fadeAlpha, 0.001f)

        assertTrue(controller.advance(150f))
        assertEquals(0.5f, controller.fadeAlpha, 0.001f)

        assertFalse(controller.advance(150f))
        assertFalse(controller.visible)
        assertEquals(0f, controller.fadeAlpha, 0.001f)
    }

    @Test
    fun `video tamamlanmasi fade baslatir`() {
        val controller = FukivoSplashController()
        controller.complete()
        assertTrue(controller.closing)
        assertTrue(controller.advance(FukivoSplashTiming.FADE_OUT_MS - 1f))
        assertFalse(controller.advance(1f))
        assertFalse(controller.visible)
    }

    @Test
    fun `guvenlik zaman asimi 4500 ms sonra fade baslatir`() {
        val controller = FukivoSplashController()
        assertTrue(controller.advance(FukivoSplashTiming.SAFETY_TIMEOUT_MS - 1f))
        assertFalse(controller.closing)

        assertTrue(controller.advance(1f))
        assertTrue(controller.closing)
        assertTrue(controller.visible)

        assertFalse(controller.advance(FukivoSplashTiming.FADE_OUT_MS))
        assertFalse(controller.visible)
        assertEquals(0f, controller.fadeAlpha, 0.001f)
    }

    @Test
    fun `reduced motion aciksa bastan gizli`() {
        val controller = FukivoSplashController(reducedMotion = true)
        assertFalse(controller.visible)
        assertFalse(controller.advance(16f))
    }

    @Test
    fun `daha once basladiysa tekrar oynamaz`() {
        val controller = FukivoSplashController(alreadyStarted = true)
        assertFalse(controller.visible)
    }

    @Test
    fun `baslik 900 ms sonra fade ile belirir`() {
        assertEquals(0f, FukivoSplashTiming.titleProgress(0f), 0.001f)
        assertEquals(0f, FukivoSplashTiming.titleProgress(FukivoSplashTiming.TITLE_START_MS), 0.001f)
        val mid = FukivoSplashTiming.titleProgress(
            (FukivoSplashTiming.TITLE_START_MS + FukivoSplashTiming.TITLE_END_MS) / 2f,
        )
        assertTrue(mid > 0f && mid < 1f)
        assertEquals(1f, FukivoSplashTiming.titleProgress(FukivoSplashTiming.TITLE_END_MS), 0.001f)
        assertEquals(1f, FukivoSplashTiming.titleProgress(2000f), 0.001f)
    }

    @Test
    fun `ayni oranli video matrisi kimlik donusumu kullanir`() {
        val crop = centerCropTransform(900f, 1600f, 1080f, 1920f)
        assertEquals(1f, crop.scaleX, 0.001f)
        assertEquals(1f, crop.scaleY, 0.001f)
        assertEquals(0f, crop.dx, 0.001f)
        assertEquals(0f, crop.dy, 0.001f)
    }

    @Test
    fun `genis gorunumde dikey video kirpilir`() {
        val crop = centerCropTransform(1600f, 900f, 1080f, 1920f)
        assertEquals(1f, crop.scaleX, 0.001f)
        assertEquals(3.1605f, crop.scaleY, 0.001f)
        assertEquals(0f, crop.dx, 0.001f)
        assertEquals(-972.2222f, crop.dy, 0.001f)
    }

    @Test
    fun `dar gorunumde yatay video kirpilir`() {
        val crop = centerCropTransform(600f, 1600f, 1920f, 1080f)
        assertEquals(4.7407f, crop.scaleX, 0.001f)
        assertEquals(1f, crop.scaleY, 0.001f)
        assertEquals(-1122.2222f, crop.dx, 0.001f)
        assertEquals(0f, crop.dy, 0.001f)
    }

    @Test
    fun `gecersiz boyutlar notr matris dondurur`() {
        val crop = centerCropTransform(0f, 1600f, 1080f, 1920f)
        assertEquals(SplashCropTransform(1f, 1f, 0f, 0f), crop)
    }
}
