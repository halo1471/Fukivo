package com.example.panelceviri.domain.translation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoogleHttpCooldownTest {

    @Before
    fun setUp() {
        GoogleHttpCooldown.clear()
    }

    @After
    fun tearDown() {
        GoogleHttpCooldown.clear()
    }

    @Test
    fun `tum uclar 429 ise bes dakika soguma baslar`() {
        val start = 1_000_000L
        GoogleHttpCooldown.recordRateLimit(start)

        assertTrue(GoogleHttpCooldown.isActive(start + 1))
        assertEquals(300L, GoogleHttpCooldown.remainingSeconds(start))
        assertFalse(GoogleHttpCooldown.isActive(start + GoogleHttpCooldown.COOLDOWN_MS))
    }

    @Test
    fun `basarili http sogumayi temizler`() {
        GoogleHttpCooldown.recordRateLimit()
        assertTrue(GoogleHttpCooldown.isActive())

        GoogleHttpCooldown.clear()

        assertFalse(GoogleHttpCooldown.isActive())
        assertEquals(0L, GoogleHttpCooldown.remainingMillis())
    }
}
