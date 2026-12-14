package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.TranslationBubble
import com.example.panelceviri.domain.translation.TranslationRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmBatchExecutorTest {

    private val request = TranslationRequest(
        bubbles = listOf(
            TranslationBubble(1, "Hello"),
            TranslationBubble(2, "World"),
        ),
        sourceLanguage = "en",
        targetLanguage = "tr",
    )

    private class FakeChatClient(
        private val handler: suspend (userPrompt: String, jsonMode: Boolean) -> String,
    ) : LlmChatClient {
        override val engineLabel: String = "Fake"
        val jsonModes = mutableListOf<Boolean>()
        var calls = 0

        override suspend fun complete(
            systemPrompt: String,
            userPrompt: String,
            temperature: Float,
            jsonMode: Boolean,
            topP: Float,
            maxTokens: Int?,
        ): String {
            calls++
            jsonModes += jsonMode
            return handler(userPrompt, jsonMode)
        }
    }

    @Test
    fun `http 400 alinca response format olmadan tekrar dener`() = runBlocking {
        val client = FakeChatClient { _, jsonMode ->
            if (jsonMode) throw TranslationHttpException(400, "response_format unsupported")
            """{"bubbles":[{"id":1,"text":"Merhaba"},{"id":2,"text":"Dunya"}]}"""
        }
        val result = LlmBatchExecutor(client, baseBackoffMillis = 0)
            .translate(request, "system", 0.2f)

        assertEquals(listOf(true, false), client.jsonModes)
        assertEquals("Merhaba", result.bubbles.first { it.id == 1 }.text)
    }

    @Test
    fun `bozuk json iki denemeden sonra tekil cevirme yapar`() = runBlocking {
        val client = FakeChatClient { prompt, jsonMode ->
            if (jsonMode) {
                "bu json degil"
            } else {
                val id = Regex("id: (\\d+)").find(prompt)?.groupValues?.get(1)?.toInt() ?: 1
                """{"bubbles":[{"id":$id,"text":"tek-$id"}]}"""
            }
        }
        val result = LlmBatchExecutor(client, baseBackoffMillis = 0)
            .translate(request, "system", 0.2f)

        assertEquals("tek-1", result.bubbles.first { it.id == 1 }.text)
        assertEquals("tek-2", result.bubbles.first { it.id == 2 }.text)
        // 2 toplu deneme + 2 tekil cagri
        assertEquals(4, client.calls)
    }

    @Test
    fun `gecici 429 hatasi geri cekilmeyle tekrar denenir`() = runBlocking {
        var first = true
        val client = FakeChatClient { _, _ ->
            if (first) {
                first = false
                throw TranslationHttpException(429, "rate limit")
            }
            """{"bubbles":[{"id":1,"text":"Merhaba"},{"id":2,"text":"Dunya"}]}"""
        }
        val result = LlmBatchExecutor(client, baseBackoffMillis = 0)
            .translate(request, "system", 0.2f)

        assertTrue(client.calls >= 2)
        assertEquals("Merhaba", result.bubbles.first { it.id == 1 }.text)
    }

    @Test
    fun `json citleri temizlenir`() = runBlocking {
        val client = FakeChatClient { _, _ ->
            "```json\n{\"bubbles\":[{\"id\":1,\"text\":\"A\"},{\"id\":2,\"text\":\"B\"}]}\n```"
        }
        val result = LlmBatchExecutor(client, baseBackoffMillis = 0)
            .translate(request, "system", 0.2f)
        assertEquals("A", result.bubbles.first { it.id == 1 }.text)
    }
}
