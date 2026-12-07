package com.example.panelceviri.extension.cloudflare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudflareCookiesTest {

    @Test
    fun `clearance degerini baska cerezlerin arasindan bulur`() {
        assertEquals(
            "abc123",
            CloudflareCookies.clearance("a=1; cf_clearance=abc123; b=2"),
        )
        assertEquals(
            "abc123",
            CloudflareCookies.clearance("cf_clearance=abc123"),
        )
    }

    @Test
    fun `clearance yoksa null doner`() {
        assertNull(CloudflareCookies.clearance(null))
        assertNull(CloudflareCookies.clearance(""))
        assertNull(CloudflareCookies.clearance("a=1; b=2"))
    }

    @Test
    fun `bos clearance degeri yok sayilir`() {
        assertNull(CloudflareCookies.clearance("cf_clearance="))
        assertNull(CloudflareCookies.clearance("cf_clearance=; a=1"))
    }

    @Test
    fun `onceki degerle ayni cerez taze sayilmaz`() {
        assertFalse(CloudflareCookies.isFresh("cf_clearance=abc", "abc"))
    }

    @Test
    fun `farkli deger taze sayilir`() {
        assertTrue(CloudflareCookies.isFresh("cf_clearance=def", "abc"))
        assertTrue(CloudflareCookies.isFresh("a=1; cf_clearance=def", null))
    }

    @Test
    fun `cerez yoksa taze degildir`() {
        assertFalse(CloudflareCookies.isFresh(null, null))
        assertFalse(CloudflareCookies.isFresh("a=1", "abc"))
    }
}
