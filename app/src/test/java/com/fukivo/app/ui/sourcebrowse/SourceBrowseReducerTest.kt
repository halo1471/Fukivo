package com.fukivo.app.ui.sourcebrowse

import eu.kanade.tachiyomi.network.CloudflareChallengeException
import eu.kanade.tachiyomi.network.HttpException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceBrowseReducerTest {

    private fun card(url: String) = MangaCard(
        url = url,
        title = url,
        thumbnailUrl = null,
        author = null,
    )

    @Test
    fun `sekme basliklari kisadir`() {
        assertEquals(com.fukivo.app.R.string.sourcebrowse_tab_popular, SourceTab.POPULAR.labelRes)
        assertEquals(com.fukivo.app.R.string.sourcebrowse_tab_latest, SourceTab.LATEST.labelRes)
        assertEquals(com.fukivo.app.R.string.sourcebrowse_tab_search, SourceTab.SEARCH.labelRes)
    }

    @Test
    fun `supportsLatest false ise latest sekmesi yok`() {
        assertEquals(
            listOf(SourceTab.POPULAR, SourceTab.SEARCH),
            SourceBrowseReducer.tabsFor(false),
        )
        assertEquals(
            listOf(SourceTab.POPULAR, SourceTab.LATEST, SourceTab.SEARCH),
            SourceBrowseReducer.tabsFor(true),
        )
    }

    @Test
    fun `sekme degisince diger listeler korunur`() {
        var state = SourceBrowseState()
        state = SourceBrowseReducer.pageLoaded(
            state,
            SourceTab.POPULAR,
            1,
            listOf(card("a")),
            hasNextPage = true,
            append = false,
        )

        state = SourceBrowseReducer.selectTab(state, SourceTab.SEARCH)

        assertEquals(SourceTab.SEARCH, state.selectedTab)
        assertEquals(listOf("a"), state.popular.items.map { it.url })
        assertEquals(1, state.popular.lastLoadedPage)
    }

    @Test
    fun `desteklenmeyen sekme secilemez`() {
        val state = SourceBrowseState(tabs = listOf(SourceTab.POPULAR, SourceTab.SEARCH))

        assertEquals(
            SourceTab.POPULAR,
            SourceBrowseReducer.selectTab(state, SourceTab.LATEST).selectedTab,
        )
    }

    @Test
    fun `sonraki sayfa eklenir ve ayni url tekrar edilmez`() {
        var state = SourceBrowseState()
        state = SourceBrowseReducer.pageLoaded(
            state,
            SourceTab.POPULAR,
            1,
            listOf(card("a"), card("b")),
            hasNextPage = true,
            append = false,
        )
        state = SourceBrowseReducer.pageLoaded(
            state,
            SourceTab.POPULAR,
            2,
            listOf(card("b"), card("c")),
            hasNextPage = true,
            append = true,
        )

        assertEquals(listOf("a", "b", "c"), state.popular.items.map { it.url })
        assertEquals(2, state.popular.lastLoadedPage)
        assertEquals(3, state.popular.nextPage)
        assertTrue(state.popular.hasNextPage)
    }

    @Test
    fun `bastan yukleme listeyi degistirir`() {
        var state = SourceBrowseReducer.pageLoaded(
            SourceBrowseState(),
            SourceTab.POPULAR,
            1,
            listOf(card("a")),
            hasNextPage = false,
            append = false,
        )
        state = SourceBrowseReducer.pageLoaded(
            state,
            SourceTab.POPULAR,
            1,
            listOf(card("b")),
            hasNextPage = false,
            append = false,
        )

        assertEquals(listOf("b"), state.popular.items.map { it.url })
        assertFalse(state.popular.hasNextPage)
    }

    @Test
    fun `ekleme hatasinda liste korunur ve ayni sayfa yeniden denenir`() {
        var state = SourceBrowseReducer.pageLoaded(
            SourceBrowseState(),
            SourceTab.POPULAR,
            1,
            listOf(card("a")),
            hasNextPage = true,
            append = false,
        )
        state = SourceBrowseReducer.loadStarted(state, SourceTab.POPULAR, append = true)
        state = SourceBrowseReducer.loadFailed(
            state,
            SourceTab.POPULAR,
            SourceBrowseError("hata"),
        )

        assertEquals(listOf("a"), state.popular.items.map { it.url })
        assertEquals(2, state.popular.nextPage)
        assertFalse(state.popular.isLoadingMore)
        assertEquals("hata", state.popular.error?.message)

        val request = SourceBrowseReducer.retryRequest(state, SourceTab.POPULAR)
        assertEquals(2, request.page)
        assertTrue(request.append)
    }

    @Test
    fun `ilk yukleme hatasinda sayfa 1 bastan denenir`() {
        var state = SourceBrowseReducer.loadStarted(
            SourceBrowseState(),
            SourceTab.POPULAR,
            append = false,
        )
        state = SourceBrowseReducer.loadFailed(
            state,
            SourceTab.POPULAR,
            SourceBrowseError("hata"),
        )

        val request = SourceBrowseReducer.retryRequest(state, SourceTab.POPULAR)
        assertEquals(1, request.page)
        assertFalse(request.append)
    }

    @Test
    fun `yeni arama yalniz arama sekmesini sifirlar`() {
        var state = SourceBrowseReducer.pageLoaded(
            SourceBrowseState(),
            SourceTab.POPULAR,
            1,
            listOf(card("a")),
            hasNextPage = true,
            append = false,
        )
        state = SourceBrowseReducer.pageLoaded(
            state,
            SourceTab.SEARCH,
            1,
            listOf(card("s")),
            hasNextPage = true,
            append = false,
        )

        state = SourceBrowseReducer.searchSubmitted(state, "abc")

        assertEquals(SourceTab.SEARCH, state.selectedTab)
        assertEquals("abc", state.searchDraft)
        assertEquals("abc", state.searchQuery)
        assertTrue(state.search.items.isEmpty())
        assertEquals(listOf("a"), state.popular.items.map { it.url })
    }

    @Test
    fun `yukleme baslarken hata temizlenir`() {
        var state = SourceBrowseReducer.loadFailed(
            SourceBrowseState(),
            SourceTab.POPULAR,
            SourceBrowseError("hata"),
        )
        state = SourceBrowseReducer.loadStarted(state, SourceTab.POPULAR, append = false)

        assertNull(state.popular.error)
        assertTrue(state.popular.isLoading)
        assertFalse(state.popular.isLoadingMore)
    }

    @Test
    fun `cloudflare istisnasi dogrulama aksiyonu ister`() {
        assertTrue(CloudflareChallengeException("cf").toSourceBrowseError().isCloudflare)
    }

    @Test
    fun `sarmalanmis cloudflare istisnasi taninir`() {
        val wrapped = IOException("sarmal", CloudflareChallengeException("cf"))

        assertTrue(wrapped.toSourceBrowseError().isCloudflare)
    }

    @Test
    fun `duz 403 dogrulama aksiyonu istemez`() {
        assertFalse(HttpException(403).toSourceBrowseError().isCloudflare)
    }
}
