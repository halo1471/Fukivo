package com.example.panelceviri.ui.sourcebrowse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.extension.HostExtension
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Headers

/**
 * Kaynak tarama ekrani: kaynagi kimliginden bulur, sekme basina bagimsiz
 * sayfalama tutar ve filtreleri kaynagin kendi [FilterList] nesnelerine yazar.
 */
@HiltViewModel
class SourceBrowseViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val manager: ExtensionManager,
    private val imageLoaderProvider: SourceImageLoaderProvider,
) : ViewModel() {

    private val sourceId: Long = savedStateHandle.get<Long>("sourceId") ?: 0L

    private val _state = MutableStateFlow(SourceBrowseState())
    val state: StateFlow<SourceBrowseState> = _state.asStateFlow()

    private val _source = MutableStateFlow<Source?>(null)
    val source: StateFlow<Source?> = _source.asStateFlow()

    private val _imageLoader = MutableStateFlow<ImageLoader?>(null)
    val imageLoader: StateFlow<ImageLoader?> = _imageLoader.asStateFlow()

    private val _coverHeaders = MutableStateFlow(Headers.Builder().build())
    val coverHeaders: StateFlow<Headers> = _coverHeaders.asStateFlow()

    private var catalogue: CatalogueSource? = null
    private var currentFilters: FilterList = FilterList()

    private var resolveJob: Job? = null
    private val tabJobs = mutableMapOf<SourceTab, Job>()
    private val generations = mutableMapOf<SourceTab, Int>()

    init {
        resolveSource()
    }

    // ---------------------------------------------------------------------
    // Kaynak cozumleme
    // ---------------------------------------------------------------------

    private fun resolveSource() {
        resolveJob?.cancel()
        _state.update { it.copy(status = SourceBrowseStatus.LOADING) }
        resolveJob = viewModelScope.launch {
            try {
                // Devam eden bir tarama varsa bitmesini bekle.
                manager.loading.first { !it }
                val known = manager.extensions.value.any { extension ->
                    extension.sources.any { it.id == sourceId }
                }
                if (!known) manager.loadNow()
                resolveFrom(manager.extensions.value)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                _state.update { it.copy(status = SourceBrowseStatus.NOT_FOUND) }
            }
        }
    }

    private suspend fun resolveFrom(extensions: List<HostExtension>) {
        val found = extensions
            .asSequence()
            .flatMap { it.sources.asSequence() }
            .firstOrNull { it.id == sourceId }

        if (found == null) {
            _state.update { it.copy(status = SourceBrowseStatus.NOT_FOUND) }
            return
        }

        // Kaynak taramayi desteklemiyorsa cokmeden bilgi gosterilir.
        if (found !is CatalogueSource) {
            _state.update { it.copy(status = SourceBrowseStatus.NOT_CATALOGUE) }
            return
        }

        catalogue = found
        _source.value = found
        currentFilters = runCatching { found.getFilterList() }.getOrDefault(FilterList())

        val tabs = SourceBrowseReducer.tabsFor(found.supportsLatest)
        val selected = tabs.first()
        _state.update {
            it.copy(
                status = SourceBrowseStatus.READY,
                sourceName = found.name,
                tabs = tabs,
                selectedTab = selected,
            )
        }

        runCatching { prepareImageAssets(found) }
        loadPage(selected, pageNumber = 1, append = false)
    }

    private suspend fun prepareImageAssets(source: Source) = withContext(Dispatchers.IO) {
        _coverHeaders.value = (source as? HttpSource)?.headers ?: Headers.Builder().build()
        _imageLoader.value = imageLoaderProvider.imageLoader(source)
    }

    // ---------------------------------------------------------------------
    // Sekmeler ve sayfalama
    // ---------------------------------------------------------------------

    fun selectTab(tab: SourceTab) {
        val newState = SourceBrowseReducer.selectTab(_state.value, tab)
        if (newState.selectedTab != tab) return
        _state.value = newState

        // Arama sekmesi kullanici "Ara" diyene kadar bos kalir.
        if (tab == SourceTab.SEARCH) return
        val page = newState.page(tab)
        if (page.items.isEmpty() && !page.isLoading && page.error == null) {
            loadPage(tab, pageNumber = 1, append = false)
        }
    }

    fun loadMore() {
        val state = _state.value
        val tab = state.selectedTab
        val page = state.page(tab)
        if (page.hasNextPage && !page.isLoading && !page.isLoadingMore && page.error == null) {
            loadPage(tab, pageNumber = page.nextPage, append = true)
        }
    }

    fun retry() {
        val tab = _state.value.selectedTab
        val request = SourceBrowseReducer.retryRequest(_state.value, tab)
        loadPage(tab, request.page, request.append)
    }

    /** "Yenile": kaynak bulunamadiysa yeniden tarar, aksi halde sekmeyi tekrar dener. */
    fun refresh() {
        if (catalogue != null) {
            retry()
        } else {
            resolveSource()
        }
    }

    private fun loadPage(tab: SourceTab, pageNumber: Int, append: Boolean) {
        val source = catalogue ?: return
        val current = _state.value.page(tab)
        if (current.isLoading || current.isLoadingMore) return
        if (append && !current.hasNextPage) return

        // Eski istegin gec donen yaniti yeni durumu ezmesin.
        val generation = (generations[tab] ?: 0) + 1
        generations[tab] = generation
        tabJobs[tab]?.cancel()

        _state.update { SourceBrowseReducer.loadStarted(it, tab, append) }

        val query = _state.value.searchQuery
        val filters = currentFilters

        tabJobs[tab] = viewModelScope.launch {
            // Agir is (ag + donusum) IO uzerinde; durum guncellemesi Main'de
            // yapilir. Boylece generation kontrolu ile guncelleme ayni is
            // parcaciginda calisir ve eski yanit yeni durumu ezemez.
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val mangasPage = when (tab) {
                        SourceTab.POPULAR -> source.getPopularManga(pageNumber)
                        SourceTab.LATEST -> source.getLatestUpdates(pageNumber)
                        SourceTab.SEARCH -> source.getSearchManga(pageNumber, query, filters)
                    }
                    val baseUrl = (source as? HttpSource)?.baseUrl.orEmpty()
                    PageOutcome.Success(
                        cards = mangasPage.mangas.map { it.toCard(baseUrl) },
                        hasNextPage = mangasPage.hasNextPage,
                    )
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    PageOutcome.Failure(throwable.toSourceBrowseError())
                }
            }

            if (generations[tab] != generation) return@launch

            _state.update { currentState ->
                when (outcome) {
                    is PageOutcome.Success -> SourceBrowseReducer.pageLoaded(
                        state = currentState,
                        tab = tab,
                        pageNumber = pageNumber,
                        mangas = outcome.cards,
                        hasNextPage = outcome.hasNextPage,
                        append = append,
                    )

                    is PageOutcome.Failure -> SourceBrowseReducer.loadFailed(
                        state = currentState,
                        tab = tab,
                        error = outcome.error,
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Arama ve filtreler
    // ---------------------------------------------------------------------

    fun onSearchDraftChanged(value: String) {
        _state.update { it.copy(searchDraft = value) }
    }

    fun submitSearch() {
        submitSearch(_state.value.searchDraft)
    }

    private fun submitSearch(query: String) {
        if (catalogue == null) return
        _state.update { SourceBrowseReducer.searchSubmitted(it, query) }
        loadPage(SourceTab.SEARCH, pageNumber = 1, append = false)
    }

    fun currentFilters(): FilterList = currentFilters

    /**
     * "Uygula": UI modelindeki degerleri kaynagin filtre nesnelerine yazar,
     * Arama sekmesine gecer ve aramayi calistirir. Baska sekmedeyken de
     * ayni davranis gecerlidir.
     */
    fun applyFilters(items: List<FilterUiItem>) {
        if (catalogue == null) return
        FilterUiMapper.applyTo(items, currentFilters)
        submitSearch(_state.value.searchDraft)
    }

    /** "Sıfırla": kaynagin varsayilan filtre listesine doner ve arar. */
    fun resetFilters() {
        val source = catalogue ?: return
        currentFilters = runCatching { source.getFilterList() }.getOrDefault(FilterList())
        submitSearch(_state.value.searchDraft)
    }

    // ---------------------------------------------------------------------
    // Cloudflare
    // ---------------------------------------------------------------------

    /** Manuel dogrulama icin kaynagin kok adresi; HttpSource degilse null. */
    fun manualVerificationUrl(): String? =
        (catalogue as? HttpSource)?.baseUrl?.takeIf { it.isNotBlank() }
}

/** Tek bir sayfa isteginin sonucu; ag cagrisi ile durum guncellemesini ayirir. */
private sealed interface PageOutcome {
    data class Success(val cards: List<MangaCard>, val hasNextPage: Boolean) : PageOutcome

    data class Failure(val error: SourceBrowseError) : PageOutcome
}

private fun SManga.toCard(baseUrl: String): MangaCard = MangaCard(
    url = url,
    title = title.takeIf { it.isNotBlank() } ?: url,
    thumbnailUrl = thumbnail_url
        ?.takeIf { it.isNotBlank() }
        ?.let { resolveUrl(baseUrl, it) },
    author = author?.takeIf { it.isNotBlank() },
)

private fun resolveUrl(baseUrl: String, value: String): String =
    if (value.startsWith("http://") || value.startsWith("https://")) {
        value
    } else {
        baseUrl.trimEnd('/') + "/" + value.trimStart('/')
    }
