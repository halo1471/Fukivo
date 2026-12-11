package com.example.panelceviri.ml.render

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InpaintPixelCoreTest {

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val lightBlue = 0xFF8080FF.toInt()
    private val lightGray = 0xFFCCCCCC.toInt()

    private fun canvas(width: Int, height: Int, fill: Int = white): IntArray = IntArray(width * height) { fill }

    private fun put(pixels: IntArray, width: Int, x: Int, y: Int, color: Int) {
        pixels[y * width + x] = color
    }

    private fun fillRect(pixels: IntArray, width: Int, rect: BubbleBox, color: Int) {
        for (y in rect.top until rect.bottom) {
            for (x in rect.left until rect.right) {
                put(pixels, width, x, y, color)
            }
        }
    }

    private fun ring(pixels: IntArray, width: Int, rect: BubbleBox, color: Int = black, thickness: Int = 2) {
        for (t in 0 until thickness) {
            val l = rect.left + t
            val r = rect.right - 1 - t
            val tp = rect.top + t
            val b = rect.bottom - 1 - t
            for (x in l..r) {
                put(pixels, width, x, tp, color)
                put(pixels, width, x, b, color)
            }
            for (y in tp..b) {
                put(pixels, width, l, y, color)
                put(pixels, width, r, y, color)
            }
        }
    }

    private fun masked(result: InpaintCoreResult, width: Int, x: Int, y: Int): Boolean =
        result.mask[y * width + x]

    @Test
    fun `siyah cerceve korunur harf gobdesi maskelenir dis arka plan maskelenmez`() {
        val w = 40
        val h = 40
        val pixels = canvas(w, h)
        val box = BubbleBox(4, 4, 36, 36)
        ring(pixels, w, box)
        fillRect(pixels, w, BubbleBox(17, 17, 23, 23), black) // harf gövdesi

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, onnxBubble = true),
        )

        assertTrue("harf merkezi maskeli olmali", masked(result, w, 20, 20))
        assertFalse("cerceve uzeri maskeli olmamali", masked(result, w, 4, 4))
        assertFalse("cerceve kenari maskeli olmamali", masked(result, w, 20, 5))
        assertFalse("dis arka plan maskeli olmamali", masked(result, w, 0, 0))
        assertEquals(BubbleShapeKind.OVAL_BUBBLE, result.shape)
        assertEquals(CleanMethod.SOLID, result.method)
    }

    @Test
    fun `parlak harf de maskelenir parlaklik bazli atlama yok`() {
        val w = 40
        val h = 40
        val pixels = canvas(w, h)
        val box = BubbleBox(4, 4, 36, 36)
        ring(pixels, w, box)
        fillRect(pixels, w, BubbleBox(17, 17, 23, 23), lightGray)

        val result = InpaintPixelCore.compute(pixels, w, h, InpaintCoreParams(bubbleRect = box))

        assertTrue("acik gri harf gobdesi de maskelenmeli", masked(result, w, 20, 20))
    }

    @Test
    fun `renkli harf sacagi 3px dilatasyonla kapsanir`() {
        val w = 40
        val h = 40
        val pixels = canvas(w, h)
        val box = BubbleBox(4, 4, 36, 36)
        ring(pixels, w, box)
        fillRect(pixels, w, BubbleBox(17, 17, 23, 23), blue)
        // Açık mavi saçak: 1-2px ötesi (glif kümesinden ayrı da olsa dilatasyon yakalamalı).
        fillRect(pixels, w, BubbleBox(23, 17, 25, 23), lightBlue)

        val result = InpaintPixelCore.compute(pixels, w, h, InpaintCoreParams(bubbleRect = box))

        assertTrue(masked(result, w, 20, 20))
        assertTrue("renkli sacak maskeli olmali", masked(result, w, 24, 20))
    }

    @Test
    fun `kesik kenar istisnasi ust satirlari korur`() {
        val w = 40
        val h = 40
        val pixels = canvas(w, h)
        val box = BubbleBox(4, 0, 36, 36)
        ring(pixels, w, box, thickness = 1)
        // Cercevenin 1px altinda, beyaz boslukla ayrilmis ince harf cizgisi (y=2..3).
        fillRect(pixels, w, BubbleBox(15, 2, 25, 4), black)
        fillRect(pixels, w, BubbleBox(17, 17, 23, 23), black)

        val withException = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, touchesTop = true),
        )
        val withoutException = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, touchesTop = false),
        )

        assertTrue("ust satir harfi istisna ile maskeli kalmali", masked(withException, w, 20, 2))
        assertFalse("istisnasiz ust satir asindirilmalidir", masked(withoutException, w, 20, 2))
    }

    @Test
    fun `fallback toleransi yuzde 10 genisletilir`() {
        assertEquals(42f, InpaintPixelCore.exteriorTolerance(fallbackLike = false), 0.001f)
        assertEquals(46.2f, InpaintPixelCore.exteriorTolerance(fallbackLike = true), 0.001f)
    }

    @Test
    fun `expandCropRect fallbackte yuzde 35 veya 45px buyutur sayfa sinirina kenetlenir`() {
        val box = BubbleBox(100, 100, 200, 160)
        val expanded = InpaintPixelCore.expandCropRect(box, fallbackLike = true, pageWidth = 1000, pageHeight = 1000)
        // %35: 100*0.35=35, 60*0.35=21 -> buyugu 45px tabani uygulanir.
        assertEquals(100 - 45, expanded.left)
        assertEquals(100 - 45, expanded.top)
        assertEquals(200 + 45, expanded.right)
        assertEquals(160 + 45, expanded.bottom)

        val atEdge = InpaintPixelCore.expandCropRect(
            BubbleBox(0, 0, 50, 50), fallbackLike = true, pageWidth = 100, pageHeight = 100,
        )
        assertEquals(0, atEdge.left)
        assertEquals(0, atEdge.top)
        assertTrue(atEdge.width <= 100)
    }

    @Test
    fun `lir oyukta en buyuk ic dikdortgeni bulur`() {
        // L şekli: ust sol kol + tam alt. Ust sag koyu sayfa arka planina bagli (exterior).
        val w = 40
        val h = 40
        val page = 0xFF333333.toInt()
        val pixels = canvas(w, h, page)
        val box = BubbleBox(4, 4, 36, 36)
        // Interior: sol sutun (x 4..19 tum boy) + alt yari (y 20..35 tam genislik).
        fillRect(pixels, w, BubbleBox(4, 4, 20, 36), white)
        fillRect(pixels, w, BubbleBox(4, 20, 36, 36), white)
        // L konturu (tam dikdortgen cerceve DEGIL): ust kolun sag kenari + basamak.
        fillRect(pixels, w, BubbleBox(4, 4, 20, 6), black) // ust kenar (sol kol)
        fillRect(pixels, w, BubbleBox(4, 4, 6, 36), black) // sol kenar
        fillRect(pixels, w, BubbleBox(18, 4, 20, 20), black) // ust kol sag kenari
        fillRect(pixels, w, BubbleBox(18, 18, 36, 20), black) // basamak
        fillRect(pixels, w, BubbleBox(4, 34, 36, 36), black) // alt kenar
        fillRect(pixels, w, BubbleBox(34, 20, 36, 36), black) // sag kenar (alt yari)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, contourVerified = true),
        )

        assertTrue("oyuk algilanmali", result.carvedCorner)
        assertFalse(
            "hedef ust sag oyuk merkezini icermemeli",
            28 in result.targetRect.left until result.targetRect.right &&
                12 in result.targetRect.top until result.targetRect.bottom,
        )
    }

    @Test
    fun `dikenli baloncukta kirpma iptal edilir merkez dikdortgen kullanilir`() {
        val w = 40
        val h = 60
        val page = 0xFF333333.toInt()
        val pixels = canvas(w, h, page)
        val box = BubbleBox(4, 4, 36, 56)
        // Ana govde ustte; alt kisimda ince dikey cubuk (kuyruk, 2px) + sekli takip eden kontur.
        fillRect(pixels, w, BubbleBox(4, 4, 36, 18), white)
        fillRect(pixels, w, BubbleBox(19, 18, 21, 56), white)
        fillRect(pixels, w, BubbleBox(4, 4, 36, 5), black) // ust kenar
        fillRect(pixels, w, BubbleBox(4, 4, 5, 18), black) // sol ust kenar
        fillRect(pixels, w, BubbleBox(35, 4, 36, 18), black) // sag ust kenar
        fillRect(pixels, w, BubbleBox(20, 17, 36, 18), black) // basamak
        fillRect(pixels, w, BubbleBox(18, 18, 19, 56), black) // cubuk sol duvar
        fillRect(pixels, w, BubbleBox(21, 18, 22, 56), black) // cubuk sag duvar
        fillRect(pixels, w, BubbleBox(18, 55, 22, 56), black) // cubuk taban

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, contourVerified = false),
        )

        assertFalse(result.carvedCorner)
        // Merkez dikdörtgen: %10 iç pay.
        val dx = (box.width * 0.10).toInt()
        val dy = (box.height * 0.10).toInt()
        assertEquals(box.left + dx, result.targetRect.left)
        assertEquals(box.top + dy, result.targetRect.top)
        assertEquals(box.right - dx, result.targetRect.right)
        assertEquals(box.bottom - dy, result.targetRect.bottom)
    }

    @Test
    fun `yontem karari duz arka planda SOLID zorlamada TELEA`() {
        val w = 40
        val h = 40
        val pixels = canvas(w, h)
        val box = BubbleBox(4, 4, 36, 36)
        ring(pixels, w, box)
        fillRect(pixels, w, BubbleBox(17, 17, 23, 23), black)

        val auto = InpaintPixelCore.compute(pixels, w, h, InpaintCoreParams(bubbleRect = box))
        assertEquals(CleanMethod.SOLID, auto.method)

        val forced = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, forcedMethod = CleanMethod.TELEA),
        )
        assertEquals(CleanMethod.TELEA, forced.method)
    }
}
