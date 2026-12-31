package com.fukivo.app.ui.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.fukivo.app.R
import com.fukivo.app.ui.locale.AppLocaleManager
import dagger.hilt.android.qualifiers.ApplicationContext
import com.fukivo.app.domain.library.TrackedLibraryQuery
import com.fukivo.app.domain.model.LibraryCategory
import com.fukivo.app.domain.model.LibraryMangaCard
import com.fukivo.app.domain.model.LibrarySort
import com.fukivo.app.domain.repository.TrackedLibraryRepository
import com.fukivo.app.extension.ExtensionManager
import com.fukivo.app.extension.HostExtension
import com.fukivo.app.ui.sourcebrowse.SourceImageLoaderProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Headers

data class SourceImageAssets(
    val imageLoader: ImageLoader,
    val headers: Headers,
)

data class TrackedLibraryUiState(
    val isLoaded: Boolean = false,
    val categories: List<LibraryCategory> = emptyList(),
    val cards: List<LibraryMangaCard> = emptyList(),
    val visibleCards: List<LibraryMangaCard> = emptyList(),
    val selectedCategoryId: Long? = null,
    val query: String = "",
    val sort: LibrarySort = LibrarySort.LAST_UPDATED,
    val selectedMangaIds: Set<Long> = emptySet(),
    val notice: String? = null,
    val totalUnread: Int = 0,
) {
    val isSelectionMode: Boolean get() = selectedMangaIds.isNotEmpty()
}

@HiltViewModel
class TrackedLibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: TrackedLibraryRepository,
    private val extensionManager: ExtensionManager,
    private val imageLoaderProvider: SourceImageLoaderProvider,
) : ViewModel() {

    private fun str(id: Int): String =
        AppLocaleManager.localizedContext(context).getString(id)

    private val selectedCategoryId = MutableStateFlow<Long?>(null)
    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(LibrarySort.LAST_UPDATED)
    private val selectedMangaIds = MutableStateFlow<Set<Long>>(emptySet())
    private val notice = MutableStateFlow<String?>(null)
    private val imageAssets = MutableStateFlow<Map<Long, SourceImageAssets>>(emptyMap())

    /** Kütüphane üst sekmesi (0=Takip edilenler, 1=İndirilenler); VM'de yaşar. */
    private val _selectedTabIndex = MutableStateFlow(0)
    val selectedTabIndex: StateFlow<Int> = _selectedTabIndex.asStateFlow()

    fun selectTab(index: Int) {
        _selectedTabIndex.value = index.coerceIn(0, 1)
    }

    private val base = combine(
        repository.observeCategories(),
        repository.observeCards(),
        selectedCategoryId,
        query,
        sort,
        selectedMangaIds,
        notice,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val categories = values[0] as List<LibraryCategory>
        val cards = values[1] as List<LibraryMangaCard>
        val category = values[2] as Long?
        val search = values[3] as String
        val order = values[4] as LibrarySort
        val selection = values[5] as Set<Long>
        val currentNotice = values[6] as String?

        val validCategory = category?.takeIf { id -> categories.any { it.id == id } }
        val visible = TrackedLibraryQuery.apply(cards, validCategory, search, order)
        TrackedLibraryUiState(
            isLoaded = true,
            categories = categories,
            cards = cards,
            visibleCards = visible,
            selectedCategoryId = validCategory,
            query = search,
            sort = order,
            selectedMangaIds = selection.filterTo(linkedSetOf()) { id -> cards.any { it.manga.id == id } },
            notice = currentNotice,
            totalUnread = cards.sumOf { it.unreadCount },
        )
    }

    val uiState: StateFlow<TrackedLibraryUiState> = base.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TrackedLibraryUiState(),
    )

    init {
        viewModelScope.launch { runCatching { repository.ensureDefaultCategory() } }
        viewModelScope.launch {
            extensionManager.extensions.collect { extensions -> rebuildImageAssets(extensions) }
        }
    }

    fun imageAssets(sourceRuntimeId: Long): SourceImageAssets? = imageAssets.value[sourceRuntimeId]

    fun selectCategory(categoryId: Long?) {
        selectedCategoryId.value = categoryId
        selectedMangaIds.value = emptySet()
    }

    fun setQuery(value: String) {
        query.value = value
    }

    fun setSort(value: LibrarySort) {
        sort.value = value
    }

    fun toggleSelection(mangaId: Long) {
        selectedMangaIds.update { current ->
            if (mangaId in current) current - mangaId else current + mangaId
        }
    }

    fun clearSelection() {
        selectedMangaIds.value = emptySet()
    }

    fun createCategory(name: String) {
        perform { repository.createCategory(name) }
    }

    fun renameCategory(id: Long, name: String) {
        perform { repository.renameCategory(id, name) }
    }

    fun deleteCategory(id: Long) {
        perform { repository.deleteCategory(id) }
    }

    fun assignCategories(categoryIds: Set<Long>) {
        val mangaIds = selectedMangaIds.value
        if (mangaIds.isEmpty()) return
        perform {
            mangaIds.forEach { mangaId -> repository.setCategories(mangaId, categoryIds) }
            selectedMangaIds.value = emptySet()
        }
    }

    fun markSelectedRead(read: Boolean) {
        val mangaIds = selectedMangaIds.value
        if (mangaIds.isEmpty()) return
        perform {
            mangaIds.forEach { mangaId -> repository.setReadForManga(mangaId, read) }
            selectedMangaIds.value = emptySet()
        }
    }

    fun removeSelected() {
        val mangaIds = selectedMangaIds.value
        if (mangaIds.isEmpty()) return
        perform {
            mangaIds.forEach { mangaId -> repository.removeManga(mangaId) }
            selectedMangaIds.value = emptySet()
        }
    }

    fun clearNotice() {
        notice.value = null
    }

    private fun perform(action: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { action() }
                .onFailure { error -> notice.value = error.message ?: str(R.string.tracked_vm_operation_failed) }
        }
    }

    private fun rebuildImageAssets(extensions: List<HostExtension>) {
        val next = buildMap {
            extensions.filter { it.isLoaded }.forEach { extension ->
                extension.sources.forEach { source ->
                    val assets = runCatching {
                        SourceImageAssets(
                            imageLoader = imageLoaderProvider.imageLoader(source),
                            headers = (source as? HttpSource)?.headers ?: Headers.Builder().build(),
                        )
                    }.getOrNull()
                    if (assets != null) put(source.id, assets)
                }
            }
        }
        imageAssets.value = next
    }
}

/** Kaynak simgesi olmadan da calisan guvenli karsilastirma. */
fun Source.matchesRuntimeId(id: Long): Boolean = this.id == id
