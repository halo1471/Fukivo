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
}
