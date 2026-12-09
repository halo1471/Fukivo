package com.example.panelceviri.domain.library

import com.example.panelceviri.domain.model.LibraryMangaCard
import com.example.panelceviri.domain.model.LibrarySort
import com.example.panelceviri.domain.model.TrackedManga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackedLibraryQueryTest {

    private fun card(
        id: Long,
        title: String,
        unread: Int = 0,
        lastReadAt: Long? = null,
        lastUpdatedAt: Long = 0,
        categories: Set<Long> = emptySet(),
    ) = LibraryMangaCard(
        manga = TrackedManga(
            id = id,
            sourceId = "pkg.test",
            sourceRuntimeId = 1L,
            mangaUrl = "https://x.test/manga/$id",
            relativeUrl = "/manga/$id",
            title = title,
            lastUpdatedAt = lastUpdatedAt,
        ),
        categoryIds = categories,
        unreadCount = unread,
        lastReadAt = lastReadAt,
    )

    private val cards = listOf(
        card(id = 1, title = "Solo Leveling", unread = 3, lastReadAt = 100L, lastUpdatedAt = 500L, categories = setOf(10L)),
        card(id = 2, title = "tower of god", unread = 10, lastReadAt = 900L, lastUpdatedAt = 300L, categories = setOf(10L, 20L)),
        card(id = 3, title = "Omniscient Reader", unread = 0, lastReadAt = null, lastUpdatedAt = 800L, categories = setOf(20L)),
    )

    @Test
    fun `search kucuk buyuk harf duyarsiz ve bos sorguda tumunu dondurur`() {
        assertEquals(3, TrackedLibraryQuery.search(cards, "").size)
        assertEquals(3, TrackedLibraryQuery.search(cards, "   ").size)
        assertEquals(listOf(1L), TrackedLibraryQuery.search(cards, "SOLO").map { it.manga.id })
        assertEquals(listOf(2L), TrackedLibraryQuery.search(cards, "tower").map { it.manga.id })
        assertTrue(TrackedLibraryQuery.search(cards, "yok").isEmpty())
    }

    @Test
    fun `category filter yalnizca o kategoridekileri birakir null tumunu verir`() {
        assertEquals(listOf(1L, 2L), TrackedLibraryQuery.filterByCategory(cards, 10L).map { it.manga.id })
        assertEquals(listOf(2L, 3L), TrackedLibraryQuery.filterByCategory(cards, 20L).map { it.manga.id })
        assertEquals(3, TrackedLibraryQuery.filterByCategory(cards, null).size)
        assertTrue(TrackedLibraryQuery.filterByCategory(cards, 99L).isEmpty())
    }

    @Test
    fun `dort siralama modu da dogru siralar`() {
        assertEquals(
            listOf(3L, 1L, 2L),
            TrackedLibraryQuery.sort(cards, LibrarySort.ALPHABETICAL).map { it.manga.id },
        )
        assertEquals(
            listOf(2L, 1L, 3L),
            TrackedLibraryQuery.sort(cards, LibrarySort.LAST_READ).map { it.manga.id },
        )
        assertEquals(
            listOf(3L, 1L, 2L),
            TrackedLibraryQuery.sort(cards, LibrarySort.LAST_UPDATED).map { it.manga.id },
        )
        assertEquals(
            listOf(2L, 1L, 3L),
            TrackedLibraryQuery.sort(cards, LibrarySort.UNREAD_COUNT).map { it.manga.id },
        )
    }

    @Test
    fun `apply once filtre sonra arama sonra siralama yapar`() {
        val result = TrackedLibraryQuery.apply(cards, 10L, "o", LibrarySort.UNREAD_COUNT)
        assertEquals(listOf(2L, 1L), result.map { it.manga.id })
    }

    @Test
    fun `unread toplami kartlardaki rozetlerin toplamidir`() {
        assertEquals(13, cards.sumOf { it.unreadCount })
    }

    @Test
    fun `chapterUrlsAboveSelection en ustteki seciliden baslar onu da icerir`() {
        val visible = listOf("a", "b", "c", "d")
        assertEquals(setOf("a", "b", "c"), chapterUrlsAboveSelection(visible, setOf("c")))
        assertEquals(setOf("a"), chapterUrlsAboveSelection(visible, setOf("a")))
        assertEquals(setOf("a", "b"), chapterUrlsAboveSelection(visible, setOf("b", "d")))
        assertTrue(chapterUrlsAboveSelection(visible, emptySet()).isEmpty())
        assertTrue(chapterUrlsAboveSelection(visible, setOf("x")).isEmpty())
        assertTrue(chapterUrlsAboveSelection(emptyList(), setOf("a")).isEmpty())
    }
}
