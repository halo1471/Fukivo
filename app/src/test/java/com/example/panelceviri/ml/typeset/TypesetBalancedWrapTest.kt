package com.example.panelceviri.ml.typeset

import org.junit.Assert.assertEquals
import org.junit.Test

class TypesetBalancedWrapTest {

    private val measurer = object : TextMeasurer {
        override fun widthPx(text: String, sizeSp: Float): Float = text.length * sizeSp * 0.6f
        override fun lineHeightPx(sizeSp: Float): Float = sizeSp * 1.2f
    }

    @Test
    fun `son satir sarkmasi dengeli kirma ile azalir`() {
        // Açgözlü: [aaaa bbbb cccc (84px), dddd (24px)] -> dengeli: iki satır da 54px.
        val lines = TypesetLayoutEngine.wrap(
            text = "aaaa bbbb cccc dddd",
            maxWidth = 100f,
            size = 10f,
            measurer = measurer,
            allowWordBreak = false,
        )
        assertEquals(listOf("aaaa bbbb", "cccc dddd"), lines)
    }
}
