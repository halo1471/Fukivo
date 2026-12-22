package com.example.panelceviri.ml.render

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.render.CleanMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LowContrastTextMaskTest {

    @Test
    fun `dusuk kontrastli serbest metin maskesi normal esikte bos kalir dusuk esikte dolar`() {
        val probabilities = floatArrayOf(0.10f, 0.12f, 0.03f, 0.02f, 0.11f, 0.01f)
        val normal = binarizeMaskProbabilities(probabilities, threshold = 0.28f, lowContrast = false)
        assertFalse("normal esikte dusuk olasilikli harfler secilmemeli", normal.any { it })

        val low = binarizeMaskProbabilities(probabilities, threshold = 0.28f, lowContrast = true)
        assertTrue("dusuk kontrast modunda maske bos kalmamali", low.any { it })
        assertTrue(low[0])
        assertTrue(low[1])
        assertTrue(low[4])
        assertFalse(low[2])
        assertFalse(low[3])
    }

    @Test
    fun `tepe olasiligi dusuk olsa bile adaptif esik maskeyi bos birakmaz`() {
        val probabilities = floatArrayOf(0.06f, 0.02f, 0.06f, 0.01f)
        val low = binarizeMaskProbabilities(probabilities, threshold = 0.28f, lowContrast = true)
        assertTrue("adaptif esik en az bir harf pikseli secmeli", low.any { it })
        assertTrue(low[0])
        assertTrue(low[2])
    }

    @Test
    fun `free text dusuk kontrast veya yuksek cizim oraninda LaMa adayi olur`() {
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = false,
                artworkRatio = 0.12f,
                nearRatio = 0.95f,
                coreMethod = CleanMethod.SOLID,
            ),
        )
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = false,
                artworkRatio = 0.0f,
                nearRatio = 0.79f,
                coreMethod = CleanMethod.SOLID,
            ),
        )
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = false,
                artworkRatio = 0.40f,
                nearRatio = 0.95f,
                coreMethod = CleanMethod.SOLID,
            ),
        )
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = false,
                artworkRatio = 0.05f,
                nearRatio = 0.90f,
                coreMethod = CleanMethod.TELEA,
            ),
        )
        assertFalse(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = false,
                artworkRatio = 0.05f,
                nearRatio = 0.90f,
                coreMethod = CleanMethod.SOLID,
            ),
        )
        assertTrue(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = true,
                hasBubbleRegion = true,
                artworkRatio = 0.40f,
                nearRatio = 0.20f,
                coreMethod = CleanMethod.TELEA,
                enclosedRegion = true,
            ),
        )
        assertFalse(
            isFreeTextLamaEligible(
                isFreeTextOrSfx = false,
                hasBubbleRegion = false,
                artworkRatio = 0.40f,
                nearRatio = 0.20f,
                coreMethod = CleanMethod.SOLID,
                enclosedRegion = true,
            ),
        )
    }

    @Test
    fun `zayif maske baloncuk kutusu arti 4 px sinirli guvenli LaMa maskesine doner`() {
        val width = 120
        val height = 100
        val coverageBox = BubbleBox(30, 20, 90, 80)
        val workRect = BubbleBox(0, 0, width, height)
        val fallbackBox = paddedBubbleBoxInCrop(
            bubbleBox = coverageBox,
            workRect = workRect,
            pageWidth = 200,
            pageHeight = 200,
            cropWidth = width,
            cropHeight = height,
            padPx = AI_MASK_FALLBACK_PAD_PX,
        )
        assertEquals(BubbleBox(26, 16, 94, 84), fallbackBox)

        val weak = BooleanArray(width * height)
        weak[50 * width + 50] = true
        val covered = ensureAiMaskCoverage(
            mask = weak,
            width = width,
            height = height,
            coverageBox = coverageBox,
            fallbackBox = fallbackBox,
        )
        assertEquals((94 - 26) * (84 - 16), covered.count { it })
        assertTrue(covered[16 * width + 26])
        assertTrue(covered[83 * width + 93])
        assertFalse(covered[15 * width + 26])
        assertFalse(covered[84 * width + 93])
    }

    @Test
    fun `kenardaki kutu sayfa sinirinda 4 px pedi kirpar`() {
        val local = paddedBubbleBoxInCrop(
            bubbleBox = BubbleBox(0, 0, 20, 20),
            workRect = BubbleBox(0, 0, 100, 100),
            pageWidth = 100,
            pageHeight = 100,
            cropWidth = 100,
            cropHeight = 100,
            padPx = 4,
        )
        assertEquals(BubbleBox(0, 0, 24, 24), local)
    }

    @Test
    fun `yeterli kapsama varsa maske degistirilmez`() {
        val width = 40
        val height = 40
        val box = BubbleBox(10, 10, 30, 30)
        val strong = BooleanArray(width * height) { index ->
            val x = index % width
            val y = index / width
            x in 12 until 28 && y in 12 until 28
        }
        val result = ensureAiMaskCoverage(
            mask = strong,
            width = width,
            height = height,
            coverageBox = box,
            fallbackBox = BubbleBox(6, 6, 34, 34),
        )
        assertSame(strong, result)
    }
}
