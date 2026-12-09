package com.example.panelceviri.domain.library

import com.example.panelceviri.domain.model.LibraryMangaCard
import com.example.panelceviri.domain.model.LibrarySort
import java.util.Locale

/** Kutuphane kartlari icin saf arama/filtre/siralama kurallari. */
object TrackedLibraryQuery {

    fun filterByCategory(cards: List<LibraryMangaCard>, categoryId: Long?): List<LibraryMangaCard> =
        if (categoryId == null) cards else cards.filter { categoryId in it.categoryIds }

    fun search(cards: List<LibraryMangaCard>, query: String): List<LibraryMangaCard> {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) return cards
        return cards.filter { it.manga.title.lowercase(Locale.ROOT).contains(needle) }
    }

    fun sort(cards: List<LibraryMangaCard>, sort: LibrarySort): List<LibraryMangaCard> = when (sort) {
        LibrarySort.ALPHABETICAL -> cards.sortedWith(
            compareBy<LibraryMangaCard> { it.manga.title.lowercase(Locale.ROOT) }
                .thenBy { it.manga.title },
        )

        LibrarySort.LAST_READ -> cards.sortedWith(
            compareByDescending<LibraryMangaCard> { it.lastReadAt ?: Long.MIN_VALUE }
                .thenBy { it.manga.title.lowercase(Locale.ROOT) },
        )

        LibrarySort.LAST_UPDATED -> cards.sortedWith(
            compareByDescending<LibraryMangaCard> { it.manga.lastUpdatedAt }
                .thenBy { it.manga.title.lowercase(Locale.ROOT) },
        )

        LibrarySort.UNREAD_COUNT -> cards.sortedWith(
            compareByDescending<LibraryMangaCard> { it.unreadCount }
                .thenBy { it.manga.title.lowercase(Locale.ROOT) },
        )
    }

    fun apply(
        cards: List<LibraryMangaCard>,
        categoryId: Long?,
        query: String,
        sort: LibrarySort,
    ): List<LibraryMangaCard> = sort(search(filterByCategory(cards, categoryId), query), sort)
}

/** Gorunen listede en ustteki secili bolum dahil ondan oncekileri dondurur. */
fun chapterUrlsAboveSelection(visibleUrls: List<String>, selectedUrls: Set<String>): Set<String> {
    if (visibleUrls.isEmpty() || selectedUrls.isEmpty()) return emptySet()
    val topIndex = visibleUrls.indexOfFirst { it in selectedUrls }
    if (topIndex < 0) return emptySet()
    return visibleUrls.take(topIndex + 1).toSet()
}
