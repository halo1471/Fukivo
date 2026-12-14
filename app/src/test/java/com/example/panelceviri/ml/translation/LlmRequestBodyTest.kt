package com.example.panelceviri.ml.translation

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmRequestBodyTest {

    @Test
    fun `OpenAI govdesi topP ve maxTokens alanlarini tasir`() {
        val body = buildOpenAiChatBody(
            model = "gpt-4o-mini",
            systemPrompt = "sistem",
            userPrompt = "kullanici",
            temperature = 0.3f,
            topP = 0.9f,
            maxTokens = 512,
            jsonMode = true,
        )
        assertEquals(0.9f, body["top_p"]!!.jsonPrimitive.content.toFloat())
        assertEquals(512, body["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertEquals("gpt-4o-mini", body["model"]!!.jsonPrimitive.content)
    }

    @Test
    fun `OpenAI govdesinde maxTokens bos ise alan yazilmaz`() {
        val body = buildOpenAiChatBody(
            model = "m", systemPrompt = "s", userPrompt = "u",
            temperature = 0.3f, topP = 0.85f, maxTokens = null, jsonMode = false,
        )
        assertFalse(body.containsKey("max_tokens"))
        assertTrue(body.containsKey("top_p"))
    }

    @Test
    fun `Gemini govdesi generationConfig icine topP ve maxOutputTokens yazar`() {
        val body = buildGeminiBody(
            systemPrompt = "s", userPrompt = "u",
            temperature = 0.3f, topP = 0.7f, maxTokens = 1024, jsonMode = true,
        )
        val config = body["generationConfig"]!!.jsonObject
        assertEquals(0.7f, config["topP"]!!.jsonPrimitive.content.toFloat())
        assertEquals(1024, config["maxOutputTokens"]!!.jsonPrimitive.content.toInt())
        assertEquals("application/json", config["responseMimeType"]!!.jsonPrimitive.content)
    }

    @Test
    fun `Gemini govdesinde maxTokens bos ise alan yazilmaz`() {
        val body = buildGeminiBody(
            systemPrompt = "s", userPrompt = "u",
            temperature = 0.3f, topP = 0.85f, maxTokens = null, jsonMode = false,
        )
        assertFalse(body["generationConfig"]!!.jsonObject.containsKey("maxOutputTokens"))
    }

    @Test
    fun `Ollama govdesi options icine top_p ve num_predict yazar`() {
        val body = buildOllamaBody(
            model = "llama3.1", systemPrompt = "s", userPrompt = "u",
            temperature = 0.3f, topP = 0.6f, maxTokens = 256, jsonMode = true,
        )
        val options = body["options"]!!.jsonObject
        assertEquals(0.6f, options["top_p"]!!.jsonPrimitive.content.toFloat())
        assertEquals(256, options["num_predict"]!!.jsonPrimitive.content.toInt())
        assertEquals("json", body["format"]!!.jsonPrimitive.content)
    }

    @Test
    fun `Ollama govdesinde maxTokens bos ise alan yazilmaz`() {
        val body = buildOllamaBody(
            model = "m", systemPrompt = "s", userPrompt = "u",
            temperature = 0.3f, topP = 0.85f, maxTokens = null, jsonMode = false,
        )
        assertFalse(body["options"]!!.jsonObject.containsKey("num_predict"))
    }
}
