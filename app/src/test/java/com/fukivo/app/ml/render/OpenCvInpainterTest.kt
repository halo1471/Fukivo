package com.fukivo.app.ml.render

import android.graphics.Bitmap
import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.render.BubbleShapeKind
import com.fukivo.app.domain.render.CleanMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Inpaint LRU'su: tahliye teslim edilen bitmap'leri asla geri dönüştürmez. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenCvInpainterTest {

    private fun result(): InpaintResult = InpaintResult(
        patchBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888),
        maskBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888),
        method = CleanMethod.SOLID,
        cropRect = BubbleBox(0, 0, 2, 2),
        targetRect = BubbleBox(0, 0, 2, 2),
        shape = BubbleShapeKind.RECTANGLE,
        carvedCorner = false,
    )

    @Test
    fun `lru tahliyesi teslim edilen bitmapleri geri donusturmez`() {
        val cache = InpaintResultCache(maxSize = 8)
        val delivered = mutableListOf<Bitmap>()
        repeat(12) { index ->
            val item = result()
            delivered += item.patchBitmap
            delivered += item.maskBitmap
            cache.put("k$index", item)
        }
        assertEquals(8, cache.size())
        assertTrue(
            "tahliye edilen bitmap recycle edilmemeli",
            delivered.none { it.isRecycled },
        )
    }

    @Test
    fun `take ogeyi onbellekten cikarir`() {
        val cache = InpaintResultCache(maxSize = 2)
        val first = result()
        cache.put("a", first)
        assertEquals(first, cache.take("a"))
        assertNull(cache.take("a"))
        assertEquals(0, cache.size())
    }

    @Test
    fun `free text hasBubbleRegion true olsa da dokulu kutuda LaMa adayi`() {
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = false,
                artworkRatio = 0.12f,
                nearRatio = 0.95f,
                coreMethod = CleanMethod.SOLID,
                enclosedRegion = true,
            ),
        )
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
                artworkRatio = 0.12f,
                nearRatio = 0.95f,
                coreMethod = CleanMethod.SOLID,
                enclosedRegion = true,
            ),
        )
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
                artworkRatio = 0.0f,
                nearRatio = 0.90f,
                coreMethod = CleanMethod.TELEA,
                enclosedRegion = true,
            ),
        )
        assertTrue(
            !isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
                artworkRatio = 0.05f,
                nearRatio = 0.90f,
                coreMethod = CleanMethod.SOLID,
                enclosedRegion = false,
            ),
        )
    }

    @Test
    fun `halo emme yalniz acik artwork LaMa maskesinde calisir`() {
        assertTrue(shouldAbsorbWhiteHalo(lamaWillRun = true, enclosedRegion = false, artworkRatio = 0.15f))
        assertTrue(shouldAbsorbWhiteHalo(lamaWillRun = true, enclosedRegion = false, artworkRatio = 0.40f))
        assertTrue(!shouldAbsorbWhiteHalo(lamaWillRun = true, enclosedRegion = true, artworkRatio = 0.40f))
        assertTrue(!shouldAbsorbWhiteHalo(lamaWillRun = true, enclosedRegion = false, artworkRatio = 0.149f))
        assertTrue(!shouldAbsorbWhiteHalo(lamaWillRun = false, enclosedRegion = false, artworkRatio = 0.40f))
    }

    @Test
    fun `hasBubbleRegion true olsa da tam kutu free text LaMa adayi olur`() {
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
                artworkRatio = 0.05f,
                nearRatio = 0.95f,
                coreMethod = CleanMethod.SOLID,
                enclosedRegion = true,
                fullBoxFreeText = true,
            ),
        )
    }

    @Test
    fun `acik cizim LaMa adayi olur kapali veya dusuk artwork hizli kalir`() {
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = false,
                hasBubbleRegion = false,
                artworkRatio = 0.15f,
                nearRatio = 0.90f,
                coreMethod = CleanMethod.TELEA,
                enclosedRegion = false,
            ),
        )
        assertTrue(
            !isFreeTextLamaEligible(
                isFreeTextOrSfx = false,
                hasBubbleRegion = true,
                artworkRatio = 0.40f,
                nearRatio = 0.90f,
                coreMethod = CleanMethod.SOLID,
                enclosedRegion = true,
            ),
        )
        assertTrue(
            !isFreeTextLamaEligible(
                isFreeTextOrSfx = false,
                hasBubbleRegion = false,
                artworkRatio = 0.149f,
                nearRatio = 0.90f,
                coreMethod = CleanMethod.SOLID,
                enclosedRegion = false,
            ),
        )
    }

    @Test
    fun `buildAiMask free text kucuk kutuda tum padli kutu alanini maskeler`() {
        val width = 120
        val height = 100
        val workRect = BubbleBox(0, 0, width, height)
        val bubbleBox = BubbleBox(30, 20, 90, 80)
        val base = BooleanArray(width * height) { index ->
            val x = index % width
            val y = index / width
            // Baloncuk kutusunun ~%10'u: eski %5 esigi asiliyor, yeni kural yine tam kutu istemeli.
            x in 30 until 36 && y in 20 until 80
        }
        assertTrue(base.count { it } > (60 * 60) / 20)
        val wall = BooleanArray(width * height) { true }

        val mask = finalizeAiMask(
            base = base,
            width = width,
            height = height,
            bubbleBox = bubbleBox,
            coreMaskCount = base.count { it },
            coreWallMask = wall,
            coreBubbleRect = bubbleBox,
            coreIsBubbleType = false,
            coreEnclosedRegion = true,
            coreArtworkRatio = 0.40f,
            hasRestrictedMask = true,
            isFreeTextOrSfx = true,
            hasBubbleRegion = true,
            workRect = workRect,
            pageWidth = 200,
            pageHeight = 200,
        )

        assertTrue(mask[16 * width + 26])
        assertTrue(mask[83 * width + 93])
        assertTrue(!mask[15 * width + 26])
        assertTrue(!mask[84 * width + 93])
        assertTrue(!mask[16 * width + 25])
        assertTrue(!mask[16 * width + 94])
        assertEquals((94 - 26) * (84 - 16), mask.count { it })
    }

    @Test
    fun `full box free text maskesi halo sonrasi wall tarafindan temizlenmez`() {
        val width = 40
        val height = 30
        val bubbleBox = BubbleBox(10, 8, 30, 20)
        val workRect = BubbleBox(0, 0, width, height)
        val coreMask = BooleanArray(width * height)
        val wall = BooleanArray(width * height) { true }
        val fullBoxMask = finalizeAiMask(
            base = coreMask,
            width = width,
            height = height,
            bubbleBox = bubbleBox,
            coreMaskCount = 0,
            coreWallMask = wall,
            coreBubbleRect = bubbleBox,
            coreIsBubbleType = false,
            coreEnclosedRegion = true,
            coreArtworkRatio = 0.30f,
            hasRestrictedMask = false,
            isFreeTextOrSfx = true,
            hasBubbleRegion = true,
            workRect = workRect,
            pageWidth = 40,
            pageHeight = 30,
        )
        val pixels = IntArray(width * height) { 0xFF808080.toInt() }
        val afterHalo = finalizeAiMaskWithHalo(
            finalizedMask = fullBoxMask,
            pixels = pixels,
            wall = wall,
            width = width,
            height = height,
            limitBox = BubbleBox(6, 4, 34, 24),
            fullBoxFreeText = true,
            shouldAbsorbHalo = true,
        )

        assertEquals(fullBoxMask.toList(), afterHalo.toList())
    }

    @Test
    fun `lama ezilmis targetRect yerine bubble box kullanir`() {
        val box = BubbleBox(446, 407, 615, 474)
        val shrunk = BubbleBox(456, 413, 605, 444)
        assertEquals(
            box,
            resolveInpaintTargetRect(
                method = CleanMethod.LAMA,
                bubbleBox = box,
                coreTargetRect = shrunk,
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
            ),
        )
        assertEquals(
            box,
            resolveInpaintTargetRect(
                method = CleanMethod.LAMA,
                bubbleBox = box,
                coreTargetRect = BubbleBox(446, 407, 615, 474),
                isFreeTextOrSfx = true,
                hasBubbleRegion = false,
            ),
        )
        assertEquals(
            shrunk,
            resolveInpaintTargetRect(
                method = CleanMethod.TELEA,
                bubbleBox = box,
                coreTargetRect = shrunk,
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
            ),
        )
        val healthy = BubbleBox(450, 410, 610, 465)
        assertEquals(
            healthy,
            resolveInpaintTargetRect(
                method = CleanMethod.LAMA,
                bubbleBox = box,
                coreTargetRect = healthy,
                isFreeTextOrSfx = false,
                hasBubbleRegion = true,
            ),
        )
    }

    @Test
    fun `beyaz harf halesi emilir cizim ve komsu baloncuk korunur`() {
        val width = 64
        val height = 48
        val grey = 0xFF808080.toInt()
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val pixels = IntArray(width * height) { grey }
        fun fill(left: Int, top: Int, right: Int, bottom: Int, color: Int) {
            for (y in top until bottom) {
                for (x in left until right) pixels[y * width + x] = color
            }
        }
        // Siyah harf gövdesi + 6 px beyaz hale.
        fill(8, 10, 32, 38, white)
        fill(14, 16, 26, 32, black)
        // Duvar ve duvarın arkasındaki komşu beyaz baloncuk.
        fill(40, 0, 43, height, black)
        fill(43, 0, width, height, white)

        val mask = BooleanArray(width * height) { index ->
            val x = index % width
            val y = index / width
            x in 14 until 26 && y in 16 until 32
        }
        val wall = BooleanArray(width * height) { index ->
            val x = index % width
            x in 40 until 43
        }
        val result = absorbWhiteHaloIntoMask(
            pixels = pixels,
            mask = mask,
            wall = wall,
            width = width,
            height = height,
            limitBox = BubbleBox(0, 0, width, height),
            maxSteps = 10,
        )

        var haloTotal = 0
        var haloMasked = 0
        for (y in 10 until 38) {
            for (x in 8 until 32) {
                if (x in 14 until 26 && y in 16 until 32) continue
                haloTotal++
                if (result[y * width + x]) haloMasked++
            }
        }
        assertTrue("hale %95+ maskelenmeli: $haloMasked/$haloTotal", haloMasked >= haloTotal * 95 / 100)
        assertTrue("siyah harf maskeli kalmalı", result[20 * width + 18])
        assertTrue("uzak gri çizim maskelenmemeli", !result[2 * width + 2])
        assertTrue("duvar maskesi korunmalı", !result[20 * width + 41])
        assertTrue("duvar arkasındaki beyaz baloncuk maskelenmemeli", !result[20 * width + 50])
    }

    @Test
    fun `murekkep orneklemesi yalniz kutu ici harf glifini secer`() {
        val width = 20
        val height = 20
        val n = width * height
        val glyph = BooleanArray(n)
        val wall = BooleanArray(n)
        val mask = BooleanArray(n)
        // Glif: kutu içi (5,5); duvar: kutu içi (6,5); maskeye sızan renkli arka plan: (7,5)
        glyph[5 * width + 5] = true
        glyph[5 * width + 6] = true
        wall[5 * width + 6] = true
        mask[5 * width + 7] = true
        // Kutu dışı glif: (18,18)
        glyph[18 * width + 18] = true
        val core = InpaintCoreResult(
            mask = mask,
            dominantBg = 0xFFFFFFFF.toInt(),
            method = CleanMethod.SOLID,
            targetRect = BubbleBox(2, 2, 16, 16),
            carvedCorner = false,
            shape = BubbleShapeKind.RECTANGLE,
            bubbleRect = BubbleBox(2, 2, 16, 16),
            wallMask = wall,
            letterGlyph = glyph,
        )

        val selected = glyphInkMask(core, width, height)

        assertTrue(selected[5 * width + 5])
        assertTrue("duvar glif sayılmaz", !selected[5 * width + 6])
        assertTrue("sızan arka plan glif değil", !selected[5 * width + 7])
        assertTrue("kutu dışı glif sayılmaz", !selected[18 * width + 18])
    }

    @Test
    fun `BUBBLE solid maskesi kutu payi ve duvar disina tasmaz`() {
        val width = 80
        val height = 60
        val bubbleBox = BubbleBox(20, 15, 60, 45)
        val mask = BooleanArray(width * height) { true }
        val wall = BooleanArray(width * height) { index ->
            val x = index % width
            val y = index / width
            x in 20 until 22 && y in 15 until 45
        }

        val clamped = clampBubbleMask(
            mask = mask,
            width = width,
            height = height,
            bubbleRect = bubbleBox,
            wall = wall,
            marginPx = 4,
        )

        assertTrue("kutu içi duvar olmayan piksel maskeli", clamped[30 * width + 30])
        assertTrue("pay içi maske sınırı içinde", clamped[20 * width + 16])
        assertTrue("kutu+4 dışı maskelenmez", !clamped[30 * width + 15])
        assertTrue("alt kutu+4 dışı maskelenmez", !clamped[49 * width + 30])
        assertTrue("duvar pikseli maskelenmez", !clamped[30 * width + 20])
    }

    @Test
    fun `kucuk kutu orani under 40 percent tam kutu maskesini tetikler`() {
        assertTrue(
            shouldMaskFullFreeTextBox(
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
                bubbleBox = BubbleBox(0, 0, 60, 66),
                pageWidth = 100,
                pageHeight = 100,
            ),
        )
        assertTrue(
            !shouldMaskFullFreeTextBox(
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
                bubbleBox = BubbleBox(0, 0, 60, 67),
                pageWidth = 100,
                pageHeight = 100,
            ),
        )
        assertTrue(
            !shouldMaskFullFreeTextBox(
                isFreeTextOrSfx = false,
                hasBubbleRegion = true,
                bubbleBox = BubbleBox(0, 0, 60, 66),
                pageWidth = 100,
                pageHeight = 100,
            ),
        )
    }
}
