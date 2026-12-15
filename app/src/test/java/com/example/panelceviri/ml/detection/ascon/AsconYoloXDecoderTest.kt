package com.example.panelceviri.ml.detection.ascon

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionRegionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ascon çıktısı `[1, 4116, 8]`: `cx, cy, w, h, objectness, c0, c1, c2`.
 * Eski `parseOutputs` bu satırları transpoze YOLO sanıp objectness'ı sınıf
 * skoru olarak kullanıyordu; bu testler doğru çözümü kilitler.
 */
class AsconYoloXDecoderTest {

    private fun blankOutput(): FloatArray =
        FloatArray(AsconYoloXDecoder.ROW_COUNT * AsconYoloXDecoder.ROW_SIZE)

    private fun FloatArray.putRow(
        row: Int,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        objectness: Float,
        classes: List<Float>,
    ): FloatArray {
        val base = row * AsconYoloXDecoder.ROW_SIZE
        this[base] = cx
        this[base + 1] = cy
        this[base + 2] = w
        this[base + 3] = h
        this[base + 4] = objectness
        classes.forEachIndexed { index, value -> this[base + 5 + index] = value }
        return this
    }

    @Test
    fun `objectness ile sinif olasiligi carpilir`() {
        val output = blankOutput().putRow(
            0, 224f, 224f, 100f, 80f, 0.9f, listOf(0.8f, 0.1f, 0.05f),
        )
        val regions = AsconYoloXDecoder.decode(output, 448, 448, scale = 1f)
        assertEquals(1, regions.size)
        assertEquals(0.72f, regions[0].score, 0.0001f)
        assertEquals(DetectionRegionKind.BUBBLE, regions[0].kind)
        assertEquals(BubbleBox(174, 184, 274, 264), regions[0].box)
    }

    @Test
    fun `dusuk objectness esigi gecemez`() {
        val output = blankOutput().putRow(
            0, 224f, 224f, 100f, 80f, 0.2f, listOf(0.9f, 0f, 0f),
        )
        // 0.2 * 0.9 = 0.18 < 0.35
        assertTrue(AsconYoloXDecoder.decode(output, 448, 448, scale = 1f).isEmpty())
    }

    @Test
    fun `sag alt letterbox geri eslemesi dogru`() {
        // 896x448 görüntü 448'e ölçeklendi => scale 0.5.
        val output = blankOutput().putRow(
            0, 112f, 112f, 50f, 40f, 1f, listOf(1f, 0f, 0f),
        )
        val regions = AsconYoloXDecoder.decode(output, 896, 448, scale = 0.5f)
        assertEquals(1, regions.size)
        assertEquals(BubbleBox(174, 184, 274, 264), regions[0].box)
    }

    @Test
    fun `sinif basina NMS ayni sinifta tekrarli kutuyu eler`() {
        val output = blankOutput()
            .putRow(0, 224f, 224f, 100f, 80f, 1f, listOf(0.9f, 0f, 0f))
            .putRow(1, 226f, 226f, 100f, 80f, 1f, listOf(0.8f, 0f, 0f))
        val regions = AsconYoloXDecoder.decode(output, 448, 448, scale = 1f)
        assertEquals(1, regions.size)
        assertEquals(DetectionRegionKind.BUBBLE, regions[0].kind)
    }

    @Test
    fun `farkli siniflar ust uste olsa da ayrilir`() {
        val output = blankOutput()
            .putRow(0, 224f, 224f, 100f, 80f, 1f, listOf(0.9f, 0f, 0f))
            .putRow(1, 224f, 224f, 100f, 80f, 1f, listOf(0f, 0.9f, 0f))
            .putRow(2, 224f, 224f, 100f, 80f, 1f, listOf(0f, 0f, 0.9f))
        val kinds = AsconYoloXDecoder.decode(output, 448, 448, scale = 1f)
            .map { it.kind }
            .toSet()
        assertEquals(
            setOf(
                DetectionRegionKind.BUBBLE,
                DetectionRegionKind.TEXT_BUBBLE,
                DetectionRegionKind.TEXT_FREE,
            ),
            kinds,
        )
    }

    @Test
    fun `min boyuttan kucuk kutular elenir`() {
        val output = blankOutput().putRow(
            0, 224f, 224f, 4f, 4f, 1f, listOf(1f, 0f, 0f),
        )
        assertTrue(AsconYoloXDecoder.decode(output, 448, 448, scale = 1f).isEmpty())
    }

    @Test
    fun `gecersiz girdi bos liste doner`() {
        assertTrue(AsconYoloXDecoder.decode(FloatArray(0), 448, 448, 1f).isEmpty())
        assertTrue(AsconYoloXDecoder.decode(blankOutput(), 0, 448, 1f).isEmpty())
        assertTrue(AsconYoloXDecoder.decode(blankOutput(), 448, 448, 0f).isEmpty())
    }

    @Test
    fun `letterbox parametreleri`() {
        val square = AsconYoloXDecoder.letterbox(448, 448, 448)
        assertEquals(1f, square.scale, 0.0001f)
        assertEquals(448, square.width)
        assertEquals(448, square.height)
        assertEquals(0, square.padLeft)
        assertEquals(0, square.padTop)

        val wide = AsconYoloXDecoder.letterbox(896, 448, 448)
        assertEquals(0.5f, wide.scale, 0.0001f)
        assertEquals(448, wide.width)
        assertEquals(224, wide.height)
    }

    @Test
    fun `karo baslangiclari kapsama tam ve bindirmeli`() {
        assertEquals(listOf(0), AsconYoloXDecoder.tileOrigins(448))
        assertEquals(listOf(0), AsconYoloXDecoder.tileOrigins(896))
        // 1500px dilim: adımlar 0,672 ve son karo kenara kenetlenir (604).
        assertEquals(listOf(0, 604), AsconYoloXDecoder.tileOrigins(1500))
        // 3000px: 0, 672, 1344, 2016 ve kenar 2104.
        assertEquals(
            listOf(0, 672, 1344, 2016, 2104),
            AsconYoloXDecoder.tileOrigins(3000),
        )
        assertTrue(AsconYoloXDecoder.tileOrigins(0).isEmpty())
    }
}
