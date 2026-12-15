package com.example.panelceviri.ml.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PaddleOCR CTC greedy çözücü: blank (0) ve ardışık tekrar atılır; sözlük
 * 1..N eşlenir; son sınıf boşluk kabul edilir.
 */
class PaddleCtcDecoderTest {

    private val dictionary = listOf("a", "b", "c", "d")

    /** [highest] sınıfı 4.0, diğerleri 0.0 olan tek zaman adımı üretir. */
    private fun step(classCount: Int, highest: Int): FloatArray =
        FloatArray(classCount) { if (it == highest) 4f else 0f }

    @Test
    fun `ardisik tekrar ve blank atilir`() {
        val classCount = dictionary.size + 2 // +blank +space
        val logits = step(classCount, 1) + step(classCount, 1) + step(classCount, 0) +
            step(classCount, 2) + step(classCount, 2) + step(classCount, 3)
        val decoded = PaddleCtcDecoder.decode(
            logits = logits,
            timeSteps = 6,
            classCount = classCount,
            dictionary = dictionary,
        )
        assertEquals("abc", decoded.text)
        assertEquals(listOf(1, 2, 3), decoded.classIndices)
        assertTrue(decoded.confidence > 0f)
    }

    @Test
    fun `son sinif bosluk olarak cozulur`() {
        val classCount = dictionary.size + 2
        val logits = step(classCount, 1) + step(classCount, dictionary.size + 1) + step(classCount, 2)
        val decoded = PaddleCtcDecoder.decode(logits, 3, classCount, dictionary)
        assertEquals("a b", decoded.text)
    }

    @Test
    fun `sozluk disi sinif atlanir`() {
        val decoded = PaddleCtcDecoder.decode(
            logits = step(10, 9),
            timeSteps = 1,
            classCount = 10,
            dictionary = dictionary,
        )
        assertEquals("", decoded.text)
        assertEquals(0f, decoded.confidence, 0.0001f)
    }

    @Test
    fun `bos girdi bos metin`() {
        val decoded = PaddleCtcDecoder.decode(FloatArray(0), 0, 6, dictionary)
        assertEquals("", decoded.text)
        assertEquals(emptyList<Int>(), decoded.classIndices)
    }

    @Test
    fun `sinirli zaman adimi logit boyutunu asmaz`() {
        val classCount = dictionary.size + 2
        val logits = step(classCount, 1)
        val decoded = PaddleCtcDecoder.decode(logits, timeSteps = 99, classCount = classCount, dictionary = dictionary)
        assertEquals("a", decoded.text)
    }

    @Test
    fun `karakter esleme sinirlari`() {
        assertNull(PaddleCtcDecoder.characterFor(0, dictionary, 6))
        assertEquals("a", PaddleCtcDecoder.characterFor(1, dictionary, 6))
        assertEquals("d", PaddleCtcDecoder.characterFor(4, dictionary, 6))
        assertEquals(" ", PaddleCtcDecoder.characterFor(5, dictionary, 6))
        assertNull(PaddleCtcDecoder.characterFor(6, dictionary, 6))
    }

    @Test
    fun `softmax kapaliyken deger kirpilir`() {
        val decoded = PaddleCtcDecoder.decode(
            logits = floatArrayOf(0f, 2f, 0f, 0f, 0f, 0f),
            timeSteps = 1,
            classCount = 6,
            dictionary = dictionary,
            applySoftmax = false,
        )
        assertEquals("a", decoded.text)
        assertEquals(1f, decoded.confidence, 0.0001f)
    }

    @Test
    fun `akisli cozucu dizi cozucusuyle birebir ayni sonucu verir`() {
        val classCount = dictionary.size + 2
        val logits = step(classCount, 1) + step(classCount, 1) + step(classCount, 0) +
            step(classCount, dictionary.size + 1) + step(classCount, 2) + step(classCount, 3)
        val fromArray = PaddleCtcDecoder.decode(logits, 6, classCount, dictionary)
        val fromStream = PaddleCtcDecoder.decodeStreaming(
            java.nio.FloatBuffer.wrap(logits.copyOf()),
            6,
            classCount,
            dictionary,
        )
        assertEquals(fromArray.text, fromStream.text)
        assertEquals(fromArray.classIndices, fromStream.classIndices)
        assertEquals(fromArray.confidence, fromStream.confidence, 0.0001f)
        assertEquals("a bc", fromStream.text)
    }
}
