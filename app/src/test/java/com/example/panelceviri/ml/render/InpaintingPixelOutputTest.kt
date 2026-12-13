package com.example.panelceviri.ml.render

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.CleanMethod
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Piksel-gerçek regresyon (10-b): yalnızca maske sayısı değil, üretilen yama
 * bitmap'indeki **gerçek renk/alpha** doğrulanır.
 *
 * Cihazdaki hata: beyaz baloncukta harfler beyazla değil mürekkep (koyu) rengiyle
 * boyanıyordu. Bu test `FakeInpainter` (üretimdeki `runInpaintCore` SOLID yolu)
 * üzerinden çıktıyı inceler.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InpaintingPixelOutputTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun writePage(fixture: RenderCleanFixture): File {
        val file = File(temp.root, "page.png")
        val bitmap = Bitmap.createBitmap(
            fixture.pixels,
            fixture.width,
            fixture.height,
            Bitmap.Config.ARGB_8888,
        )
        try {
            FileOutputStream(file).use { out ->
                assertTrue("PNG yazilmali", bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            bitmap.recycle()
        }
        return file
    }

    private fun bubble(file: File, box: BubbleBox) = DetectedBubble(
        id = "b1",
        chapterId = 1L,
        pagePath = file.absolutePath,
        pageIndex = 0,
        box = box,
        type = BubbleType.FREE_TEXT,
        detectionSource = DetectionSource.FALLBACK,
    )

    private fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF
    private fun red(argb: Int): Int = (argb shr 16) and 0xFF
    private fun green(argb: Int): Int = (argb shr 8) and 0xFF
    private fun blue(argb: Int): Int = argb and 0xFF

    private fun RenderCleanFixture.patchColor(result: InpaintResult, index: Int): Int {
        val px = x(index) - result.cropRect.left
        val py = y(index) - result.cropRect.top
        return result.patchBitmap.getPixel(px, py)
    }

    @Test
    fun `dokulu cevrede beyaz baloncukta harfler beyaz opak boyanir cerceve seffaf kalir`() = runBlocking {
        val fixture = RenderCleanFixtures.forward()
        val file = writePage(fixture)
        val result = FakeInpainter().inpaint(
            file.absolutePath,
            bubble(file, fixture.tightRect),
            CleanMethod.AUTO,
        )
        requireNotNull(result) { "yama uretilmeli" }
        assertEquals("duz beyaz arka planda SOLID secilmeli", CleanMethod.SOLID, result.method)

        var cleanWhite = 0
        for (index in fixture.letterPixels) {
            val c = fixture.patchColor(result, index)
            if (alpha(c) == 255 && red(c) >= 230 && green(c) >= 230 && blue(c) >= 230) {
                cleanWhite++
            }
        }
        val fraction = cleanWhite.toFloat() / fixture.letterPixels.size.coerceAtLeast(1)
        assertTrue(
            "harf piksellerinin >=%95'i beyaza yakin opak olmali (gercek: ${"%.3f".format(fraction)})",
            fraction >= 0.95f,
        )

        // Delikler en kötü ihtimalle arka plan rengiyle (beyaz) dolar; siyah boyanmamalı.
        val holesBlack = fixture.holePixels.count { index ->
            val c = fixture.patchColor(result, index)
            alpha(c) == 255 && red(c) < 128 && green(c) < 128 && blue(c) < 128
        }
        assertEquals("kapali harf delikleri siyaha boyanmamali", 0, holesBlack)

        val framePainted = fixture.framePixels.count { alpha(fixture.patchColor(result, it)) != 0 }
        assertEquals("dis siyah baloncuk cercevesi seffaf (alpha=0) kalmali", 0, framePainted)
    }

    @Test
    fun `ters fixtureda acik harfler koyu opak boyanir`() = runBlocking {
        val fixture = RenderCleanFixtures.inverse()
        val file = writePage(fixture)
        val result = FakeInpainter().inpaint(
            file.absolutePath,
            bubble(file, fixture.tightRect),
            CleanMethod.AUTO,
        )
        requireNotNull(result) { "yama uretilmeli" }
        assertEquals(CleanMethod.SOLID, result.method)

        var cleanDark = 0
        for (index in fixture.letterPixels) {
            val c = fixture.patchColor(result, index)
            if (alpha(c) == 255 && red(c) <= 40 && green(c) <= 40 && blue(c) <= 40) {
                cleanDark++
            }
        }
        val fraction = cleanDark.toFloat() / fixture.letterPixels.size.coerceAtLeast(1)
        assertTrue(
            "acik harfler koyu opak boyanmali (gercek: ${"%.3f".format(fraction)})",
            fraction >= 0.95f,
        )

        val framePainted = fixture.framePixels.count { alpha(fixture.patchColor(result, it)) != 0 }
        assertEquals("cerceve seffaf kalmali", 0, framePainted)
    }

    @Test
    fun `buyuk beyaz baloncuk icinde harfler beyaz opak delikler siyah degil`() = runBlocking {
        val fixture = RenderCleanFixtures.bigWhiteBubble()
        val file = writePage(fixture)
        val result = FakeInpainter().inpaint(
            file.absolutePath,
            bubble(file, fixture.tightRect),
            CleanMethod.AUTO,
        )
        requireNotNull(result) { "yama uretilmeli" }
        assertEquals(CleanMethod.SOLID, result.method)

        var cleanWhite = 0
        for (index in fixture.letterPixels) {
            val c = fixture.patchColor(result, index)
            if (alpha(c) == 255 && red(c) >= 230 && green(c) >= 230 && blue(c) >= 230) {
                cleanWhite++
            }
        }
        val fraction = cleanWhite.toFloat() / fixture.letterPixels.size.coerceAtLeast(1)
        assertTrue(
            "beyaz baloncukta harfler beyaz opak boyanmali (gercek: ${"%.3f".format(fraction)})",
            fraction >= 0.95f,
        )

        val holesBlack = fixture.holePixels.count { index ->
            val c = fixture.patchColor(result, index)
            alpha(c) == 255 && red(c) < 128 && green(c) < 128 && blue(c) < 128
        }
        assertEquals("A/B/O/D ic delikleri siyaha boyanmamali", 0, holesBlack)
    }

    @Test
    fun `siyah bant icinde acik harfler koyu opak boyanir`() = runBlocking {
        val fixture = RenderCleanFixtures.blackBand()
        val file = writePage(fixture)
        val result = FakeInpainter().inpaint(
            file.absolutePath,
            bubble(file, fixture.tightRect),
            CleanMethod.AUTO,
        )
        requireNotNull(result) { "yama uretilmeli" }
        assertEquals(CleanMethod.SOLID, result.method)

        var cleanDark = 0
        for (index in fixture.letterPixels) {
            val c = fixture.patchColor(result, index)
            if (alpha(c) == 255 && red(c) <= 40 && green(c) <= 40 && blue(c) <= 40) {
                cleanDark++
            }
        }
        val fraction = cleanDark.toFloat() / fixture.letterPixels.size.coerceAtLeast(1)
        assertTrue(
            "siyah bantta harfler koyu opak boyanmali (gercek: ${"%.3f".format(fraction)})",
            fraction >= 0.95f,
        )

        val holesLight = fixture.holePixels.count { index ->
            val c = fixture.patchColor(result, index)
            alpha(c) == 255 && red(c) >= 128 && green(c) >= 128 && blue(c) >= 128
        }
        assertEquals("siyah bantta delikler acik renge boyanmamali", 0, holesLight)
    }

    @Test
    fun `sizintili konturda harfler dominant opak cerceve seffaf antialias ve hedef dikdortgen yeterli`() = runBlocking {
        val fixture = RenderCleanFixtures.leakyOutline()
        val file = writePage(fixture)
        val result = FakeInpainter().inpaint(
            file.absolutePath,
            bubble(file, fixture.tightRect),
            CleanMethod.AUTO,
        )
        requireNotNull(result) { "yama uretilmeli" }
        assertEquals(CleanMethod.SOLID, result.method)

        fun dominantOpaque(index: Int): Boolean {
            val c = fixture.patchColor(result, index)
            return alpha(c) == 255 && red(c) >= 200 && green(c) >= 200 && blue(c) >= 200
        }

        val letterFraction = fixture.letterPixels.count { dominantOpaque(it) }.toFloat() /
            fixture.letterPixels.size.coerceAtLeast(1)
        assertTrue(
            "sizintili konturda harf piksellerinin >=%95'i dominant opak olmali (gercek: ${"%.3f".format(letterFraction)})",
            letterFraction >= 0.95f,
        )

        val framePainted = fixture.framePixels.count { alpha(fixture.patchColor(result, it)) != 0 }
        assertEquals("dis cerceve seffaf (alpha=0) kalmali", 0, framePainted)

        val holesBlack = fixture.holePixels.count { index ->
            val c = fixture.patchColor(result, index)
            alpha(c) == 255 && red(c) < 128 && green(c) < 128 && blue(c) < 128
        }
        assertEquals("delikler murekkepe boyanmamali", 0, holesBlack)

        // Antialias halkası: kutu içindeki halka pikselleri dilatasyonla
        // dominant opak boyanmalı; gri hale (yarı saydam/mürekkep) kalmamalı.
        val aaInside = fixture.aaPixels.filter { index ->
            fixture.x(index) in fixture.tightRect.left until fixture.tightRect.right &&
                fixture.y(index) in fixture.tightRect.top until fixture.tightRect.bottom
        }
        assertTrue("antialias halkasi ornegi olmali", aaInside.isNotEmpty())
        val aaFraction = aaInside.count { dominantOpaque(it) }.toFloat() /
            aaInside.size.coerceAtLeast(1)
        assertTrue(
            "antialias halkasinin >=%95'i dominant opak boyanmali (gercek: ${"%.3f".format(aaFraction)})",
            aaFraction >= 0.95f,
        )

        // Hedef dikdörtgen (innerRect kaynağı): sızmış exterior yüzünden
        // küçülmemeli; geçerli ve sayfa sınırları içinde kalmalı.
        val target = result.targetRect
        assertTrue("hedef dikdortgen gecerli olmali", target.width > 0 && target.height > 0)
        assertTrue(
            "hedef genisligi kutunun en az %95'i olmali (gercek: ${target.width}/${fixture.tightRect.width})",
            target.width.toFloat() >= fixture.tightRect.width * 0.95f,
        )
        assertTrue(
            "hedef yuksekligi kutunun en az %80'i olmali (gercek: ${target.height}/${fixture.tightRect.height})",
            target.height.toFloat() >= fixture.tightRect.height * 0.80f,
        )
        assertTrue(
            "hedef sayfa sinirlari icinde kalmali",
            target.left >= 0 && target.top >= 0 &&
                target.right <= fixture.width && target.bottom <= fixture.height,
        )
    }

    @Test
    fun `sizintili konturda koyulasmis zemin halkasi dominant opak boyanir`() = runBlocking {
        val fixture = RenderCleanFixtures.leakyOutline()
        val file = writePage(fixture)
        val result = FakeInpainter().inpaint(
            file.absolutePath,
            bubble(file, fixture.tightRect),
            CleanMethod.AUTO,
        )
        requireNotNull(result) { "yama uretilmeli" }
        assertTrue("halo ornegi olmali", fixture.haloPixels.isNotEmpty())

        // Halo halkası baskın renkten ~36 mesafede (bgFlood sınıfı): gövdeyle
        // birlikte dominant opak boyanmalı, koyu iz (hayalet harf) kalmamalı.
        val haloFraction = fixture.haloPixels.count { index ->
            val c = fixture.patchColor(result, index)
            alpha(c) == 255 && red(c) >= 200 && green(c) >= 200 && blue(c) >= 200
        }.toFloat() / fixture.haloPixels.size.coerceAtLeast(1)
        assertTrue(
            "halo halkasinin >=%95'i dominant opak boyanmali (gercek: ${"%.3f".format(haloFraction)})",
            haloFraction >= 0.95f,
        )

        val framePainted = fixture.framePixels.count { alpha(fixture.patchColor(result, it)) != 0 }
        assertEquals("dis cerceve seffaf (alpha=0) kalmali", 0, framePainted)
    }

    @Test
    fun `rect kenarini asan ince harfler duvar sayilmadan silinir`() = runBlocking {
        val fixture = RenderCleanFixtures.leakyOutline()
        val file = writePage(fixture)
        val result = FakeInpainter().inpaint(
            file.absolutePath,
            bubble(file, fixture.tightRect),
            CleanMethod.AUTO,
        )
        requireNotNull(result) { "yama uretilmeli" }
        assertTrue("kenar harfi ornegi olmali", fixture.edgePixels.isNotEmpty())

        // Kenarı aşan ince gövdeler: erozyonda çekirdekleri kaybolur; buna
        // rağmen duvar sayılmadan >=%95 dominant opak silinmeli.
        val edgeFraction = fixture.edgePixels.count { index ->
            val c = fixture.patchColor(result, index)
            alpha(c) == 255 && red(c) >= 200 && green(c) >= 200 && blue(c) >= 200
        }.toFloat() / fixture.edgePixels.size.coerceAtLeast(1)
        assertTrue(
            "kenar harflerinin >=%95'i dominant opak silinmeli (gercek: ${"%.3f".format(edgeFraction)})",
            edgeFraction >= 0.95f,
        )

        val framePainted = fixture.framePixels.count { alpha(fixture.patchColor(result, it)) != 0 }
        assertEquals("dis cerceve seffaf (alpha=0) kalmali", 0, framePainted)
    }

    @Test
    fun `sayfa ust kenarina degen kesik harfler kenar paddingi ile silinir`() = runBlocking {
        val width = 200
        val height = 140
        val darkPage = 0xFF333333.toInt()
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val pixels = IntArray(width * height) { darkPage }
        // Sayfanin en ustunden baslayan beyaz baloncuk (ust cerceve sayfa disi).
        for (y in 0 until 100) {
            for (x in 40 until 160) pixels[y * width + x] = white
        }
        for (y in 0 until 100) {
            pixels[y * width + 40] = black
            pixels[y * width + 159] = black
        }
        for (x in 40 until 160) {
            pixels[99 * width + x] = black
        }
        // Ust kenara dayanan kesik harf govdeleri.
        for (y in 0 until 14) {
            for (x in 70 until 76) pixels[y * width + x] = black
            for (x in 110 until 116) pixels[y * width + x] = black
        }
        val page = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val file = temp.newFile("edge-page.png")
        try {
            FileOutputStream(file).use { out ->
                assertTrue(page.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            page.recycle()
        }

        // FALLBACK sıkı metin kutusu (çerçeve kutunun dışında kalır).
        val edgeBubble = bubble(file, BubbleBox(52, 0, 148, 100))
            .copy(touchesTop = true)
        val result = FakeInpainter().inpaint(file.absolutePath, edgeBubble, CleanMethod.AUTO)
        requireNotNull(result) { "yama uretilmeli" }

        fun patchAt(pageX: Int, pageY: Int): Int =
            result.patchBitmap.getPixel(pageX - result.cropRect.left, pageY - result.cropRect.top)

        val fragment = patchAt(72, 2)
        assertEquals("kesik harf ust pikseli beyaz opak olmali", 255, alpha(fragment))
        assertTrue("kesik harf silinmeli", red(fragment) >= 230 && green(fragment) >= 230 && blue(fragment) >= 230)
        val frame = patchAt(40, 50)
        assertEquals("sayfa ici cerceve seffaf kalmali", 0, alpha(frame))
    }
}
