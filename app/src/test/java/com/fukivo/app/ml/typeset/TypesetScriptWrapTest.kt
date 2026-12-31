package com.fukivo.app.ml.typeset

import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.render.BubbleShapeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypesetScriptWrapTest {

    private val measurer = object : TextMeasurer {
        override fun widthPx(text: String, sizeSp: Float): Float = text.length * sizeSp * 0.6f
        override fun lineHeightPx(sizeSp: Float): Float = sizeSp * 1.2f
    }

    @Test
    fun `uzun bosluksuz cince metin karakter bazli sarilir ve tasmaz`() {
        val text = "这是一个很长的中文句子没有任何空格用来测试自动换行功能"
        val result = TypesetLayoutEngine.layout(
            TypesetInput(
                text = text,
                box = BubbleBox(0, 0, 180, 160),
                shape = BubbleShapeKind.RECTANGLE,
                applyEllipseShrink = false,
            ),
            measurer,
        )
        assertTrue("Cince metin birden fazla satira sarilmali", result.lines.size > 1)
        assertFalse("Cince metin kutuya sigmali", result.isOverflow)
        assertEquals("Karakterler korunmali", text, result.lines.joinToString(""))
        val effectiveWidth = result.innerBox.width - result.fontSizeSp * TypesetLayoutEngine.STROKE_SAFETY_FACTOR
        val widest = result.lines.maxOf { measurer.widthPx(it, result.fontSizeSp) }
        assertTrue("Satir genisligi asilmamali", widest <= effectiveWidth + 0.5f)
    }

    @Test
    fun `cjk arapca ve kiril metinleri sistem fontuna duser`() {
        assertTrue(GlyphScriptSupport.shouldUseFallback("你好", primarySupportsText = true))
        assertTrue(GlyphScriptSupport.shouldUseFallback("مرحبا", primarySupportsText = true))
        assertTrue(GlyphScriptSupport.shouldUseFallback("Привет", primarySupportsText = true))
        assertFalse(GlyphScriptSupport.shouldUseFallback("Merhaba", primarySupportsText = true))
        assertTrue(GlyphScriptSupport.shouldUseFallback("Merhaba", primarySupportsText = false))
    }

    @Test
    fun `arapca metin kelime bazli sarilir ve kelimeler bolunmez`() {
        val text = "مرحبا بالعالم كيف حالك اليوم يا صديقي العزيز"
        val words = text.split(" ")
        val result = TypesetLayoutEngine.layout(
            TypesetInput(
                text = text,
                box = BubbleBox(0, 0, 220, 220),
                shape = BubbleShapeKind.RECTANGLE,
                applyEllipseShrink = false,
            ),
            measurer,
        )
        assertTrue("Arapca metin birden fazla satira sarilmali", result.lines.size > 1)
        assertFalse("Arapca metin kutuya sigmali", result.isOverflow)
        assertEquals("Kelimeler korunmali", text, result.lines.joinToString(" "))
        val lineWords = result.lines.flatMap { it.split(" ") }
        assertEquals("Kelime sayisi korunmali", words.size, lineWords.size)
        assertTrue("Kelimeler sirasi ve icerigi korunmali", lineWords == words)
    }
}
