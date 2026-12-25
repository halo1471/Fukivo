package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationUrlValidatorTest {

    @Test
    fun `https genel internet serbest`() {
        assertEquals(
            TranslationUrlValidator.Result.Allowed,
            TranslationUrlValidator.validate("https://api.openai.com/v1"),
        )
    }

    @Test
    fun `http genel internet reddedilir`() {
        val result = TranslationUrlValidator.validate("http://api.openai.com/v1")
        assertTrue(result is TranslationUrlValidator.Result.Rejected)
    }

    @Test
    fun `http ozel lan ve localhost serbest`() {
        listOf(
            "http://192.168.1.20:11434",
            "http://10.0.0.5:8080",
            "http://172.16.0.9",
            "http://172.31.255.1",
            "http://localhost:8080",
            "http://127.0.0.1:1234",
            "http://10.0.2.2:11434",
            "http://100.127.6.60:8787",
            "http://100.64.0.1:8080",
        ).forEach { url ->
            assertEquals(
                "beklenen izin: $url",
                TranslationUrlValidator.Result.Allowed,
                TranslationUrlValidator.validate(url),
            )
        }
    }

    @Test
    fun `172 aralik disi reddedilir`() {
        assertTrue(
            TranslationUrlValidator.validate("http://172.32.0.1") is
                TranslationUrlValidator.Result.Rejected,
        )
    }

    @Test
    fun `anahtar parametreli url reddedilir`() {
        assertTrue(
            TranslationUrlValidator.validate("https://example.com/v1?api_key=abc") is
                TranslationUrlValidator.Result.Rejected,
        )
    }

    @Test
    fun `gecersiz sema reddedilir`() {
        assertTrue(
            TranslationUrlValidator.validate("ftp://example.com") is
                TranslationUrlValidator.Result.Rejected,
        )
    }

    @Test
    fun `isPrivateHost dogru siniflandirir`() {
        assertTrue(TranslationUrlValidator.isPrivateHost("192.168.0.2"))
        assertTrue(TranslationUrlValidator.isPrivateHost("10.1.2.3"))
        assertTrue(TranslationUrlValidator.isPrivateHost("172.20.1.1"))
        assertTrue(TranslationUrlValidator.isPrivateHost("localhost"))
        assertTrue(TranslationUrlValidator.isPrivateHost("100.64.0.1"))
        assertTrue(TranslationUrlValidator.isPrivateHost("100.127.255.254"))
        assertFalse(TranslationUrlValidator.isPrivateHost("100.63.255.255"))
        assertFalse(TranslationUrlValidator.isPrivateHost("100.128.0.0"))
        assertFalse(TranslationUrlValidator.isPrivateHost("8.8.8.8"))
        assertFalse(TranslationUrlValidator.isPrivateHost("example.com"))
    }
}
