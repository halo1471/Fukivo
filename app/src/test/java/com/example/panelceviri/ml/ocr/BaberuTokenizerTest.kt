package com.example.panelceviri.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FAZ B1: Baberu karakter düzeyi tokenizer (saf Kotlin). */
class BaberuTokenizerTest {

    @Test
    fun `decode ozel tokenlari atlar ve karakterleri birlestirir`() {
        val tokenizer = BaberuTokenizer.fromVocabJson("[\"A\", \"B\", \"あ\"]")
        assertEquals("AB", tokenizer.decode(intArrayOf(1, 4, 5, 2)))
        assertEquals("あ", tokenizer.decode(intArrayOf(6)))
        assertEquals("", tokenizer.decode(intArrayOf(0, 1, 2, 3)))
    }

    @Test
    fun `bilinmeyen id sessizce atlanir`() {
        val tokenizer = BaberuTokenizer.fromVocabJson("[\"A\"]")
        assertEquals("A", tokenizer.decode(intArrayOf(4, 99)))
    }

    @Test
    fun `vocabSize ozel tokenlar dahil`() {
        assertEquals(5, BaberuTokenizer.fromVocabJson("[\"A\"]").vocabSize)
    }

    @Test
    fun `contentIds harf ve rakam icerir sembol ve uzun cizgiyi icermez`() {
        // 4=A, 5=ー, 6=!, 7=5, 8=あ
        val tokenizer = BaberuTokenizer.fromVocabJson("[\"A\", \"ー\", \"!\", \"5\", \"あ\"]")
        assertTrue(4 in tokenizer.contentIds)
        assertFalse(5 in tokenizer.contentIds)
        assertFalse(6 in tokenizer.contentIds)
        assertTrue(7 in tokenizer.contentIds)
        assertTrue(8 in tokenizer.contentIds)
    }
}
