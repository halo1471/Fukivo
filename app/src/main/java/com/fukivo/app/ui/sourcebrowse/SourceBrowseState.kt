package com.fukivo.app.ui.sourcebrowse

import com.fukivo.app.R
import eu.kanade.tachiyomi.network.CloudflareChallengeException
import eu.kanade.tachiyomi.network.HttpException

/** Kaynak tarama ekranindaki sekmeler. */
enum class SourceTab(val labelRes: Int) {
    POPULAR(R.string.sourcebrowse_tab_popular),
    LATEST(R.string.sourcebrowse_tab_latest),
    SEARCH(R.string.sourcebrowse_tab_search),
}

/** Listede gosterilen seri karti; [SManga] gibi degisken nesne tutulmaz. */
data class MangaCard(
    val url: String,
    val title: String,
    val thumbnailUrl: String?,
    val author: String?,
)

/** Tek bir sekmenin bagimsiz sayfalama durumu. */
data class SourcePageState(
    val items: List<MangaCard> = emptyList(),
    val lastLoadedPage: Int = 0,
    /** Siradaki istek; hata sonrasi ayni sayfa yeniden denenir. */
    val nextPage: Int = 1,
    val hasNextPage: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: SourceBrowseError? = null,
)

data class SourceBrowseError(
    val message: String,
    /** Yalnizca gercek Cloudflare challenge hatasinda true. */
    val isCloudflare: Boolean = false,
)

enum class SourceBrowseStatus {
    LOADING,
    READY,
    NOT_FOUND,
    NOT_CATALOGUE,
}

data class SourceBrowseState(
    val sourceName: String = "",
    val status: SourceBrowseStatus = SourceBrowseStatus.LOADING,
    val tabs: List<SourceTab> = listOf(SourceTab.POPULAR, SourceTab.SEARCH),
    val selectedTab: SourceTab = SourceTab.POPULAR,
    val searchDraft: String = "",
    val searchQuery: String = "",
    val popular: SourcePageState = SourcePageState(),
    val latest: SourcePageState = SourcePageState(),
    val search: SourcePageState = SourcePageState(),
) {
    fun page(tab: SourceTab): SourcePageState = when (tab) {
        SourceTab.POPULAR -> popular
        SourceTab.LATEST -> latest
        SourceTab.SEARCH -> search
    }
}

/** Bir sonraki sayfa istegi: kacinci sayfa ve mevcut listeye eklenecek mi. */
data class PageRequest(
    val page: Int,
    val append: Boolean,
)

/**
 * Kaynak tarama durumunun saf (Compose/Android'siz) gecisleri.
 * Sekme degisimi diger sekmelerin listelerine dokunmaz.
 */
object SourceBrowseReducer {

    fun tabsFor(supportsLatest: Boolean): List<SourceTab> =
        if (supportsLatest) {
            listOf(SourceTab.POPULAR, SourceTab.LATEST, SourceTab.SEARCH)
        } else {
            listOf(SourceTab.POPULAR, SourceTab.SEARCH)
        }

    fun selectTab(state: SourceBrowseState, tab: SourceTab): SourceBrowseState =
        if (tab in state.tabs) state.copy(selectedTab = tab) else state

    fun loadStarted(state: SourceBrowseState, tab: SourceTab, append: Boolean): SourceBrowseState =
        state.updatePage(tab) { page ->
            page.copy(
                isLoading = !append,
                isLoadingMore = append,
                error = null,
            )
        }

    fun pageLoaded(
        state: SourceBrowseState,
        tab: SourceTab,
        pageNumber: Int,
        mangas: List<MangaCard>,
        hasNextPage: Boolean,
        append: Boolean,
    ): SourceBrowseState = state.updatePage(tab) { page ->
        val merged = if (append) {
            val seen = page.items.mapTo(mutableSetOf()) { it.url }
            page.items + mangas.filter { seen.add(it.url) }
        } else {
            mangas.distinctBy { it.url }
        }

        page.copy(
            items = merged,
            lastLoadedPage = pageNumber,
            nextPage = pageNumber + 1,
            hasNextPage = hasNextPage,
            isLoading = false,
            isLoadingMore = false,
            error = null,
        )
    }

    fun loadFailed(
        state: SourceBrowseState,
        tab: SourceTab,
        error: SourceBrowseError,
    ): SourceBrowseState = state.updatePage(tab) { page ->
        page.copy(
            isLoading = false,
            isLoadingMore = false,
            error = error,
        )
    }

    /** Yeni sorgu/filtre: yalnizca Arama sekmesi sifirlanir, digerleri korunur. */
    fun searchSubmitted(state: SourceBrowseState, query: String): SourceBrowseState =
        state.copy(
            selectedTab = SourceTab.SEARCH,
            searchDraft = query,
            searchQuery = query,
            search = SourcePageState(),
        )

    /**
     * "Tekrar dene" icin istek. Ilk yukleme basarisizsa sayfa 1 bastan
     * yuklenir; ekleme basarisizsa mevcut liste korunarak sonraki sayfa
     * yeniden denenir.
     */
    fun retryRequest(state: SourceBrowseState, tab: SourceTab): PageRequest {
        val page = state.page(tab)
        val append = page.items.isNotEmpty()
        return PageRequest(
            page = if (append) page.nextPage else 1,
            append = append,
        )
    }

    private fun SourceBrowseState.updatePage(
        tab: SourceTab,
        transform: (SourcePageState) -> SourcePageState,
    ): SourceBrowseState = when (tab) {
        SourceTab.POPULAR -> copy(popular = transform(popular))
        SourceTab.LATEST -> copy(latest = transform(latest))
        SourceTab.SEARCH -> copy(search = transform(search))
    }
}

/**
 * Hata mesajini kullaniciya uygun hale getirir. "Tarayıcıda doğrula"
 * aksiyonu yalnizca [CloudflareChallengeException] (veya onu sarmalayan
 * istisna) icin istenir; düz 403/503 buna dahil degildir.
 */
internal fun Throwable.toSourceBrowseError(): SourceBrowseError {
    val cloudflare = hasCloudflareCause()
    val message = when (this) {
        is HttpException -> "HTTP ${code}"
        else -> this.message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
    }
    return SourceBrowseError(message = message, isCloudflare = cloudflare)
}

private fun Throwable.hasCloudflareCause(): Boolean {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 10) {
        if (current is CloudflareChallengeException) return true
        current = current.cause
        depth += 1
    }
    return false
}
