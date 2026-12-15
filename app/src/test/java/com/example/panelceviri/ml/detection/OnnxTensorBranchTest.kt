package com.example.panelceviri.ml.detection

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tur 1 kalan-2 dal seçimi: TensorInfo.type adından tampon dalı.
 * INT64 labels için longBuffer dalı zorunludur; floatBuffer NPE'i bu yolla önlenir.
 */
class OnnxTensorBranchTest {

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
