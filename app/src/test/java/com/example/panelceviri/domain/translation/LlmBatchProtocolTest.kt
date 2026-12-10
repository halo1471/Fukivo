package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LlmBatchProtocolTest {

    @Test
    fun `duz json ayristirilir`() {
        val result = LlmBatchProtocol.parse(
            """{"bubbles":[{"id":1,"text":"Merhaba","skip":false},{"id":2,"text":"Dunya"}]}""",
            expectedIds = listOf(1, 2),
        )
        assertNotNull(result)
        assertEquals(2, result!!.size)
        assertEquals("Merhaba", result[0].text)
    }

    @Test
    fun `json citleri temizlenir`() {
        val raw = "```json\n{\"bubbles\":[{\"id\":1,\"text\":\"Selam\"}]}\n```"
        val result = LlmBatchProtocol.parse(raw, expectedIds = listOf(1))
        assertEquals("Selam", result?.first()?.text)
    }

    @Test
    fun `bozuk json null doner`() {
        assertNull(LlmBatchProtocol.parse("bu json degil"))
        assertNull(LlmBatchProtocol.parse("{\"bubbles\":[}"))
    }

    @Test
    fun `dizi koku desteklenir`() {
        val result = LlmBatchProtocol.parse("""[{"id":3,"text":"Uc"}]""", expectedIds = listOf(3))
        assertEquals("Uc", result?.first()?.text)
    }

    @Test
    fun `eksik id null doner`() {
        assertNull(
            LlmBatchProtocol.parse(
                """{"bubbles":[{"id":1,"text":"A"}]}""",
                expectedIds = listOf(1, 2),
            ),
        )
    }

    @Test
    fun `skip alani okunur`() {
        val result = LlmBatchProtocol.parse("""{"bubbles":[{"id":1,"text":"","skip":true}]}""")
        assertEquals(true, result?.first()?.skip)
    }
}
