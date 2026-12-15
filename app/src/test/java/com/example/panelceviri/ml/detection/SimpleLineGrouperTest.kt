package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PaddleOCR satır gruplayıcı: ML Kit `textBlock` sinyali yok; geometri + ışın
 * bariyeri + zemin uyumu karar verir. Neon tabela ile baloncuk asla birleşmez.
 */
class SimpleLineGrouperTest {

    private fun line(
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        bgLum: Float? = null,
        bgVariance: Float? = null,
        bgSaturation: Float? = null,
    ) = TextLineBox(
        text = text,
        box = BubbleBox(left, top, right, bottom),
        bgLum = bgLum,
        bgVariance = bgVariance,
        bgSaturation = bgSaturation,
    )

    @Test
    fun `ust uste binen satirlar tek blokta birlesir`() {
        val groups = SimpleLineGrouper.group(
            listOf(
                line("BIR", 100, 100, 300, 130),
                line("IKI", 100, 140, 300, 170),
            ),
        )
        assertEquals(1, groups.size)
        assertEquals("BIR\nIKI", groups[0].text)
    }

    @Test
    fun `buyuk dikey bosluk ayirir`() {
        val groups = SimpleLineGrouper.group(
            listOf(
                line("UST", 100, 100, 300, 130),
                line("ALT", 100, 400, 300, 430),
            ),
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun `isin bariyeri birlesmeyi engeller`() {
        val groups = SimpleLineGrouper.group(
            listOf(
                line("UST", 100, 100, 300, 130),
                line("ALT", 100, 140, 300, 170),
            ),
            barrierBetween = { _, _ -> true },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun `neon tabela ile beyaz baloncuk birlesmez`() {
        val groups = SimpleLineGrouper.group(
            listOf(
                line("beyaz baloncuk", 100, 100, 400, 130, bgLum = 240f, bgVariance = 5f, bgSaturation = 0f),
                line("neon tabela", 100, 140, 400, 170, bgLum = 40f, bgVariance = 90f, bgSaturation = 0.8f),
            ),
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun `kucuk satir merkezi genis satirin araligindaysa birlesir`() {
        val groups = SimpleLineGrouper.group(
            listOf(
                line("genis satir", 100, 100, 400, 130),
                line("O", 240, 140, 260, 170),
            ),
        )
        assertEquals(1, groups.size)
    }

    @Test
    fun `yan yana ama ortusmeyen satirlar birlesmez`() {
        val groups = SimpleLineGrouper.group(
            listOf(
                line("SOL", 100, 100, 200, 130),
                line("SAG", 600, 140, 700, 170),
            ),
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun `median yuksekligi asiri bosluk kapatir`() {
        assertFalse(
            SimpleLineGrouper.shouldJoin(
                line("A", 100, 100, 300, 130),
                line("B", 100, 200, 300, 230),
                medianHeight = 30f,
            ),
        )
        assertTrue(
            SimpleLineGrouper.shouldJoin(
                line("A", 100, 100, 300, 130),
                line("B", 100, 140, 300, 170),
                medianHeight = 30f,
            ),
        )
    }

    @Test
    fun `okuma sirasi y artan x artan`() {
        val ordered = SimpleLineGrouper.readingOrder(
            listOf(
                BubbleBox(300, 200, 400, 230),
                BubbleBox(100, 100, 200, 130),
                BubbleBox(300, 100, 400, 130),
            ),
        )
        assertEquals(BubbleBox(100, 100, 200, 130), ordered[0])
        assertEquals(BubbleBox(300, 100, 400, 130), ordered[1])
        assertEquals(BubbleBox(300, 200, 400, 230), ordered[2])
    }

    @Test
    fun `bos liste bos sonuc`() {
        assertTrue(SimpleLineGrouper.group(emptyList()).isEmpty())
    }
}
