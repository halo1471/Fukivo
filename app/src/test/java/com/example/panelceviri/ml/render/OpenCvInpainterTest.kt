package com.example.panelceviri.ml.render

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod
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
