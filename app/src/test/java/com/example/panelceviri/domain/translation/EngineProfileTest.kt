package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineProfileTest {

    @Test
    fun `yerel motor anahtarsiz gecerli`() {
        val profile = EngineProfile(
            id = "1",
            name = "Ollama",
            type = TranslationEngineType.LOCAL,
            baseUrl = "http://10.0.2.2:11434",
            model = "llama3.1",
        )
        assertTrue(profile.validationErrors().isEmpty())
        assertFalse(profile.requiresApiKey())
    }

    @Test
    fun `ozel lan openai anahtarsiz gecerli`() {
        val profile = EngineProfile(
            id = "2",
            name = "LM Studio",
            type = TranslationEngineType.OPENAI,
            baseUrl = "http://192.168.1.10:1234",
            model = "local-model",
        )
        assertFalse(profile.requiresApiKey())
        assertTrue(profile.validationErrors().isEmpty())
    }

    @Test
    fun `genel internet openai anahtar ister`() {
        val profile = EngineProfile(
            id = "3",
            name = "OpenAI",
            type = TranslationEngineType.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            model = "gpt-4o-mini",
        )
        assertTrue(profile.requiresApiKey())
        assertTrue(profile.validationErrors().any { it.contains("API anahtarı") })
    }

    @Test
    fun `genel internet http adresi reddedilir`() {
        val profile = EngineProfile(
            id = "4",
            name = "Kotu",
            type = TranslationEngineType.OPENAI,
            baseUrl = "http://api.openai.com/v1",
            model = "x",
            apiKey = "k",
        )
        assertTrue(profile.validationErrors().isNotEmpty())
    }

    @Test
    fun `toString anahtari redakte eder`() {
        val profile = EngineProfile(
            id = "5",
            name = "Gemini",
            type = TranslationEngineType.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            model = "gemini-1.5-flash",
            apiKey = "gizli-anahtar-123",
        )
        val text = profile.toString()
        assertFalse(text.contains("gizli-anahtar-123"))
        assertTrue(text.contains("***"))
    }

    @Test
    fun `normalize degerleri sinirlar`() {
        val profile = EngineProfile(
            id = "6",
            name = "  ",
            type = TranslationEngineType.OPENAI,
            baseUrl = " https://api.openai.com/v1/ ",
            model = " ",
            temperature = 9f,
            topP = 5f,
            maxTokens = 0,
            maxConcurrentRequests = 99,
        ).normalized()
        assertEquals("OpenAI uyumlu", profile.name)
        assertEquals("https://api.openai.com/v1", profile.baseUrl)
        assertEquals("gpt-4o-mini", profile.model)
        assertEquals(1.5f, profile.temperature)
        assertEquals(1f, profile.topP)
        assertEquals(null, profile.maxTokens)
        assertEquals(4, profile.maxConcurrentRequests)
    }
}
