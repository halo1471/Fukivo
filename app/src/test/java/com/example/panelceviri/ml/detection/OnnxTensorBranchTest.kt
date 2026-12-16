package com.example.panelceviri.ml.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tip-dallı tampon seçimi: INT64 labels longBuffer dalına gider; uyumsuz
 * tip NPE üretmeden VALUE fallback'ine düşer.
 */
class OnnxTensorBranchTest {

    @Test
    fun `sinif eslemesi text_bubble BUBBLE text_free FREE_TEXT`() {
        val labels = OnnxBubbleDetector.DEFAULT_CLASS_LABELS
        assertEquals(
            com.example.panelceviri.domain.analysis.BubbleType.BUBBLE,
            OnnxBubbleDetector.typeForClassIndex(0, labels, absoluteBoxes = true),
        )
        assertEquals(
            com.example.panelceviri.domain.analysis.BubbleType.BUBBLE,
            OnnxBubbleDetector.typeForClassIndex(1, labels, absoluteBoxes = true),
        )
        assertEquals(
            com.example.panelceviri.domain.analysis.BubbleType.FREE_TEXT,
            OnnxBubbleDetector.typeForClassIndex(2, labels, absoluteBoxes = true),
        )
    }

    @Test
    fun `tip adlarina gore dal secimi`() {
        assertEquals(
            OnnxBubbleDetector.TensorBufferBranch.FLOAT,
            OnnxBubbleDetector.bufferBranchFor("FLOAT"),
        )
        assertEquals(
            OnnxBubbleDetector.TensorBufferBranch.LONG,
            OnnxBubbleDetector.bufferBranchFor("INT64"),
        )
        assertEquals(
            OnnxBubbleDetector.TensorBufferBranch.INT,
            OnnxBubbleDetector.bufferBranchFor("INT32"),
        )
        assertEquals(
            OnnxBubbleDetector.TensorBufferBranch.VALUE,
            OnnxBubbleDetector.bufferBranchFor("STRING"),
        )
        assertEquals(
            OnnxBubbleDetector.TensorBufferBranch.VALUE,
            OnnxBubbleDetector.bufferBranchFor(null),
        )
        assertEquals(
            OnnxBubbleDetector.TensorBufferBranch.LONG,
            OnnxBubbleDetector.bufferBranchFor("int64"),
        )
    }
}
