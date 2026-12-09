package com.example.panelceviri.data.updates

import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryUpdateEngineTest {

    private class FakeStore(
        var series: List<LibrarySeriesRef>,
    ) : LibraryUpdateStore {
        val checked = Collections.synchronizedList(mutableListOf<Long>())
        val updated = Collections.synchronizedList(mutableListOf<Long>())
        val failures = Collections.synchronizedList(mutableListOf<Long>())
        val missing = Collections.synchronizedSet(mutableSetOf<Long>())
        val available = Collections.synchronizedSet(mutableSetOf<Long>())
        var syncNewCount: (Long, List<UpdateChapter>) -> Int = { _, chapters -> chapters.size }
        var lastLimit: Int = -1

        override suspend fun seriesForUpdate(limit: Int): List<LibrarySeriesRef> {
            lastLimit = limit
            return series
        }
        override suspend fun markChecked(seriesId: Long, checkedAt: Long) { checked.add(seriesId) }
        override suspend fun markUpdated(seriesId: Long, updatedAt: Long) { updated.add(seriesId) }
        override suspend fun markFailure(seriesId: Long, checkedAt: Long) { failures.add(seriesId) }
        override suspend fun markSourceMissing(seriesId: Long) { missing.add(seriesId) }
        override suspend fun markSourceAvailable(seriesId: Long) { available.add(seriesId) }
        override suspend fun sync(seriesId: Long, chapters: List<UpdateChapter>, discoveredAt: Long): Int =
            syncNewCount(seriesId, chapters)
    }

    private class FakeGateway(
        var availableSources: Set<String> = emptySet(),
        var failFor: Set<Long> = emptySet(),
        var chaptersFor: (LibrarySeriesRef) -> List<UpdateChapter> = { series ->
            listOf(UpdateChapter(chapterUrl = "https://x.test/ch/${series.id}", relativeUrl = "/ch/${series.id}", name = "Bölüm"))
        },
    ) : LibraryUpdateGateway {
        val fetched = Collections.synchronizedList(mutableListOf<Long>())
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        var fetchDelayMillis: Long = 0L

        override fun isSourceAvailable(sourceId: String, sourceRuntimeId: Long): Boolean =
            sourceId in availableSources

        override suspend fun fetch(series: LibrarySeriesRef): List<UpdateChapter> {
            fetched.add(series.id)
            val nowActive = active.incrementAndGet()
            maxActive.updateAndGet { prev -> maxOf(prev, nowActive) }
            try {
                if (fetchDelayMillis > 0) delay(fetchDelayMillis)
                if (series.id in failFor) throw IllegalStateException("kaynak hatasi")
                return chaptersFor(series)
            } finally {
                active.decrementAndGet()
            }
        }
    }

    private class FakeNotifier : LibraryUpdateNotifier {
        val calls = Collections.synchronizedList(mutableListOf<Pair<String, Int>>())
        override fun notify(seriesTitle: String, newChapterCount: Int) {
            calls.add(seriesTitle to newChapterCount)
        }
    }

    private class FakeDownloader : LibraryAutoDownloader {
        val calls = Collections.synchronizedList(mutableListOf<Long>())
        override suspend fun download(series: LibrarySeriesRef, chapters: List<UpdateChapter>) {
            calls.add(series.id)
        }
    }

    private fun series(id: Long, sourceId: String = "pkg.a") = LibrarySeriesRef(
        id = id,
        sourceId = sourceId,
        sourceRuntimeId = 1L,
        mangaUrl = "https://x.test/manga/$id",
        relativeUrl = "/manga/$id",
        title = "Seri $id",
        coverUrl = null,
        addedAt = 0L,
    )

    private fun engine(
        store: FakeStore,
        gateway: FakeGateway,
        notifier: FakeNotifier = FakeNotifier(),
        pauseCount: AtomicInteger? = null,
        downloader: FakeDownloader? = null,
        foreground: () -> Boolean = { false },
    ) = LibraryUpdateEngine(
        store = store,
        gateway = gateway,
        notifier = notifier,
        clock = { 9_999L },
        pause = { pauseCount?.incrementAndGet() },
        autoDownloader = downloader,
        isForeground = foreground,
    )

    @Test
    fun `ayni kaynaktaki seriler arasinda bir kez gecikme olur ilk seriden once olmaz`() = runBlocking {
        val store = FakeStore(listOf(series(1), series(2), series(3)))
        val gateway = FakeGateway(availableSources = setOf("pkg.a"))
        val pauses = AtomicInteger(0)
        engine(store, gateway, pauseCount = pauses).run()
        assertEquals(2, pauses.get())
        assertEquals(setOf(1L, 2L, 3L), gateway.fetched.toSet())
    }

    @Test
    fun `farkli kaynaklar arasinda gecikme olmaz ve eszamanlilik ikiyi asmaz`() = runBlocking {
        val store = FakeStore(
            listOf(
                series(1, "pkg.a"), series(2, "pkg.b"), series(3, "pkg.c"),
                series(4, "pkg.a"), series(5, "pkg.b"), series(6, "pkg.c"),
            ),
        )
        val gateway = FakeGateway(availableSources = setOf("pkg.a", "pkg.b", "pkg.c")).apply {
            fetchDelayMillis = 60L
        }
        val pauses = AtomicInteger(0)
        withContext(Dispatchers.Default) {
            engine(store, gateway, pauseCount = pauses).run()
        }
        // Her kaynak grubunda ikinci seri oncesi birer gecikme: 3 grup x 1 = 3
        assertEquals(3, pauses.get())
        assertTrue("maks eszamanlilik 2 olmali, gercek: ${gateway.maxActive.get()}", gateway.maxActive.get() <= 2)
        assertEquals(6, gateway.fetched.size)
    }

    @Test
    fun `tek calistirmada en fazla yuz seri denetlenir`() = runBlocking {
        val many = (1L..150L).map { series(it) }
        val store = FakeStore(many)
        val gateway = FakeGateway(availableSources = setOf("pkg.a"))
        engine(store, gateway).run()
        assertEquals(100, store.lastLimit)
        assertEquals(100, gateway.fetched.size)
    }

    @Test
    fun `basarisiz seri hata sayacini artirir ve bildirim gondermez`() = runBlocking {
        val store = FakeStore(listOf(series(1), series(2)))
        val gateway = FakeGateway(availableSources = setOf("pkg.a"), failFor = setOf(2L))
        val notifier = FakeNotifier()
        val result = engine(store, gateway, notifier).run()
        assertEquals(listOf(2L), store.failures.toList())
        assertEquals(1, result.failureCount)
        assertEquals(1, notifier.calls.size) // yalnizca basarili seri 1
        assertEquals("Seri 1", notifier.calls[0].first)
    }

    @Test
    fun `kaynagi olmayan seri atlanir sourceMissing isaretlenir fetch cagrilmaz`() = runBlocking {
        val store = FakeStore(listOf(series(1, "pkg.yok"), series(2, "pkg.a")))
        val gateway = FakeGateway(availableSources = setOf("pkg.a"))
        val result = engine(store, gateway).run()
        assertEquals(setOf(1L), store.missing.toSet())
        assertEquals(listOf(2L), gateway.fetched.toList())
        assertEquals(1, result.missingSourceCount)
        assertTrue(!store.failures.contains(1L))
    }

    @Test
    fun `yeni bolum bulunursa checked updated ve bildirim calisir yoksa calismaz`() = runBlocking {
        val store = FakeStore(listOf(series(1), series(2)))
        store.syncNewCount = { id, _ -> if (id == 1L) 2 else 0 }
        val gateway = FakeGateway(availableSources = setOf("pkg.a"))
        val notifier = FakeNotifier()
        val result = engine(store, gateway, notifier).run()
        assertEquals(setOf(1L, 2L), store.checked.toSet())
        assertEquals(listOf(1L), store.updated.toList())
        assertEquals(listOf("Seri 1" to 2), notifier.calls.toList())
        assertEquals(2, result.totalNewChapters)
    }

    @Test
    fun `otomatik indirme kapaliysa veya uygulama on planda degilse baslamaz`() = runBlocking {
        // Kapali
        run {
            val store = FakeStore(listOf(series(1)))
            val gateway = FakeGateway(availableSources = setOf("pkg.a"))
            val downloader = FakeDownloader()
            engine(store, gateway, downloader = downloader, foreground = { true }).run(autoDownloadEnabled = false)
            assertTrue(downloader.calls.isEmpty())
        }
        // Acik ama arka plan
        run {
            val store = FakeStore(listOf(series(1)))
            val gateway = FakeGateway(availableSources = setOf("pkg.a"))
            val downloader = FakeDownloader()
            engine(store, gateway, downloader = downloader, foreground = { false }).run(autoDownloadEnabled = true)
            assertTrue(downloader.calls.isEmpty())
        }
        // Acik ve on plan
        run {
            val store = FakeStore(listOf(series(1)))
            val gateway = FakeGateway(availableSources = setOf("pkg.a"))
            val downloader = FakeDownloader()
            engine(store, gateway, downloader = downloader, foreground = { true }).run(autoDownloadEnabled = true)
            assertEquals(listOf(1L), downloader.calls.toList())
        }
    }
}
