package com.example.panelceviri.domain.translation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleFreeFallbackTest {

    @Test
    fun `sira korunur ve ilk basarida durur`() = runBlocking {
        val attempts = mutableListOf<String>()
        val result = GoogleFreeFallback.runFirstSuccess { variant ->
            attempts += variant
            if (variant == "dict-chrome-ex") "ceviri" else null
        }
        assertEquals(listOf("at", "gtx", "dict-chrome-ex"), attempts)
        assertEquals("dict-chrome-ex", result?.variant)
        assertEquals("ceviri", result?.value)
    }

    @Test
    fun `hepsi basarisizsa null doner`() = runBlocking {
        val result = GoogleFreeFallback.runFirstSuccess<String> { null }
        assertNull(result)
    }

    @Test
    fun `duzen at ile baslar ve diger yedekler korunur`() {
        assertEquals(
            listOf("at", "gtx", "dict-chrome-ex", "tw-ob", "webapp"),
            GoogleFreeFallback.ORDER,
        )
        assertEquals("at", GoogleFreeFallback.ORDER.first())
    }
}
