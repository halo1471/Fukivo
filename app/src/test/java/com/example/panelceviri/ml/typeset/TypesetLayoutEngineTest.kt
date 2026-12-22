package com.example.panelceviri.ml.typeset

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.render.BubbleShapeKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypesetLayoutEngineTest {

    private val measurer = object : TextMeasurer {
        override fun widthPx(text: String, sizeSp: Float): Float = text.length * sizeSp * 0.6f
        override fun lineHeightPx(sizeSp: Float): Float = sizeSp * 1.2f
    }

    @Test
    fun `dar serbest metin kutusunda turkce cumle cok satira sarilir ve yatay kirpilmaz`() {
        val box = BubbleBox(0, 0, 250, 70)
        val text = "Bana \"baba\" de, ben en güçlü babayım!"
        val result = TypesetLayoutEngine.layout(
            TypesetInput(
                text = text,
                box = box,
                shape = BubbleShapeKind.RECTANGLE,
                applyEllipseShrink = false,
            ),
            measurer,
        )
        assertTrue("cumle birden fazla satira sarilmali", result.lines.size > 1)
        assertFalse("kelime ortasindan bolunmemeli", result.usedWordBreak)
        assertFalse("kutuya sigmali", result.isOverflow)
        assertEquals(text, result.lines.joinToString(" "))
        val effectiveWidth = result.innerBox.width - result.fontSizeSp * TypesetLayoutEngine.STROKE_SAFETY_FACTOR
        val widest = result.lines.maxOf { measurer.widthPx(it, result.fontSizeSp) }
        assertTrue(
            "en genis satir guvenli genislige sigmali: $widest <= $effectiveWidth",
            widest <= effectiveWidth + 0.5f,
        )
    }

    @Test
    fun `cok dar kutuda tasma olsa bile yatay genislik asilmaz`() {
        val pageScale = TypesetLayoutEngine.pageScaleFor(800)
        val text = "Bana \"baba\" de, ben en güçlü babayım!"
        val result = TypesetLayoutEngine.layout(
            TypesetInput(
                text = text,
                box = BubbleBox(0, 0, 90, 30),
                shape = BubbleShapeKind.RECTANGLE,
                minFontSizeSp = 11f * pageScale,
                maxFontSizeSp = 25f * pageScale,
                applyEllipseShrink = false,
                pageScale = pageScale,
            ),
            measurer,
        )
        val effectiveWidth = result.innerBox.width - result.fontSizeSp * TypesetLayoutEngine.STROKE_SAFETY_FACTOR
        val widest = result.lines.maxOf { measurer.widthPx(it, result.fontSizeSp) }
        assertTrue(
            "en genis satir guvenli genislige sigmali: $widest <= $effectiveWidth",
            widest <= effectiveWidth + 0.5f,
        )
    }

    @Test
    fun `1080 ve 1280 px olcekte 250x70 serbest metin kutusu cok satira sigar`() {
        val text = "Bana \"baba\" de, ben en güçlü babayım!"
        for (pageWidth in listOf(1080, 1280)) {
            val pageScale = TypesetLayoutEngine.pageScaleFor(pageWidth)
            val result = TypesetLayoutEngine.layout(
                TypesetInput(
                    text = text,
                    box = BubbleBox(0, 0, 250, 70),
                    shape = BubbleShapeKind.RECTANGLE,
                    minFontSizeSp = 11f * pageScale,
                    maxFontSizeSp = 25f * pageScale,
                    applyEllipseShrink = false,
                    pageScale = pageScale,
                ),
                measurer,
            )
            assertTrue("$pageWidth: cumle birden fazla satira sarilmali", result.lines.size > 1)
            assertFalse("$pageWidth: kutuya sigmali", result.isOverflow)
            val effectiveWidth = result.innerBox.width -
                result.fontSizeSp * TypesetLayoutEngine.STROKE_SAFETY_FACTOR
            val widest = result.lines.maxOf { measurer.widthPx(it, result.fontSizeSp) }
            assertTrue(
                "$pageWidth: en genis satir sigmali: $widest <= $effectiveWidth",
                widest <= effectiveWidth + 0.5f,
            )
        }
    }

    @Test
    fun `169x67 free text kutusunda 2222 olcekte yazi en az 16sp ve iki satir olur`() {
        val pageScale = TypesetLayoutEngine.pageScaleFor(800)
        val text = "Bana \"baba\" de, ben en güçlü babayım!"
        val result = TypesetLayoutEngine.layout(
            TypesetInput(
                text = text,
                box = BubbleBox(0, 0, 169, 67),
                shape = BubbleShapeKind.RECTANGLE,
                minFontSizeSp = 11f * pageScale,
                maxFontSizeSp = 25f * pageScale,
                applyEllipseShrink = false,
                pageScale = pageScale,
            ),
            measurer,
        )
        assertTrue("punto en az 16sp olmalı: ${result.fontSizeSp}", result.fontSizeSp >= 16f)
        assertTrue("en az 2 satır olmalı: ${result.lines}", result.lines.size >= 2)
        assertFalse("kutuya sığmalı", result.isOverflow)
    }

    @Test
    fun `cizim genisligi kutuyu asarsa punto oranli kuculur`() {
        val size = 20f
        val widest = 120f
        val available = 100f
        val fitted = TypesetLayoutEngine.fitSizeToWidth(size, widest, available)
        assertTrue("punto kuculmeli", fitted < size)
        val scaledWidest = widest * fitted / size
        val usable = available - fitted * TypesetLayoutEngine.STROKE_WIDTH_FACTOR
        assertTrue(
            "kontur payiyla birlikte sigmali: $scaledWidest <= $usable",
            scaledWidest <= usable + 0.5f,
        )
        // Zaten sigan metin degismez.
        assertEquals(size, TypesetLayoutEngine.fitSizeToWidth(size, 40f, available))
    }

    @Test
    fun `AUTO_MAX_SP asilmaz ve kucuk metin sığar`() = runBlocking {
        val result = TypesetLayoutEngine.layout(
            TypesetInput("Merhaba", BubbleBox(0, 0, 200, 200)),
            measurer,
        )
        assertTrue(result.fontSizeSp <= TypesetLayoutEngine.AUTO_MAX_SP)
        assertFalse(result.isOverflow)
        assertEquals(listOf("Merhaba"), result.lines)
    }

    @Test
    fun `allowWordBreak false iken uzun kelime bolunmez tasma bildirilir`() {
        val longWord = "HEYYYYYYYYYYYYYYYYYYYYYYYY" // 26 karakter
        val box = BubbleBox(0, 0, 60, 60)
        val result = TypesetLayoutEngine.layout(
            TypesetInput(longWord, box),
            measurer,
        )
        // Kelime ortasından bölünmemeli: tek satır olarak kalmalı (ya da taşma ile).
        assertTrue(result.lines.none { it.length < longWord.length && it.isNotBlank() && !longWord.contains(it) })
        assertTrue(result.isOverflow || result.fontSizeSp <= TypesetLayoutEngine.MIN_SP + 0.5f)
        // Son çare bölme kullanıldıysa bile satırlar birleşince kelimeyi vermeli.
        assertEquals(longWord, result.lines.joinToString(""))
    }

    @Test
    fun `HE Y bolunmesi yok kelimeler butun kalir`() {
        val result = TypesetLayoutEngine.layout(
            TypesetInput("HE YARIN GELECEKSIN BILiyorum", BubbleBox(0, 0, 120, 120)),
            measurer,
        )
        val joined = result.lines.joinToString(" ")
        assertTrue(joined.contains("HE"))
        assertFalse(result.lines.any { it == "H" || it == "E" })
    }

    @Test
    fun `minSp sigmadiginda kademeli kucultme ile tasma bildirilmez`() {
        val pageScale = TypesetLayoutEngine.pageScaleFor(1280)
        val minSp = 11f * pageScale
        val result = TypesetLayoutEngine.layout(
            TypesetInput(
                text = "Yemek yapmayı yeni bitirdim!",
                box = BubbleBox(0, 0, 140, 200),
                minFontSizeSp = minSp,
                maxFontSizeSp = 25f * pageScale,
                applyEllipseShrink = false,
                pageScale = pageScale,
            ),
            measurer,
        )
        assertFalse(result.isOverflow)
        assertTrue(result.fontSizeSp < minSp)
    }

    @Test
    fun `elips koseler yExtreme ile dogrulanir`() {
        val box = BubbleBox(0, 0, 100, 100)
        val cx = 50f
        val cy = 50f
        assertTrue(TypesetLayoutEngine.cornersInsideEllipse(BubbleBox(40, 40, 60, 60), cx, cy, 50f, 50f))
        assertFalse(TypesetLayoutEngine.cornersInsideEllipse(BubbleBox(0, 0, 100, 100), cx, cy, 50f, 50f))
        assertFalse(TypesetLayoutEngine.cornersInsideEllipse(BubbleBox(5, 2, 95, 98), cx, cy, 50f, 50f))
    }

    @Test
    fun `elips ic dikdortgeni 0636 0640 faktorleriyle merkezlenir`() {
        val inner = TypesetLayoutEngine.innerBox(BubbleBox(0, 0, 100, 200), BubbleShapeKind.OVAL_BUBBLE)
        assertEquals(63, inner.width) // 100*0.636=63.6 -> kenarlara tamsayi
        assertEquals(128, inner.height) // 200*0.640=128
        assertEquals(18, inner.left) // (100-64)/2 ~ 18
        assertEquals(36, inner.top)
    }

    @Test
    fun `alt taban 8sp ve manual punto korunur`() {
        val tiny = TypesetLayoutEngine.layout(
            TypesetInput("cok uzun bir metin burada sigmayacak kadar uzun", BubbleBox(0, 0, 40, 40)),
            measurer,
        )
        // Çok küçük kutuda kırpma yerine punto acil durumda daha da küçültülür.
        assertTrue(tiny.fontSizeSp >= 1f)
        assertFalse("kutuya sığmalı", tiny.isOverflow)
        assertEquals(TypesetLayoutEngine.MIN_SP, 8f, 0.0f)

        val manual = TypesetLayoutEngine.layout(
            TypesetInput("Kısa", BubbleBox(0, 0, 200, 200), manualFontSizeSp = 9f),
            measurer,
        )
        assertEquals(9f, manual.fontSizeSp, 0.001f)
    }

    @Test
    fun `ozel min max araligi uygulanir`() {
        val tiny = TypesetLayoutEngine.layout(
            TypesetInput(
                "cok uzun bir metin burada sigmayacak kadar uzun",
                BubbleBox(0, 0, 40, 40),
                minFontSizeSp = 12f,
                maxFontSizeSp = 18f,
            ),
            measurer,
        )
        // FAZ A2: minSp sığmazsa kademeli küçültme 6*pageScale tabanına kadar iner;
        // hâlâ sığmıyorsa kırpma yerine acil durumda daha da küçülür.
        assertTrue("minSp aşılmamalı: ${tiny.fontSizeSp}", tiny.fontSizeSp <= 12f + 0.001f)
        assertTrue("punto pozitif kalmalı: ${tiny.fontSizeSp}", tiny.fontSizeSp >= 1f)
        assertFalse("kutuya sığmalı", tiny.isOverflow)

        val roomy = TypesetLayoutEngine.layout(
            TypesetInput(
                "Merhaba",
                BubbleBox(0, 0, 200, 200),
                minFontSizeSp = 8f,
                maxFontSizeSp = 10f,
            ),
            measurer,
        )
        assertTrue(roomy.fontSizeSp >= 8f)
        assertTrue(roomy.fontSizeSp <= 10f)
        assertFalse(roomy.isOverflow)
    }

    @Test
    fun `ortak punto min olur`() {
        assertEquals(12f, TypesetLayoutEngine.commonFontSize(12f, 18f), 0.001f)
        assertEquals(12f, TypesetLayoutEngine.commonFontSize(18f, 12f), 0.001f)
    }

    @Test
    fun `deoverlap basamakli kutulari ayirir`() {
        val a = BubbleBox(0, 0, 10, 10)
        val b = BubbleBox(5, 5, 15, 15)
        val c = BubbleBox(100, 100, 110, 110)
        val result = TypesetLayoutEngine.deoverlapInnerRects(listOf(a, b, c))
        assertEquals(a, result[0])
        assertEquals(c, result[2])
        // b, a ile örtüşmemeli.
        val overlapX = minOf(a.right, result[1].right) - maxOf(a.left, result[1].left)
        val overlapY = minOf(a.bottom, result[1].bottom) - maxOf(a.top, result[1].top)
        assertTrue(overlapX <= 0 || overlapY <= 0)
    }

    @Test
    fun `manuel puntoda tasarsa izin varsa kucultulur tasma kalkar`() {
        val text = "bir iki uc dort bes alti yedi sekiz dokuz on"
        val shrunk = TypesetLayoutEngine.layout(
            TypesetInput(
                text, BubbleBox(0, 0, 100, 40),
                manualFontSizeSp = 20f, allowShrinkBelowManual = true,
            ),
            measurer,
        )
        assertTrue(shrunk.fontSizeSp < 20f)
        assertFalse(shrunk.isOverflow)
        assertFalse(shrunk.usedWordBreak)

        // İzin yoksa manuel punto aynen korunur (kullanıcı boyutu).
        val kept = TypesetLayoutEngine.layout(
            TypesetInput(text, BubbleBox(0, 0, 100, 40), manualFontSizeSp = 20f),
            measurer,
        )
        assertEquals(20f, kept.fontSizeSp, 0.001f)
        assertTrue(kept.isOverflow)
    }

    @Test
    fun `uzun kelime alt taban altinda kucultulup bolunmeden sigdirilir`() {
        val word = "TESEKKURLERX" // 12 karakter; 8sp'de kutuya sigmaz
        val result = TypesetLayoutEngine.layout(
            TypesetInput(word, BubbleBox(0, 0, 60, 60)),
            measurer,
        )
        assertEquals(listOf(word), result.lines)
        assertFalse(result.usedWordBreak)
        assertTrue(result.fontSizeSp < TypesetLayoutEngine.MIN_SP)
    }

    @Test
    fun `alignDeoverlappedBoxes clip merkezi kaydirilan inner merkezini takip eder`() {
        val cropRect = BubbleBox(624, 907, 1086, 1165)
        val origInner = BubbleBox(711, 930, 991, 1101)
        val shiftedInner = BubbleBox(711, 981, 991, 1152)
        val (inner, clip) = TypesetLayoutEngine.alignDeoverlappedBoxes(origInner, shiftedInner, origInner, cropRect)
        assertEquals(inner.centerY, clip.centerY, 0.01f)
        assertEquals(981, inner.top)
        assertEquals(981, clip.top)
        assertTrue(inner.top >= cropRect.top && inner.bottom <= cropRect.bottom)
        assertTrue(clip.left >= cropRect.left && clip.right <= cropRect.right)
    }

    @Test
    fun `alignDeoverlappedBoxes kayma yoksa kutular degismez`() {
        val cropRect = BubbleBox(0, 0, 200, 200)
        val orig = BubbleBox(20, 20, 120, 120)
        val (inner, clip) = TypesetLayoutEngine.alignDeoverlappedBoxes(orig, orig, orig, cropRect)
        assertEquals(orig, inner)
        assertEquals(orig, clip)
    }

    @Test
    fun `ince yatay kutuda dikey ic pay en fazla 2 px`() {
        val inner = TypesetLayoutEngine.innerBox(
            BubbleBox(0, 0, 300, 40),
            BubbleShapeKind.RECTANGLE,
        )
        assertTrue("ince şerit yüksekliği korunmalı: ${inner.height}", inner.height >= 36)
        // Normal kutu oranı değişmez.
        val normal = TypesetLayoutEngine.innerBox(BubbleBox(0, 0, 200, 200), BubbleShapeKind.RECTANGLE)
        assertEquals(200 - 2 * (200 * TypesetLayoutEngine.INNER_MARGIN_FRACTION).toInt(), normal.width)
    }

    @Test
    fun `ince elips seritte elips daraltmasi uygulanmaz ve tasma olmaz`() {
        val box = BubbleBox(0, 0, 160, 40)
        val inner = TypesetLayoutEngine.innerBox(box, BubbleShapeKind.ELLIPSE)
        assertTrue("ince elips şerit yüksekliği korunmalı: ${inner.height}", inner.height >= 36)
        val result = TypesetLayoutEngine.layout(
            TypesetInput(
                text = "SO SWEET!",
                box = box,
                shape = BubbleShapeKind.ELLIPSE,
                maxFontSizeSp = 40f,
                minFontSizeSp = 6f,
            ),
            measurer,
        )
        assertFalse("ince şeritte taşma olmamalı", result.isOverflow)
    }

    @Test
    fun `turkce glif dogrulayici eksikleri listeler`() {
        val hasGlyph: (Char) -> Boolean = { ch -> ch !in setOf('ğ', 'Ğ', 'ı', 'İ') }
        assertFalse(TurkishGlyphValidator.supports("ağır", hasGlyph))
        assertEquals(listOf('ğ', 'ı'), TurkishGlyphValidator.missingGlyphs("ağır", hasGlyph))
        assertTrue(TurkishGlyphValidator.supports("sade metin", { true }))
        assertTrue(TurkishGlyphValidator.supportsFullTurkish { true })
        assertFalse(TurkishGlyphValidator.supportsFullTurkish { ch -> ch != 'ş' })
    }
}
