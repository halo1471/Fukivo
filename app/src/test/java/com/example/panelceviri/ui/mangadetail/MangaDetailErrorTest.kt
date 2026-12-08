package com.example.panelceviri.ui.mangadetail

import com.example.panelceviri.ui.sourcebrowse.toSourceBrowseError
import eu.kanade.tachiyomi.network.CloudflareChallengeException
import eu.kanade.tachiyomi.network.HttpException
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Seri detayinda "Tarayıcıda doğrula" aksiyonu yalnizca gercek Cloudflare
 * challenge hatasinda gorunmelidir.
 */
class MangaDetailErrorTest {

    @Test
    fun `cloudflare challenge taninir`() {
        assertTrue(CloudflareChallengeException("cf").toSourceBrowseError().isCloudflare)
    }

    @Test
    fun `sarmalanmis cloudflare nedeni taninir`() {
        val wrapped = IOException("sarmal", CloudflareChallengeException("cf"))
        assertTrue(wrapped.toSourceBrowseError().isCloudflare)
    }

    @Test
    fun `duz 403 cloudflare sayilmaz`() {
        assertFalse(HttpException(403).toSourceBrowseError().isCloudflare)
        assertFalse(HttpException(503).toSourceBrowseError().isCloudflare)
    }
}
