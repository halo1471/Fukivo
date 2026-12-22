package com.example.panelceviri.data.render

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.ml.typeset.TextMeasurer
import com.example.panelceviri.ml.typeset.TypesetInput
import com.example.panelceviri.ml.typeset.TypesetLayoutEngine
import com.example.panelceviri.ml.typeset.TypesetResult
import com.example.panelceviri.ml.typeset.Typesetter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderPatchGeneratorLayoutTest {

    private val pageWidth = 800
    private val pageHeight = 1403
    private val pageScale = TypesetLayoutEngine.pageScaleFor(pageWidth)
    private val box = BubbleBox(300, 407, 469, 474)
    private val cropRect = BubbleBox(0, 0, pageWidth, pageHeight)
    private val text = "Bana \"baba\" de, ben en güçlü babayım!"
    private val measurer = object : TextMeasurer {
        override fun widthPx(text: String, sizeSp: Float): Float = text.length * sizeSp * 0.6f
        override fun lineHeightPx(sizeSp: Float): Float = sizeSp * 1.2f
    }

    @Test
    fun `tiny free text box expands by at most thirty percent around its center`() {
        val original = BubbleBox(300, 300, 469, 367)
        val expanded = expandTinyFreeTextBox(
            box = original,
            cropRect = cropRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            neighborBoxes = emptyList(),
        )
        assertEquals(BubbleBox(275, 290, 495, 377), expanded)
        assertTrue(expanded.width <= (original.width * 1.30f).toInt() + 1)
        assertTrue(expanded.height <= (original.height * 1.30f).toInt() + 1)
    }

    @Test
    fun `expanded box leaves six pixels before nonoverlapping neighbor and ignores overlaps`() {
        val original = BubbleBox(300, 300, 469, 367)
        val neighbor = BubbleBox(500, 280, 640, 400)
        val overlappingExisting = BubbleBox(450, 320, 550, 350)
        val expanded = expandTinyFreeTextBox(
            box = original,
            cropRect = cropRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            neighborBoxes = listOf(original, overlappingExisting, neighbor),
        )
        assertTrue(expanded.width > original.width)
        assertTrue(expanded.right <= neighbor.left - 6)
        assertEquals(null, expanded.intersectionWith(neighbor))
    }

    @Test
    fun `expanded box stays inside crop and page at edges`() {
        val expanded = expandTinyFreeTextBox(
            box = BubbleBox(600, 1320, 769, 1387),
            cropRect = BubbleBox(580, 1300, 790, 1390),
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            neighborBoxes = emptyList(),
        )
        assertTrue(expanded.left >= 580)
        assertTrue(expanded.top >= 1300)
        assertTrue(expanded.right <= 790)
        assertTrue(expanded.bottom <= 1390)
        assertTrue(expanded.left >= 0 && expanded.top >= 0)
        assertTrue(expanded.right <= pageWidth && expanded.bottom <= pageHeight)
    }

    @Test
    fun `bubble sfx and already readable free text keep original layout without retry`() = runBlocking {
        val tinyResult = result(fontSizeSp = 8f, box = box, overflow = true)
        for (type in listOf(BubbleType.BUBBLE, BubbleType.SFX)) {
            val typesetter = RecordingTypesetter()
            val selected = typesetWithTinyFreeTextExpansion(
                typesetter = typesetter,
                bubble = bubble(type),
                input = input(box),
                initial = tinyResult,
                cropRect = cropRect,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                neighborBoxes = emptyList(),
                allowAutoGrow = true,
            )
            assertSame(tinyResult, selected)
            assertEquals(0, typesetter.inputs.size)
        }

        val typesetter = RecordingTypesetter()
        val readable = result(9.5f * pageScale, box, overflow = false)
        val selected = typesetWithTinyFreeTextExpansion(
            typesetter = typesetter,
            bubble = bubble(BubbleType.FREE_TEXT),
            input = input(box),
            initial = readable,
            cropRect = cropRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            neighborBoxes = emptyList(),
            allowAutoGrow = true,
        )
        assertSame(readable, selected)
        assertEquals(0, typesetter.inputs.size)
    }

    @Test
    fun `169x67 free text grows without overflow or neighboring bubble collision`() = runBlocking {
        val typesetter = RecordingTypesetter()
        val typesetInput = input(box)
        val original = typesetter.layout(typesetInput)
        val neighbor = BubbleBox(500, 380, 640, 510)
        assertTrue(original.fontSizeSp < 9.5f * pageScale || original.isOverflow)

        val expanded = typesetWithTinyFreeTextExpansion(
            typesetter = typesetter,
            bubble = bubble(BubbleType.FREE_TEXT),
            input = typesetInput,
            initial = original,
            cropRect = cropRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            neighborBoxes = listOf(neighbor),
            allowAutoGrow = true,
        )

        assertEquals(2, typesetter.inputs.size)
        assertTrue(expanded.fontSizeSp > original.fontSizeSp * 1.05f)
        assertFalse(expanded.isOverflow)
        val expandedBox = typesetter.inputs.last().box
        assertTrue(expanded.innerBox.left >= expandedBox.left)
        assertTrue(expanded.innerBox.top >= expandedBox.top)
        assertTrue(expanded.innerBox.right <= expandedBox.right)
        assertTrue(expanded.innerBox.bottom <= expandedBox.bottom)
        assertTrue(expanded.clipRect.left >= cropRect.left)
        assertTrue(expanded.clipRect.top >= cropRect.top)
        assertTrue(expanded.clipRect.right <= cropRect.right)
        assertTrue(expanded.clipRect.bottom <= cropRect.bottom)
        assertTrue(expandedBox.right <= neighbor.left - 6)
    }

    @Test
    fun `retry below five percent gain preserves original result`() = runBlocking {
        val original = result(20f, box, overflow = false)
        val typesetter = RecordingTypesetter(
            retryResult = result(21f, box, overflow = false),
        )
        val selected = typesetWithTinyFreeTextExpansion(
            typesetter = typesetter,
            bubble = bubble(BubbleType.FREE_TEXT),
            input = input(box),
            initial = original,
            cropRect = cropRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            neighborBoxes = emptyList(),
            allowAutoGrow = true,
        )
        assertSame(original, selected)
        assertEquals(1, typesetter.inputs.size)
    }

    private fun input(box: BubbleBox) = TypesetInput(
        text = text,
        box = box,
        shape = BubbleShapeKind.RECTANGLE,
        minFontSizeSp = 11f * pageScale,
        maxFontSizeSp = 25f * pageScale,
        applyEllipseShrink = false,
        pageScale = pageScale,
    )

    private fun bubble(type: BubbleType) = DetectedBubble(
        id = "bubble-$type",
        chapterId = 1L,
        pagePath = "/page.png",
        pageIndex = 0,
        box = box,
        type = type,
        detectionSource = DetectionSource.MANUAL,
        hasBubbleRegion = false,
    )

    private fun result(fontSizeSp: Float, box: BubbleBox, overflow: Boolean) = TypesetResult(
        fontSizeSp = fontSizeSp,
        lines = listOf(text),
        lineSpacing = 1f,
        innerBox = box,
        clipRect = box,
        isOverflow = overflow,
        usedWordBreak = false,
    )

    private class RecordingTypesetter(
        private val retryResult: TypesetResult? = null,
    ) : Typesetter {
        val inputs = mutableListOf<TypesetInput>()

        override suspend fun layout(input: TypesetInput): TypesetResult {
            inputs += input
            return retryResult ?: TypesetLayoutEngine.layout(input, object : TextMeasurer {
                override fun widthPx(text: String, sizeSp: Float): Float = text.length * sizeSp * 0.6f
                override fun lineHeightPx(sizeSp: Float): Float = sizeSp * 1.2f
            })
        }
    }
}
