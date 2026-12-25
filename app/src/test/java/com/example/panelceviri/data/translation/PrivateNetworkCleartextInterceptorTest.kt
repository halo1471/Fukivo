package com.example.panelceviri.data.translation

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateNetworkCleartextInterceptorTest {

    private val interceptor = PrivateNetworkCleartextInterceptor()

    @Test
    fun `genel http engellenir`() {
        assertFalse(interceptor.isAllowed("http://example.com/v1".toHttpUrl()))
        assertFalse(interceptor.isAllowed("http://8.8.8.8/x".toHttpUrl()))
    }

    @Test
    fun `ozel lan http serbest`() {
        assertTrue(interceptor.isAllowed("http://192.168.1.5:8080".toHttpUrl()))
        assertTrue(interceptor.isAllowed("http://10.0.2.2:11434".toHttpUrl()))
        assertTrue(interceptor.isAllowed("http://localhost:1234".toHttpUrl()))
        assertTrue(interceptor.isAllowed("http://100.127.6.60:8787".toHttpUrl()))
    }

    @Test
    fun `https her zaman serbest`() {
        assertTrue(interceptor.isAllowed("https://example.com".toHttpUrl()))
    }
}
