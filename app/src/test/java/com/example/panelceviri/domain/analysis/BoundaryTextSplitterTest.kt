package com.example.panelceviri.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundaryTextSplitterTest {

    @Test
    fun `bos metin her parcaya bos dize verir`() {
        val parts = BoundaryTextSplitter.split("   ", listOf(1f, 2f))

        assertEquals(listOf("", ""), parts)
    }

    @Test
    fun `agirlik oranina gore boler ve kelime parcalamaz`() {
        val text = "bir iki uc dort bes alti yedi sekiz"

        val parts = BoundaryTextSplitter.split(text, listOf(1f, 1f, 2f))

        assertEquals(3, parts.size)
        assertEquals(
            "bir iki uc dort bes alti yedi sekiz",
            parts.joinToString(" ").replace(Regex(" +"), " ").trim(),
        )
        // Hiçbir kelime ikiye ayrılmaz; tüm parçalar dolu.
        assertTrue(parts.all { it.isNotBlank() })
        val words = parts.flatMap { it.split(" ") }
        assertEquals(8, words.size)
    }

    @Test
    fun `kelimeden fazla parca istendiginde fazlalik bos kalir`() {
        val parts = BoundaryTextSplitter.split("tek kelime", listOf(1f, 1f, 1f))

        assertEquals(3, parts.size)
        assertEquals(listOf("tek", "kelime", ""), parts)
    }

    @Test
    fun `sifir agirlik toplami esit dagitilir`() {
        val parts = BoundaryTextSplitter.split("a b c d", listOf(0f, 0f))

        assertEquals(2, parts.size)
        assertEquals("a b", parts[0])
        assertEquals("c d", parts[1])
    }
}
