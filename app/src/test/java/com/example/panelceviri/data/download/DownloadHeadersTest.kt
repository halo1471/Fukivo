package com.example.panelceviri.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHeadersTest {

    private val pageUrl = "https://example.com/chapter/1"
    private val userAgent = "TestAgent/1.0"

    @Test
    fun `noReferrer true sends no Referer`() {
        val plan = DownloadHeaders.initial(noReferrer = true)
        assertFalse(plan.includeReferer)
        val headers = DownloadHeaders.build(plan, pageUrl, userAgent, cookie = null)
        assertFalse(headers.containsKey("Referer"))
    }

    @Test
    fun `noReferrer false sends page url as Referer`() {
        val plan = DownloadHeaders.initial(noReferrer = false)
        assertTrue(plan.includeReferer)
        val headers = DownloadHeaders.build(plan, pageUrl, userAgent, cookie = null)
        assertEquals(pageUrl, headers["Referer"])
    }

    @Test
    fun `403 flip removes Referer when it was present`() {
        val plan = DownloadHeaders.initial(noReferrer = false)
        val flipped = DownloadHeaders.afterAuthFailure(plan)
        assertFalse(flipped.includeReferer)
        assertFalse(DownloadHeaders.build(flipped, pageUrl, userAgent, null).containsKey("Referer"))
    }

    @Test
    fun `403 flip adds Referer when it was absent`() {
        val plan = DownloadHeaders.initial(noReferrer = true)
        val flipped = DownloadHeaders.afterAuthFailure(plan)
        assertTrue(flipped.includeReferer)
        assertEquals(pageUrl, DownloadHeaders.build(flipped, pageUrl, userAgent, null)["Referer"])
    }

    @Test
    fun `never sends Origin and always sends Accept, User-Agent and cookies`() {
        val headers = DownloadHeaders.build(
            DownloadHeaders.initial(noReferrer = false),
            pageUrl,
            userAgent,
            cookie = "session=abc",
        )
        assertEquals(DownloadHeaders.ACCEPT_VALUE, headers["Accept"])
        assertEquals(userAgent, headers["User-Agent"])
        assertEquals("session=abc", headers["Cookie"])
        assertFalse(headers.keys.any { it.equals("Origin", ignoreCase = true) })
        assertFalse(headers.keys.any { it.equals("Referrer", ignoreCase = true) })
    }
}
