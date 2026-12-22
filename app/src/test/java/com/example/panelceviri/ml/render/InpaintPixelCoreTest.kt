package com.example.panelceviri.ml.render

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod
import kotlin.math.pow
import kotlin.math.sqrt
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
    fun `siki dis alan kurali sirf baskincan gercekten farkli dis arka plani sayar`() {
        val dominant = white
        // Sizm uyumlu (baskina yakin) beyazimsi dis piksel gercek dis alan degildir.
        assertFalse(InpaintPixelCore.strictExteriorPixel(false, 0xFFF0F0F0.toInt(), dominant))
        // Gri/renkli/koyu gercek arka plan dis alandir.
        assertTrue(InpaintPixelCore.strictExteriorPixel(false, lightGray, dominant))
        assertTrue(InpaintPixelCore.strictExteriorPixel(false, black, dominant))
        // Interior hicbir zaman dis alan degildir.
        assertFalse(InpaintPixelCore.strictExteriorPixel(true, lightGray, dominant))
    }

    /**
     * ADIM 3C regresyonu (p19-673fbf9af0): enclosed=true + leaked=true iken
     * sızmış beyaz pikseller gerçek dış alan sayılmamalı; harfler silinmeli,
     * siyah çerçeve korunmalı.
     */
    @Test
    fun `kapali bolgede sizinti varsa sizmis beyaz dis alan harfleri duvar yapmaz`() {
        val w = 120
        val h = 120
        val dark = 0xFF646464.toInt()
        val pixels = canvas(w, h, white)
        // Dış arka plan: koyu gri; üstte dar bir aydınlık koridor (sızıntı).
        for (y in 0 until h) for (x in 0 until w) {
            val d = sqrt((x - 60).toDouble().pow(2) + (y - 60).toDouble().pow(2))
            if (d > 45) put(pixels, w, x, y, dark)
        }
        for (y in 0..30) {
            val value = (100 + (y * 135f / 30f)).toInt().coerceIn(0, 255)
            val color = (0xFF shl 24) or (value shl 16) or (value shl 8) or value
            for (x in 57..63) put(pixels, w, x, y, color)
        }
        // Kapalı siyah çerçeve (üstte koridor için boşluk).
        val frame = mutableSetOf<Int>()
        for (y in 0 until h) for (x in 0 until w) {
            val d = sqrt((x - 60).toDouble().pow(2) + (y - 60).toDouble().pow(2))
            if (d in 44.0..45.5 && !(y < 18 && x in 57..63)) {
                put(pixels, w, x, y, black)
                frame += y * w + x
            }
        }
        // İç harfler: büyük blok (>= %2 interior) + küçük blok.
        val letters = mutableSetOf<Int>()
        for (block in listOf(BubbleBox(45, 30, 75, 40), BubbleBox(45, 50, 65, 56))) {
            fillRect(pixels, w, block, black)
            for (y in block.top until block.bottom) for (x in block.left until block.right) letters += y * w + x
        }

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(
                bubbleRect = BubbleBox(15, 15, 105, 105),
                contourVerified = true,
                isBubbleType = true,
            ),
        )

        assertTrue("maskCount > 0 olmalı", result.maskCount > 0)
        val maskedFrame = frame.count { result.mask[it] }
        assertTrue(
            "çerçeve korunmalı: maskelenen=$maskedFrame/${frame.size}",
            maskedFrame <= frame.size * 0.05,
        )
        val maskedLetters = letters.count { result.mask[it] }
        assertTrue(
            "harfler silinmeli: maskelenen=$maskedLetters/${letters.size}",
            maskedLetters >= letters.size * 0.95,
        )
    }

    /**
     * ADIM 3B regresyonu: ONNX_TEXT konuşma baloncuğu (onnxBubble=false,
     * contourVerified=false) ama isBubbleType=true → gri/renkli dış arka plana
     * komşu kavisli siyah çerçeve korunmalı, iç harfler silinmeli.
     */
    @Test
    fun `onnx_text baloncukta kavisli cerceve korunur harfler silinir`() {
        val w = 240
        val h = 240
        val pixels = canvas(w, h, lightGray)
        val cx = 120
        val cy = 130
        val radius = 62.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val d = sqrt((x - cx).toDouble().pow(2) + (y - cy).toDouble().pow(2))
                if (d < radius - 1.5) put(pixels, w, x, y, white)
            }
        }
        val framePixels = mutableSetOf<Int>()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val d = sqrt((x - cx).toDouble().pow(2) + (y - cy).toDouble().pow(2))
                if (d >= radius - 1.5 && d <= radius + 1.5) {
                    put(pixels, w, x, y, black)
                    framePixels += y * w + x
                }
            }
        }
        val letterPixels = mutableSetOf<Int>()
        for (block in listOf(
            BubbleBox(100, 112, 140, 120),
            BubbleBox(100, 130, 140, 138),
            BubbleBox(100, 148, 140, 156),
        )) {
            fillRect(pixels, w, block, black)
            for (y in block.top until block.bottom) {
                for (x in block.left until block.right) letterPixels += y * w + x
            }
        }

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(
                bubbleRect = BubbleBox(70, 70, 170, 190),
                isBubbleType = true,
            ),
        )

        assertTrue("duvar bulunmali (wallCount=${result.wallCount})", result.wallCount > 0)
        val maskedFrame = framePixels.count { result.mask[it] }
        assertTrue(
            "siyah çerçeve korunmalı: maskelenen=${maskedFrame}/${framePixels.size}",
            maskedFrame <= framePixels.size * 0.05,
        )
        val maskedLetters = letterPixels.count { result.mask[it] }
        assertTrue(
            "iç harfler silinmeli: maskelenen=${maskedLetters}/${letterPixels.size}",
            maskedLetters >= letterPixels.size * 0.95,
        )
    }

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
    fun `kesik kenardaki ince harf cizgisi de temizlenir`() {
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

        // İnce gövdeler erozyonda kaybolsa da orijinal bileşen harf sayılır.
        assertTrue("ust satir harfi temizlenmeli", masked(withException, w, 20, 2))
        assertTrue("istisnasiz da ust satir harfi temizlenmeli", masked(withoutException, w, 20, 2))
        assertTrue(masked(withException, w, 20, 20))
        assertFalse("cerceve korunmali", masked(withException, w, 20, 0))
    }

    @Test
    fun `dikenli cerceve ceplerindeki harfler duvar sayilmadan silinir cerceve korunur`() {
        val w = 140
        val h = 100
        val gray = 0xFF808080.toInt()
        val pixels = canvas(w, h, gray)
        // Beyaz iç alan.
        fillRect(pixels, w, BubbleBox(30, 25, 110, 76), white)
        // Dışa taşan dikenler (aralarında gri dış cepler kalır).
        for (x in listOf(32, 48, 64, 80, 96)) {
            fillRect(pixels, w, BubbleBox(x, 14, x + 3, 25), black)
            fillRect(pixels, w, BubbleBox(x, 76, x + 3, 87), black)
        }
        // Kenarlara yakın harf gövdeleri (üstte/ altta, diken ceplerinin yanında).
        fillRect(pixels, w, BubbleBox(37, 24, 43, 36), black)
        fillRect(pixels, w, BubbleBox(68, 64, 74, 76), black)
        // Merkez kontrol harfi.
        fillRect(pixels, w, BubbleBox(70, 44, 76, 56), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(26, 20, 114, 80), fallbackLike = true),
        )

        assertTrue("ust kenar harfi silinmeli", masked(result, w, 39, 28))
        assertTrue("alt kenar harfi silinmeli", masked(result, w, 70, 70))
        assertTrue("merkez harfi silinmeli", masked(result, w, 72, 50))
        assertFalse("diken cercevesi korunmali", masked(result, w, 33, 16))
        assertFalse("baloncuk zemini maskelenmemeli", masked(result, w, 60, 50))
    }

    @Test
    fun `ince cerceveye degen ince harfler dikenlerle birlikte silinir cerceve korunur`() {
        val w = 160
        val h = 110
        val gray = 0xFF808080.toInt()
        val dark = 0xFF222222.toInt()
        val pixels = canvas(w, h, gray)
        // Alt köşede koyu arka plan.
        fillRect(pixels, w, BubbleBox(0, 88, w, h), dark)
        // Beyaz iç alan + ince (2px) çerçeve.
        fillRect(pixels, w, BubbleBox(30, 25, 130, 86), white)
        val frame = BubbleBox(30, 25, 130, 86)
        for (x in frame.left until frame.right) {
            put(pixels, w, x, frame.top, black); put(pixels, w, x, frame.top + 1, black)
            put(pixels, w, x, frame.bottom - 2, black); put(pixels, w, x, frame.bottom - 1, black)
        }
        for (y in frame.top until frame.bottom) {
            put(pixels, w, frame.left, y, black); put(pixels, w, frame.left + 1, y, black)
            put(pixels, w, frame.right - 2, y, black); put(pixels, w, frame.right - 1, y, black)
        }
        // Dikenler: çerçeveden dışa ince çubuklar.
        for (x in listOf(38, 58, 78, 98)) {
            fillRect(pixels, w, BubbleBox(x, 13, x + 3, 25), black)
            fillRect(pixels, w, BubbleBox(x, 86, x + 3, 98), black)
        }
        // İnce harf gövdeleri: üst/alt çerçeveye değiyor + merkezde ayrı harf.
        fillRect(pixels, w, BubbleBox(50, 26, 53, 40), black)
        fillRect(pixels, w, BubbleBox(90, 70, 93, 85), black)
        fillRect(pixels, w, BubbleBox(78, 48, 81, 62), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(26, 21, 134, 90), fallbackLike = true),
        )

        assertTrue("cerceveye degen ust harf silinmeli", masked(result, w, 51, 34))
        assertTrue("cerceveye degen alt harf silinmeli", masked(result, w, 91, 76))
        assertTrue("merkez harfi silinmeli", masked(result, w, 79, 55))
        assertFalse("ince cerceve korunmali", masked(result, w, 60, 25))
        assertFalse("diken korunmali", masked(result, w, 59, 16))
        assertFalse("baloncuk zemini maskelenmemeli", masked(result, w, 65, 55))
    }

    @Test
    fun `kirpim kenarini kesen baloncukta baskin renk murekkepe dusmez harfler silinir`() {
        val w = 120
        val h = 80
        val gray = 0xFF808080.toInt()
        val pixels = canvas(w, h, gray)
        // Kırpımın sol/sağ kenarını kesen beyaz baloncuk (flood iç zemini yutar).
        fillRect(pixels, w, BubbleBox(0, 15, w, 65), white)
        fillRect(pixels, w, BubbleBox(0, 63, w, 65), black)
        // Birbirine bağlı büyük harf gövdesi (H benzeri).
        fillRect(pixels, w, BubbleBox(30, 25, 36, 51), black)
        fillRect(pixels, w, BubbleBox(55, 25, 61, 51), black)
        fillRect(pixels, w, BubbleBox(30, 36, 61, 39), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(8, 20, 112, 60), fallbackLike = true),
        )

        assertTrue("harf govdesi silinmeli", masked(result, w, 32, 45))
        assertTrue("harf govdesi silinmeli", masked(result, w, 58, 45))
        assertFalse("alt cerceve korunmali", masked(result, w, 60, 63))
    }

    @Test
    fun `kapali kontur bolgesinde sizan ince antialias cebi de maskelenir`() {
        val w = 80
        val h = 60
        val pale = 0xFFECECEC.toInt()
        val pixels = canvas(w, h)
        // Kapalı ince siyah kontur; sağ kenarda 1px kırık.
        fillRect(pixels, w, BubbleBox(10, 5, 70, 6), black)
        fillRect(pixels, w, BubbleBox(10, 54, 70, 55), black)
        fillRect(pixels, w, BubbleBox(10, 5, 11, 55), black)
        fillRect(pixels, w, BubbleBox(69, 5, 70, 30), black)
        fillRect(pixels, w, BubbleBox(69, 31, 70, 55), black)
        // Kırıktan içeri giren, duvarlarla çevrili ince açık gri cep.
        fillRect(pixels, w, BubbleBox(60, 29, 69, 30), black)
        fillRect(pixels, w, BubbleBox(60, 30, 69, 31), pale)
        fillRect(pixels, w, BubbleBox(60, 31, 69, 32), black)
        // Harf gövdesi cebin ucuna değiyor (1px antialias halkası cebe düşer).
        fillRect(pixels, w, BubbleBox(55, 15, 60, 46), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(11, 6, 72, 56)),
        )

        assertTrue("kapali kontur beklenir", result.enclosedRegion)
        assertTrue("harf govdesi silinmeli", masked(result, w, 57, 30))
        assertTrue("sizan cep 1px maskelenmeli", masked(result, w, 60, 30))
        assertTrue("sizan cep 2px maskelenmeli", masked(result, w, 61, 30))
        assertFalse("baloncuk zemini maskelenmemeli", masked(result, w, 30, 20))
    }

    @Test
    fun `fallback rect 4px genisletilir dikdortgen disi uc harf maskelenir`() {
        val w = 60
        val h = 60
        val pixels = canvas(w, h)
        val rect = BubbleBox(10, 10, 50, 30)
        fillRect(pixels, w, BubbleBox(15, 15, 20, 25), black)
        // Dikdörtgenin 2px altında, ana gövdeden kopuk harf ucu.
        fillRect(pixels, w, BubbleBox(15, 30, 20, 33), black)

        val bubble = DetectedBubble(
            id = "b1", chapterId = 1L, pagePath = "p.png", pageIndex = 0,
            box = rect, type = BubbleType.FREE_TEXT, detectionSource = DetectionSource.FALLBACK,
        )
        val expanded = CropBitmaps.paramsFor(bubble, CleanMethod.AUTO, BubbleBox(0, 0, w, h))
        assertEquals(BubbleBox(6, 6, 54, 34), expanded.bubbleRect)

        val withExpansion = InpaintPixelCore.compute(pixels, w, h, expanded)
        assertTrue("genisletilmis rect icindeki uc maskelenmeli", masked(withExpansion, w, 17, 31))

        val withoutExpansion = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = rect, fallbackLike = true),
        )
        assertFalse("genisletilmeden uc duvar sayilmali", masked(withoutExpansion, w, 17, 31))

        val onnxParams = CropBitmaps.paramsFor(
            bubble.copy(type = BubbleType.BUBBLE, detectionSource = DetectionSource.ONNX),
            CleanMethod.AUTO,
            BubbleBox(0, 0, w, h),
        )
        assertEquals(rect, onnxParams.bubbleRect)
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
        // Dikenli korumada merkez yedeğe düşülür; genişletme/kilit sonrası
        // hedef ana gövde (üst şerit) içinde kalmalı, kuyruğa taşmamalı.
        assertTrue("hedef ana govde ustunde baslamali", result.targetRect.top >= box.top)
        assertTrue(
            "hedef alt kenari govde altini gecmemeli: ${result.targetRect}",
            result.targetRect.bottom <= 20,
        )
        assertTrue(
            "hedef yatayda merkezli kalmali",
            kotlin.math.abs(result.targetRect.centerX - box.centerX) <= 2f,
        )
    }

    @Test
    fun `hedef dikdortgen duz baloncuk zemininde siki kutunun disina genisler`() {
        // Beyaz oval baloncuk (4,4,56,56), İngilizce sıkı kutu merkezde (26,26,34,34).
        val w = 60
        val h = 60
        val pixels = canvas(w, h, 0xFF333333.toInt())
        val bubble = BubbleBox(4, 4, 56, 56)
        fillRect(pixels, w, bubble, white)
        ring(pixels, w, bubble)
        val tight = BubbleBox(20, 20, 40, 40)
        fillRect(pixels, w, BubbleBox(26, 26, 34, 34), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = tight, contourVerified = false),
        )
        assertTrue(
            "hedef sikı kutudan genis olmali: ${result.targetRect}",
            result.targetRect.width > tight.width,
        )
        assertTrue(
            "hedef kontur halkasinin icinde kalmali: ${result.targetRect}",
            result.targetRect.left > bubble.left &&
                result.targetRect.right < bubble.right &&
                result.targetRect.top > bubble.top &&
                result.targetRect.bottom < bubble.bottom,
        )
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

    // ---- Regresyon: beyaz oval + siyah cerceve + siki kutu icinde kenarlara degen ince harfler ----

    private data class OvalFixture(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val letterPixels: Set<Int>,
        val framePixels: Set<Int>,
        val tightRect: BubbleBox,
        val ovalBox: BubbleBox,
    )

    private fun ovalFixture(): OvalFixture {
        val w = 140
        val h = 100
        val page = 0xFF444444.toInt()
        val pixels = canvas(w, h, page)
        val cx = 70.0
        val cy = 50.0
        val rx = 55.0
        val ry = 38.0
        val framePixels = mutableSetOf<Int>()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (x - cx) / rx
                val dy = (y - cy) / ry
                val d = sqrt(dx.pow(2) + dy.pow(2))
                when {
                    d < 0.88 -> pixels[y * w + x] = white
                    d <= 1.0 -> {
                        pixels[y * w + x] = black
                        framePixels += y * w + x
                    }
                }
            }
        }
        val tightRect = BubbleBox(30, 32, 110, 68)
        val letterPixels = mutableSetOf<Int>()
        fun letter(rect: BubbleBox, color: Int = black) {
            fillRect(pixels, w, rect, color)
            for (y in rect.top until rect.bottom) {
                for (x in rect.left until rect.right) {
                    letterPixels += y * w + x
                }
            }
        }
        // Kenarlara değen harfler dahil 2-3px ince gövdeler.
        letter(BubbleBox(30, 44, 33, 58)) // sol kenara değen
        letter(BubbleBox(107, 44, 110, 58)) // sağ kenara değen
        letter(BubbleBox(48, 32, 62, 35)) // üst kenara değen
        letter(BubbleBox(48, 65, 62, 68)) // alt kenara değen
        letter(BubbleBox(38, 38, 41, 62))
        letter(BubbleBox(56, 38, 59, 62))
        letter(BubbleBox(38, 48, 102, 51))
        letter(BubbleBox(72, 38, 75, 62))
        letter(BubbleBox(86, 38, 89, 62))
        // Antialias gri saçak (bir harfin çevresine).
        letter(BubbleBox(76, 39, 77, 61), color = lightGray)
        return OvalFixture(
            pixels = pixels,
            width = w,
            height = h,
            letterPixels = letterPixels,
            framePixels = framePixels,
            tightRect = tightRect,
            ovalBox = BubbleBox(15, 12, 125, 88),
        )
    }

    private fun assertCleanCoverage(fixture: OvalFixture, result: InpaintCoreResult, label: String) {
        val lettersMasked = fixture.letterPixels.count { result.mask[it] }
        val letterFraction = lettersMasked.toFloat() / fixture.letterPixels.size.coerceAtLeast(1)
        val frameMasked = fixture.framePixels.count { result.mask[it] }
        val frameFraction = frameMasked.toFloat() / fixture.framePixels.size.coerceAtLeast(1)
        assertTrue(
            "$label: harf temizligi %95 olmali (gercek: ${"%.3f".format(letterFraction)})",
            letterFraction >= 0.95f,
        )
        assertTrue(
            "$label: cerceve korunmali (maskeli oran: ${"%.3f".format(frameFraction)})",
            frameFraction <= 0.05f,
        )
    }

    @Test
    fun `regresyon fallback siki kutu kenar harfleri dahil %95 temizler cerceveyi korur`() {
        val fixture = ovalFixture()
        val result = InpaintPixelCore.compute(
            fixture.pixels, fixture.width, fixture.height,
            InpaintCoreParams(bubbleRect = fixture.tightRect, fallbackLike = true),
        )
        assertCleanCoverage(fixture, result, "FALLBACK")
    }

    @Test
    fun `regresyon onnx bubble yolu %95 temizler cerceveyi korur`() {
        val fixture = ovalFixture()
        val result = InpaintPixelCore.compute(
            fixture.pixels, fixture.width, fixture.height,
            InpaintCoreParams(bubbleRect = fixture.ovalBox, onnxBubble = true),
        )
        assertCleanCoverage(fixture, result, "ONNX")
        assertEquals(BubbleShapeKind.OVAL_BUBBLE, result.shape)
    }

    // ---- Dokulu/koyu sayfa çevresi: baskın renk kutu içinden gelmeli ----

    private fun assertNearWhite(label: String, argb: Int) {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        assertTrue("$label: baskın renk beyaza yakin olmali (RGB=$r,$g,$b)", r >= 230 && g >= 230 && b >= 230)
    }

    private fun assertNearBlack(label: String, argb: Int) {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        assertTrue("$label: baskın renk koyu olmali (RGB=$r,$g,$b)", r <= 40 && g <= 40 && b <= 40)
    }

    private fun assertFixtureMasked(fixture: RenderCleanFixture, result: InpaintCoreResult, label: String) {
        val lettersMasked = fixture.letterPixels.count { result.mask[it] }
        val fraction = lettersMasked.toFloat() / fixture.letterPixels.size.coerceAtLeast(1)
        assertTrue(
            "$label: harf temizligi %95 olmali (gercek: ${"%.3f".format(fraction)})",
            fraction >= 0.95f,
        )
        val frameMasked = fixture.framePixels.count { result.mask[it] }
        assertTrue("$label: cerceve korunmali (maskeli: $frameMasked)", frameMasked == 0)
        // Delikler maskelenebilir (dilatasyon); önemli olan baskın renkle dolması,
        // yani siyah boyanmaması. Renk kontrolü piksel-gerçek testinde yapılır.
    }

    @Test
    fun `dokulu koyu cevrede beyaz baloncukta dominant beyaz kalir fallback`() {
        val fixture = RenderCleanFixtures.forward()
        val result = InpaintPixelCore.compute(
            fixture.pixels, fixture.width, fixture.height,
            InpaintCoreParams(bubbleRect = fixture.tightRect, fallbackLike = true),
        )
        assertNearWhite("FALLBACK", result.dominantBg)
        assertEquals(CleanMethod.SOLID, result.method)
        assertFixtureMasked(fixture, result, "FALLBACK")
    }

    @Test
    fun `dokulu koyu cevrede beyaz baloncukta dominant beyaz kalir onnx`() {
        // Yeni global çizim kapısı: kutu içinde baskın zemin oranı düşükse (burada 0,45)
        // SOLID beyaz yerine TELEA/LaMa adayı seçilir - çizim dokusu korunur.
        val fixture = RenderCleanFixtures.forward()
        val result = InpaintPixelCore.compute(
            fixture.pixels, fixture.width, fixture.height,
            InpaintCoreParams(bubbleRect = fixture.ovalBox, onnxBubble = true),
        )
        assertNearWhite("ONNX", result.dominantBg)
        assertEquals(CleanMethod.TELEA, result.method)
        assertFixtureMasked(fixture, result, "ONNX")
    }

    @Test
    fun `ters fixture siyah zemin acik harfler dominant koyu kalir`() {
        val fixture = RenderCleanFixtures.inverse()
        val result = InpaintPixelCore.compute(
            fixture.pixels, fixture.width, fixture.height,
            InpaintCoreParams(bubbleRect = fixture.tightRect, fallbackLike = true),
        )
        assertNearBlack("TERS", result.dominantBg)
        assertEquals(CleanMethod.SOLID, result.method)
        assertFixtureMasked(fixture, result, "TERS")
    }

    @Test
    fun `buyuk beyaz baloncuk icinde dominant beyaz kalir harfler temizlenir`() {
        val fixture = RenderCleanFixtures.bigWhiteBubble()
        val result = InpaintPixelCore.compute(
            fixture.pixels, fixture.width, fixture.height,
            InpaintCoreParams(bubbleRect = fixture.tightRect, fallbackLike = true),
        )
        assertNearWhite("BEYAZ BALONCUK", result.dominantBg)
        assertEquals(CleanMethod.SOLID, result.method)
        assertFixtureMasked(fixture, result, "BEYAZ BALONCUK")
    }

    /**
     * FAZ A2 regresyonu: sızıntılı (leakedIntoRect=true) beyaz baloncukta koyu
     * siyah harfler %98+ maskelenir, dış siyah çerçeve %95+ korunur.
     */
    @Test
    fun `sizintili beyaz baloncukta harfler maskelenir cerceve korunur`() {
        val w = 120
        val h = 120
        val dark = 0xFF3C3C3C.toInt()
        val pixels = canvas(w, h, dark)
        fillRect(pixels, w, BubbleBox(22, 22, 98, 98), white)
        ring(pixels, w, BubbleBox(20, 20, 100, 100), black, thickness = 2)
        for (y in 0..30) {
            val value = (60 + y * 175f / 30f).toInt().coerceIn(0, 255)
            val color = (0xFF shl 24) or (value shl 16) or (value shl 8) or value
            for (x in 58..62) put(pixels, w, x, y, color)
        }
        val letters = mutableSetOf<Int>()
        for (block in listOf(BubbleBox(35, 40, 55, 60), BubbleBox(65, 40, 85, 60))) {
            fillRect(pixels, w, block, black)
            for (y in block.top until block.bottom) for (x in block.left until block.right) letters += y * w + x
        }
        val frame = mutableSetOf<Int>()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val onRing = x in 20..21 || x in 98..99 || y in 20..21 || y in 98..99
                val inRing = x in 20..99 && y in 20..99
                val corridor = x in 58..62 && y <= 30
                if (onRing && inRing && !corridor && pixels[y * w + x] == black) frame += y * w + x
            }
        }

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(25, 25, 95, 95), isBubbleType = true),
        )

        assertTrue("sızıntı senaryosu üretilemedi", result.leakedIntoRect)
        val maskedLetters = letters.count { result.mask[it] }
        assertTrue(
            "harfler maskelenmeli: $maskedLetters/${letters.size}",
            maskedLetters >= letters.size * 0.98,
        )
        val maskedFrame = frame.count { result.mask[it] }
        assertTrue(
            "çerçeve korunmalı: maskelenen=$maskedFrame/${frame.size}",
            maskedFrame <= frame.size * 0.05,
        )
    }

    @Test
    fun `siyah bant icinde dominant siyah kalir acik harfler temizlenir`() {
        // Yeni global çizim kapısı: kutuda çizim/orta-ton oranı yüksekse (burada 0,34)
        // SOLID yerine TELEA/LaMa adayı seçilir.
        val fixture = RenderCleanFixtures.blackBand()
        val result = InpaintPixelCore.compute(
            fixture.pixels, fixture.width, fixture.height,
            InpaintCoreParams(bubbleRect = fixture.tightRect, fallbackLike = true),
        )
        assertNearBlack("SIYAH BANT", result.dominantBg)
        assertEquals(CleanMethod.TELEA, result.method)
        assertFixtureMasked(fixture, result, "SIYAH BANT")
    }

    // ---- Regresyon: küçük/kalın "OH." kutusunda flood zemini yutarsa ----

    /**
     * Küçük ve kalın harf bloğu: kırpım tamamen baloncuk zemini iken kütü kutusunun
     * içindeki zemin de kaba flood'a gider. Eski kod interior∩kutu histogramından
     * mürekkebi baskın renk seçiyor, "O" deliğini de boyuyordu.
     */
    private fun boldOhPixels(ground: Int, ink: Int): IntArray {
        val w = 100
        val h = 80
        val pixels = canvas(w, h, ground)
        // O: kalın halka + zeminden oluşan delik.
        fillRect(pixels, w, BubbleBox(44, 33, 62, 57), ink)
        fillRect(pixels, w, BubbleBox(47, 36, 59, 54), ground)
        // H: iki kalın dikey + orta çubuk.
        fillRect(pixels, w, BubbleBox(66, 33, 70, 57), ink)
        fillRect(pixels, w, BubbleBox(76, 33, 80, 57), ink)
        fillRect(pixels, w, BubbleBox(70, 43, 76, 47), ink)
        return pixels
    }

    private val boldOhBox = BubbleBox(40, 30, 80, 60)

    @Test
    fun `kucuk kalin kutu flood zeminini yutsa da baskin renk zemin kalir`() {
        val pixels = boldOhPixels(ground = white, ink = black)
        val result = InpaintPixelCore.compute(
            pixels, 100, 80,
            InpaintCoreParams(bubbleRect = boldOhBox),
        )

        assertTrue("kapali bolge beklenir", result.enclosedRegion)
        assertEquals("baskin renk beyaz zemin kalmali", white, result.dominantBg)
        assertTrue("O halkasi maskelenmeli", masked(result, 100, 45, 45))
        assertTrue("H govdesi maskelenmeli", masked(result, 100, 68, 45))
        assertFalse("O deligi boyanmamali", masked(result, 100, 53, 45))
    }

    @Test
    fun `kucuk kalin kutuda siyah zemin de korunur kural renk agnostik`() {
        val pixels = boldOhPixels(ground = black, ink = white)
        val result = InpaintPixelCore.compute(
            pixels, 100, 80,
            InpaintCoreParams(bubbleRect = boldOhBox),
        )

        assertTrue("kapali bolge beklenir", result.enclosedRegion)
        assertEquals("baskin renk siyah zemin kalmali", black, result.dominantBg)
        assertTrue("acik harf govdesi maskelenmeli", masked(result, 100, 45, 45))
        assertTrue("acik harf govdesi maskelenmeli", masked(result, 100, 68, 45))
        assertFalse("O deligi (siyah zemin) boyanmamali", masked(result, 100, 53, 45))
    }

    @Test
    fun `siki kutuda interior yalniz murekkep olsa da metin rengi baskin secilmez`() {
        // Kutu tamamen beyaz zemin içinde: kaba flood zemini yutar, interior
        // yalnız kalın harf bloğu kalır. Baskın renk mürekkebe düşmemeli.
        val w = 100
        val h = 80
        val pixels = canvas(w, h)
        fillRect(pixels, w, BubbleBox(43, 34, 57, 50), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(40, 30, 80, 60)),
        )

        assertEquals("baskin renk zemin (beyaz) kalmali", white, result.dominantBg)
        assertTrue("harf blogu maskelenmeli", masked(result, w, 50, 40))
    }

    @Test
    fun `siyah kartvizitte baskin renk parmak kenarindan degil merkezden gelir`() {
        // Kart (siyah) merkezde; kutunun alt/yan kenarlarında açık ten/giyim var.
        val w = 80
        val h = 80
        val skin = 0xFFE8B48C.toInt()
        val pixels = canvas(w, h, skin)
        val box = BubbleBox(10, 10, 70, 60)
        fillRect(pixels, w, BubbleBox(10, 10, 70, 44), black)
        // Altın harf çizgileri (kart üst bloğu).
        fillRect(pixels, w, BubbleBox(24, 18, 56, 20), 0xFFD4A017.toInt())
        fillRect(pixels, w, BubbleBox(24, 28, 48, 30), 0xFFD4A017.toInt())

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, contourVerified = false),
        )
        val lum = com.example.panelceviri.domain.render.BubbleTextStyle.luminance(result.dominantBg)
        assertTrue("dominant koyu kalmali (lum=$lum)", lum < 110f)
    }

    @Test
    fun `buyuk ten bileseni harf sayilmaz maskeye girmez`() {
        // Beyaz baloncuk içinde küçük siyah harf + büyük ten rengi kitle.
        val w = 80
        val h = 80
        val pixels = canvas(w, h, 0xFF333333.toInt())
        val box = BubbleBox(10, 10, 70, 70)
        fillRect(pixels, w, box, white)
        ring(pixels, w, box)
        fillRect(pixels, w, BubbleBox(34, 34, 46, 46), black)
        val skin = 0xFFE8B48C.toInt()
        fillRect(pixels, w, BubbleBox(14, 48, 66, 66), skin)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, contourVerified = false),
        )
        assertTrue("harf maskelenmeli", masked(result, w, 40, 40))
        assertFalse("ten kitlesi maskelenmemeli", masked(result, w, 40, 56))
    }

    @Test
    fun `iki lob ayirici cizgisi korunur harfler maskelenir`() {
        val w = 60
        val h = 60
        val pixels = canvas(w, h)
        val box = BubbleBox(4, 4, 56, 56)
        ring(pixels, w, box)
        // İki lobu ayıran ince yatay çizgi (kutu ortası, kenara değmez).
        fillRect(pixels, w, BubbleBox(8, 29, 52, 31), black)
        fillRect(pixels, w, BubbleBox(24, 12, 34, 22), black)
        fillRect(pixels, w, BubbleBox(24, 38, 34, 48), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = box, onnxBubble = true),
        )

        assertTrue("ust lob harfi maskeli olmali", masked(result, w, 29, 17))
        assertTrue("alt lob harfi maskeli olmali", masked(result, w, 29, 43))
        assertFalse("ayirici cizgi maskeli olmamali", masked(result, w, 30, 30))
        assertFalse("dis cerceve maskeli olmamali", masked(result, w, 4, 4))
    }

    @Test
    fun `genis dikenli baloncuk kutusunda halka korunur harfler maskelenir`() {
        val w = 100
        val h = 100
        val pixels = canvas(w, h)
        ring(pixels, w, BubbleBox(10, 10, 90, 90), thickness = 3)
        fillRect(pixels, w, BubbleBox(38, 42, 44, 48), black)
        fillRect(pixels, w, BubbleBox(48, 42, 54, 48), black)
        fillRect(pixels, w, BubbleBox(58, 42, 64, 48), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(8, 8, 92, 92), onnxBubble = true),
        )

        assertTrue("harf maskelenmeli", masked(result, w, 41, 45))
        assertFalse("halka korunmali", masked(result, w, 10, 50))
    }

    @Test
    fun `kirpim kenari kesik dikenli baloncukta harf maskelenir`() {
        // Kırpım konturu keser: kenarlarda diken parçaları, ortada sıkı kutu harfleri.
        val w = 72
        val h = 48
        val pixels = canvas(w, h)
        fillRect(pixels, w, BubbleBox(0, 0, 6, 20), black)
        fillRect(pixels, w, BubbleBox(66, 28, 72, 48), black)
        fillRect(pixels, w, BubbleBox(20, 18, 26, 24), black)
        fillRect(pixels, w, BubbleBox(28, 18, 34, 24), black)
        fillRect(pixels, w, BubbleBox(36, 18, 42, 24), black)
        fillRect(pixels, w, BubbleBox(20, 28, 26, 34), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(16, 14, 48, 38), onnxBubble = true),
        )

        assertTrue("harf govdesi maskelenmeli", masked(result, w, 23, 21))
        assertTrue("alt satir maskelenmeli", masked(result, w, 23, 31))
    }

    @Test
    fun `dikenli baloncukta siki kutudaki metin govdesi maskelenir`() {
        // Gercek kirpim: siki kutu + 12px pay, kontur kirpim disinda.
        val w = 72
        val h = 48
        val pixels = canvas(w, h)
        fillRect(pixels, w, BubbleBox(20, 18, 26, 24), black)
        fillRect(pixels, w, BubbleBox(28, 18, 34, 24), black)
        fillRect(pixels, w, BubbleBox(36, 18, 42, 24), black)
        fillRect(pixels, w, BubbleBox(20, 28, 26, 34), black)
        fillRect(pixels, w, BubbleBox(28, 28, 34, 34), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(16, 14, 48, 38), onnxBubble = true),
        )

        assertTrue("siki kutu harfi maskelenmeli", masked(result, w, 23, 21))
        assertTrue("alt satir harfi maskelenmeli", masked(result, w, 31, 31))
    }

    @Test
    fun `kenar bandina degen harf govdesi cerceve sayilmaz maskelenir`() {
        // Sıkı kutu: harf kutu üst kenarına değer ama çerçeve (halka) dışarıdadır.
        val w = 60
        val h = 60
        val pixels = canvas(w, h)
        ring(pixels, w, BubbleBox(2, 2, 58, 58))
        // 3px ince govde: erozyonda tohumsuz kalir, bant karari belirler.
        fillRect(pixels, w, BubbleBox(28, 10, 31, 20), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(10, 10, 50, 50), onnxBubble = true),
        )

        assertTrue("kenara degen harf maskelenmeli", masked(result, w, 29, 15))
        assertFalse("dis cerceve korunmali", masked(result, w, 2, 30))
    }

    @Test
    fun `kutu kenarina degen koyu kapali kontur flood calismazken de duvardir`() {
        // Crop tamamen baloncuk zemininden: kaba flood tohum bulamaz (floodActive=false).
        // Halka kırpım kenarında; sınıf-0 olmayan (sıkı) kutuda da korunmalı.
        val w = 40
        val h = 40
        val pixels = canvas(w, h)
        ring(pixels, w, BubbleBox(0, 0, 40, 40), thickness = 2)
        fillRect(pixels, w, BubbleBox(16, 16, 24, 24), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(2, 2, 38, 38)),
        )

        assertFalse("cerceve maskelenmemeli", masked(result, w, 0, 20))
        assertFalse("cerceve maskelenmemeli", masked(result, w, 20, 1))
        assertTrue("harf maskelenmeli", masked(result, w, 20, 20))
        assertEquals(BubbleShapeKind.RECTANGLE, result.shape)
    }

    @Test
    fun `kapali baloncukta genisletme siniri yuzde 28 olur`() {
        val expanded = BubbleBox(0, 0, 200, 200)
        val rect = BubbleBox(50, 50, 150, 150)
        assertEquals(BubbleBox(35, 35, 165, 165), InpaintPixelCore.clampExpansionToBubble(expanded, rect))
        assertEquals(
            BubbleBox(22, 22, 178, 178),
            InpaintPixelCore.clampExpansionToBubble(expanded, rect, enclosedRegion = true),
        )
    }

    @Test
    fun `dogrulanmis konturda maske kutu disina tasmamalidir`() {
        val w = 70
        val h = 70
        val pixels = canvas(w, h)
        ring(pixels, w, BubbleBox(2, 2, 68, 68))
        // Kutu (15,30)-(55,50) disinda ama halka icinde kalan govde.
        fillRect(pixels, w, BubbleBox(30, 12, 38, 20), black)
        fillRect(pixels, w, BubbleBox(30, 36, 38, 44), black)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(
                bubbleRect = BubbleBox(15, 30, 55, 50),
                contourVerified = true,
            ),
        )

        assertFalse("kutu disi govde maskelenmemeli", masked(result, w, 34, 16))
        assertTrue("kutu ici govde maskelenmeli", masked(result, w, 34, 40))
    }

    @Test
    fun `gri dis arka planda ustu acik oval baloncukta siyah cerceve korunur harfler temizlenir`() {
        val w = 120
        val h = 100
        val pixels = canvas(w, h, lightGray)
        val cx = 60.0
        val cy = 34.0
        val rx = 46.0
        val ry = 36.0
        val framePixels = mutableListOf<Int>()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (x - cx) / rx
                val dy = (y - cy) / ry
                val d = sqrt(dx * dx + dy * dy)
                when {
                    d < 0.86 -> pixels[y * w + x] = white
                    d <= 1.0 -> {
                        pixels[y * w + x] = black
                        framePixels += y * w + x
                    }
                }
            }
        }
        val letterPixels = mutableSetOf<Int>()
        for (rect in listOf(
            BubbleBox(40, 28, 50, 41),
            BubbleBox(55, 28, 62, 41),
            BubbleBox(67, 28, 77, 41),
        )) {
            fillRect(pixels, w, rect, black)
            for (y in rect.top until rect.bottom) {
                for (x in rect.left until rect.right) {
                    letterPixels += y * w + x
                }
            }
        }

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(12, 0, 108, 70), onnxBubble = true),
        )

        val lettersMasked = letterPixels.count { result.mask[it] }
        val letterFraction = lettersMasked.toFloat() / letterPixels.size.coerceAtLeast(1)
        assertTrue(
            "harf temizligi %95 olmali (gercek: ${"%.3f".format(letterFraction)})",
            letterFraction >= 0.95f,
        )
        // Cerceve pikselleri duvar maskesine girmeli, harf maskesine girmemeli.
        val frameMasked = framePixels.count { result.mask[it] }
        val frameFraction = frameMasked.toFloat() / framePixels.size.coerceAtLeast(1)
        assertTrue(
            "siyah cerceve korunmali (maskeli oran: ${"%.3f".format(frameFraction)})",
            frameFraction <= 0.05f,
        )
        assertFalse("sol cerceve maskelenmemeli", masked(result, w, 14, 34))
        assertFalse("alt cerceve maskelenmemeli", masked(result, w, 60, 69))
    }

    @Test
    fun `saf siyah zemin uzerinde parlak kirmizi yazi SOLID kalir`() {
        val w = 200
        val h = 100
        val bg = 0xFF000000.toInt()
        val brightRed = 0xFFFF3030.toInt()
        val pixels = canvas(w, h, bg)
        // %28 kırmızı blok: nearRatio = 0.72 >= 0.68, artworkRatio yüksek olsa da SOLID.
        for (y in 10 until 90) {
            for (x in 20 until 90) put(pixels, w, x, y, brightRed)
        }
        assertEquals(
            CleanMethod.SOLID,
            InpaintPixelCore.resolveMethod(
                forced = CleanMethod.AUTO,
                pixels = pixels,
                width = w,
                height = h,
                rect = BubbleBox(0, 0, w, h),
                dominantBg = bg,
                enclosedRegion = true,
                isBubbleType = true,
            ),
        )
    }

    @Test
    fun `acik cizim beyaz zemin tek renk esigini asar ve kapali baloncuk hizli kalir`() {
        val w = 100
        val h = 100
        val gray = 0xFF808080.toInt()
        val openPixels = canvas(w, h, white)
        for (y in 0 until h) {
            for (x in 0 until 25) put(openPixels, w, x, y, gray)
        }
        val openCounters = InpaintPixelCore.MethodCounters()
        val openMethod = InpaintPixelCore.resolveMethod(
            forced = CleanMethod.AUTO,
            pixels = openPixels,
            width = w,
            height = h,
            rect = BubbleBox(0, 0, w, h),
            dominantBg = white,
            enclosedRegion = false,
            isBubbleType = true,
            counters = openCounters,
        )
        assertEquals(CleanMethod.TELEA, openMethod)
        assertTrue(openCounters.nearRatio!! >= 0.68f)
        assertTrue(openCounters.artworkRatio!! >= 0.15f)

        val enclosedMethod = InpaintPixelCore.resolveMethod(
            forced = CleanMethod.AUTO,
            pixels = openPixels,
            width = w,
            height = h,
            rect = BubbleBox(0, 0, w, h),
            dominantBg = white,
            enclosedRegion = true,
            isBubbleType = true,
        )
        assertEquals(CleanMethod.SOLID, enclosedMethod)

        val lowArtworkPixels = canvas(w, h, white)
        for (y in 0 until h) {
            for (x in 0 until 10) put(lowArtworkPixels, w, x, y, gray)
        }
        assertEquals(
            CleanMethod.SOLID,
            InpaintPixelCore.resolveMethod(
                forced = CleanMethod.AUTO,
                pixels = lowArtworkPixels,
                width = w,
                height = h,
                rect = BubbleBox(0, 0, w, h),
                dominantBg = white,
                enclosedRegion = false,
                isBubbleType = true,
            ),
        )
    }

    @Test
    fun `mor cizim uzerinde beyaz konturlu yazi TELEA`() {
        val w = 200
        val h = 100
        val purple = 0xFF734B64.toInt()
        val pixels = canvas(w, h, purple)
        // Beyaz harf/kontur alanı ~%65: nearRatio = 0.35 < 0.58 -> TELEA.
        for (y in 0 until h) {
            for (x in 70 until w) put(pixels, w, x, y, white)
        }
        assertEquals(
            CleanMethod.TELEA,
            InpaintPixelCore.resolveMethod(
                forced = CleanMethod.AUTO,
                pixels = pixels,
                width = w,
                height = h,
                rect = BubbleBox(0, 0, w, h),
                dominantBg = purple,
                enclosedRegion = true,
                isBubbleType = true,
            ),
        )
    }

    @Test
    fun `renkli cizim uzerindeki konturlu yazi SOLID'e dusmez`() {
        val w = 300
        val h = 120
        val purple = 0xFF734B64.toInt() // RGB(115, 75, 100)
        val pixels = canvas(w, h, purple)
        // Beyaz dis konturlu siyah harfler kutunun buyuk kismini kaplar.
        for (y in 20 until 100) {
            for (x in 20 until 280) put(pixels, w, x, y, white)
        }
        for (y in 40 until 80) {
            for (x in 40 until 260) {
                if ((x / 20) % 2 == 0) put(pixels, w, x, y, black)
            }
        }
        assertEquals(
            CleanMethod.TELEA,
            InpaintPixelCore.resolveMethod(
                forced = CleanMethod.AUTO,
                pixels = pixels,
                width = w,
                height = h,
                rect = BubbleBox(0, 0, w, h),
                dominantBg = purple,
                enclosedRegion = true,
                isBubbleType = true,
            ),
        )
    }

    @Test
    fun `siyah zemin uzerinde ince kirmizi harfler SOLID kalir`() {
        val w = 300
        val h = 120
        val bg = 0xFF050505.toInt()
        val red = 0xFFE55050.toInt()
        val pixels = canvas(w, h, bg)
        // 3 bant x 10 px x 100 px = 3000 / 36000 = %8,3 ince harf govdesi.
        for (band in 0 until 3) {
            val y0 = 30 + band * 20
            for (y in y0 until y0 + 10) {
                for (x in 100 until 200) put(pixels, w, x, y, red)
            }
        }
        assertEquals(
            CleanMethod.SOLID,
            InpaintPixelCore.resolveMethod(
                forced = CleanMethod.AUTO,
                pixels = pixels,
                width = w,
                height = h,
                rect = BubbleBox(0, 0, w, h),
                dominantBg = bg,
                enclosedRegion = true,
                isBubbleType = true,
            ),
        )
    }

    @Test
    fun `resolveMethod gri cevreli temiz baloncuk SOLID dokulu serbest metin TELEA`() {
        val w = 120
        val h = 120
        // Temiz beyaz konuşma baloncuğu: kutu içi tamamen beyaz, dış çevre gri.
        // Halka düzlüğü 0 olurdu; yeni kural içi temiz baloncuğu SOLID'te tutar.
        val bubblePixels = canvas(w, h, lightGray)
        for (y in 10 until 110) {
            for (x in 10 until 110) put(bubblePixels, w, x, y, white)
        }
        val bubble = InpaintPixelCore.resolveMethod(
            forced = CleanMethod.AUTO,
            pixels = bubblePixels,
            width = w,
            height = h,
            rect = BubbleBox(10, 10, 110, 110),
            dominantBg = white,
            enclosedRegion = false,
            isBubbleType = true,
        )
        assertEquals(CleanMethod.SOLID, bubble)

        // Dokulu arka planlı serbest metin: kutu içi beyaz + açık gri dama deseni,
        // flatness 0.5 -> TELEA (LaMa yönlendirmesi).
        val midtone = 0xFFE1E1E1.toInt() // colorDistance(beyaz, ~52) -> mid bandı
        val freePixels = canvas(w, h, white)
        for (y in 10 until 110) {
            for (x in 10 until 110) {
                if ((x + y) % 2 == 0) put(freePixels, w, x, y, midtone)
            }
        }
        val free = InpaintPixelCore.resolveMethod(
            forced = CleanMethod.AUTO,
            pixels = freePixels,
            width = w,
            height = h,
            rect = BubbleBox(10, 10, 110, 110),
            dominantBg = white,
            enclosedRegion = false,
            isBubbleType = false,
        )
        assertEquals(CleanMethod.TELEA, free)
    }

    /**
     * Sayfa 30 regresyonu: kapalı baloncuk içinde tek parça kalın kelime (QUIET!)
     * kutu alanının ~%37'si. Eski isHuge eşiği (rect/5 = %20) kelimeyi duvar
     * sayıp silinmekten koruyordu; kutu içinde kalan bileşen artık duvar
     * sayılmamalı ve kelime tamamen maskelenmelidir.
     */
    @Test
    fun `kapali baloncukta kalin bagli kelime duvar sayilmaz tamamen silinir`() {
        val w = 240
        val h = 240
        val gray = 0xFF808080.toInt()
        val pixels = canvas(w, h, gray)
        val cx = 120.0
        val cy = 125.0
        val radius = 96.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = x - cx
                val dy = y - cy
                val d = sqrt(dx * dx + dy * dy)
                when {
                    d < radius - 2 -> put(pixels, w, x, y, white)
                    d <= radius -> put(pixels, w, x, y, black)
                }
            }
        }
        val wordPixels = mutableSetOf<Int>()
        fun word(x0: Int, y0: Int, x1: Int, y1: Int) {
            fillRect(pixels, w, BubbleBox(x0, y0, x1, y1), black)
            for (y in y0 until y1) for (x in x0 until x1) wordPixels += y * w + x
        }
        word(70, 130, 170, 140)
        for (x0 in listOf(70, 95, 120, 145)) word(x0, 120, x0 + 10, 160)
        word(160, 150, 170, 160)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(60, 110, 180, 170), isBubbleType = true),
        )

        val wall = result.wallMask ?: error("wallMask beklenirdi")
        assertEquals("kelime duvar olmamali", 0, wordPixels.count { wall[it] })
        val maskedCount = wordPixels.count { result.mask[it] }
        assertTrue(
            "kelime %95 silinmeli: $maskedCount/${wordPixels.size}",
            maskedCount >= wordPixels.size * 0.95,
        )
    }

    /**
     * Sayfa 44 regresyonu: FREE_TEXT kutusunda bağlı kalın SFX (~%23 alan) duvar
     * sayılmamalı ve maskelenmelidir. Eski isHuge eşiği (rect/5 = %20) bileşeni
     * duvar sayıp silinmekten koruyordu.
     */
    @Test
    fun `serbest metinde kalin bagli sfx duvar sayilmaz maskelenir`() {
        val w = 220
        val h = 160
        val bg = 0xFFC8C8C8.toInt()
        val pixels = canvas(w, h, bg)
        val wordPixels = mutableSetOf<Int>()
        fun word(x0: Int, y0: Int, x1: Int, y1: Int) {
            fillRect(pixels, w, BubbleBox(x0, y0, x1, y1), black)
            for (y in y0 until y1) for (x in x0 until x1) wordPixels += y * w + x
        }
        // Tarak biçimli kalın bağlı SFX: üst bar + 7 diş, kapalı hücre yok.
        word(20, 78, 165, 84)
        for (k in 0 until 7) word(20 + k * 22, 78, 33 + k * 22, 134)

        val result = InpaintPixelCore.compute(
            pixels, w, h,
            InpaintCoreParams(bubbleRect = BubbleBox(10, 20, 210, 140), isBubbleType = false),
        )

        val wall = result.wallMask ?: error("wallMask beklenirdi")
        assertEquals("SFX duvar olmamali", 0, wordPixels.count { wall[it] })
        val maskedCount = wordPixels.count { result.mask[it] }
        assertTrue(
            "SFX %95 silinmeli: $maskedCount/${wordPixels.size}",
            maskedCount >= wordPixels.size * 0.95,
        )
    }
}
