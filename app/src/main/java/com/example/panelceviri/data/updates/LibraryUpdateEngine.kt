package com.example.panelceviri.data.updates

import com.example.panelceviri.data.local.LibraryMangaDao
import com.example.panelceviri.data.local.SourceChapterDao
import com.example.panelceviri.data.local.entity.SourceChapterEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Guncelleme motorunun ihtiyac duydugu seri ozeti. */
data class LibrarySeriesRef(
    val id: Long,
    val sourceId: String,
    val sourceRuntimeId: Long,
    val mangaUrl: String,
    val relativeUrl: String,
    val title: String,
    val coverUrl: String?,
    val addedAt: Long,
)

/** Kaynaktan gelen yeni bolum. */
data class UpdateChapter(
    val chapterUrl: String,
    val relativeUrl: String,
    val name: String,
    val chapterNumber: Float = -1f,
    val dateUpload: Long = 0,
    val scanlator: String? = null,
    val chapterMemo: String? = null,
)

interface LibraryUpdateStore {
    suspend fun seriesForUpdate(limit: Int): List<LibrarySeriesRef>
    suspend fun markChecked(seriesId: Long, checkedAt: Long)
    suspend fun markUpdated(seriesId: Long, updatedAt: Long)
    suspend fun markFailure(seriesId: Long, checkedAt: Long)
    suspend fun markSourceMissing(seriesId: Long)
    suspend fun markSourceAvailable(seriesId: Long)
    suspend fun sync(seriesId: Long, chapters: List<UpdateChapter>, discoveredAt: Long): Int
}

interface LibraryUpdateGateway {
    fun isSourceAvailable(sourceId: String, sourceRuntimeId: Long): Boolean
    suspend fun fetch(series: LibrarySeriesRef): List<UpdateChapter>
}

interface LibraryUpdateNotifier {
    fun notify(seriesTitle: String, newChapterCount: Int)
}

interface LibraryAutoDownloader {
    suspend fun download(series: LibrarySeriesRef, chapters: List<UpdateChapter>)
}

data class LibrarySeriesUpdateResult(
    val series: LibrarySeriesRef,
    val newChapterCount: Int,
    val failed: Boolean,
    val sourceMissing: Boolean = false,
)

data class LibraryUpdateResult(
    val series: List<LibrarySeriesUpdateResult>,
) {
    val totalNewChapters: Int get() = series.sumOf { it.newChapterCount }
    val failureCount: Int get() = series.count { it.failed }
    val missingSourceCount: Int get() = series.count { it.sourceMissing }
    val checkedCount: Int get() = series.count { !it.failed && !it.sourceMissing }
}

/**
 * Takip edilen serileri kaynak bazinda gruplar. Ayni kaynakta seriler sirali
 * ve aralarinda gecikmeli, farkli kaynaklarda en fazla [maxConcurrentSources]
 * eszamanli calisir.
 */
class LibraryUpdateEngine(
    private val store: LibraryUpdateStore,
    private val gateway: LibraryUpdateGateway,
    private val notifier: LibraryUpdateNotifier,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: suspend () -> Unit = { delay((1_000L..2_000L).random()) },
    private val maxSeries: Int = 100,
    private val maxConcurrentSources: Int = 2,
    private val autoDownloader: LibraryAutoDownloader? = null,
    private val isForeground: () -> Boolean = { false },
) {

    suspend fun run(autoDownloadEnabled: Boolean = false): LibraryUpdateResult = coroutineScope {
        val all = store.seriesForUpdate(maxSeries).take(maxSeries)
        val results = java.util.Collections.synchronizedList(mutableListOf<LibrarySeriesUpdateResult>())

        val missing = all.filterNot { gateway.isSourceAvailable(it.sourceId, it.sourceRuntimeId) }
        missing.forEach { series ->
            store.markSourceMissing(series.id)
            results += LibrarySeriesUpdateResult(series, 0, failed = false, sourceMissing = true)
        }

        val runnable = all.filter { gateway.isSourceAvailable(it.sourceId, it.sourceRuntimeId) }
        val byPackage = runnable.groupBy { it.sourceId }
        val semaphore = Semaphore(maxConcurrentSources.coerceAtLeast(1))

        byPackage.values.map { seriesGroup ->
            async {
                semaphore.withPermit {
                    seriesGroup.forEachIndexed { index, series ->
                        if (index > 0) pause()
                        store.markSourceAvailable(series.id)
                        try {
                            val chapters = gateway.fetch(series)
                            val checkedAt = clock()
                            val newCount = store.sync(series.id, chapters, checkedAt)
                            store.markChecked(series.id, checkedAt)
                            if (newCount > 0) {
                                store.markUpdated(series.id, checkedAt)
                                notifier.notify(series.title, newCount)
                                if (autoDownloadEnabled && autoDownloader != null && isForeground()) {
                                    autoDownloader.download(series, chapters)
                                }
                            }
                            results += LibrarySeriesUpdateResult(series, newCount, failed = false)
                        } catch (cancellation: kotlin.coroutines.cancellation.CancellationException) {
                            throw cancellation
                        } catch (_: Throwable) {
                            store.markFailure(series.id, clock())
                            results += LibrarySeriesUpdateResult(series, 0, failed = true)
                        }
                    }
                }
            }
        }.awaitAll()

        LibraryUpdateResult(results.toList())
    }
}

/** Room tabanli guncelleme deposu. */
class RoomLibraryUpdateStore(
    private val mangaDao: LibraryMangaDao,
    private val chapterDao: SourceChapterDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LibraryUpdateStore {

    override suspend fun seriesForUpdate(limit: Int): List<LibrarySeriesRef> = withContext(ioDispatcher) {
        mangaDao.getForUpdate(limit).map { manga ->
            LibrarySeriesRef(
                id = manga.id,
                sourceId = manga.sourceId,
                sourceRuntimeId = manga.sourceRuntimeId,
                mangaUrl = manga.mangaUrl,
                relativeUrl = manga.relativeUrl,
                title = manga.title,
                coverUrl = manga.coverUrl,
                addedAt = manga.addedAt,
            )
        }
    }

    override suspend fun markChecked(seriesId: Long, checkedAt: Long) = withContext(ioDispatcher) {
        mangaDao.markChecked(seriesId, checkedAt)
    }

    override suspend fun markUpdated(seriesId: Long, updatedAt: Long) = withContext(ioDispatcher) {
        mangaDao.markUpdated(seriesId, updatedAt)
    }

    override suspend fun markFailure(seriesId: Long, checkedAt: Long) = withContext(ioDispatcher) {
        mangaDao.markFailed(seriesId, checkedAt)
    }

    override suspend fun markSourceMissing(seriesId: Long) = withContext(ioDispatcher) {
        mangaDao.setSourceMissingById(seriesId, true)
    }

    override suspend fun markSourceAvailable(seriesId: Long) = withContext(ioDispatcher) {
        mangaDao.setSourceMissingById(seriesId, false)
    }

    override suspend fun sync(
        seriesId: Long,
        chapters: List<UpdateChapter>,
        discoveredAt: Long,
    ): Int = withContext(ioDispatcher) {
        if (chapters.isEmpty()) return@withContext 0
        val existing = chapterDao.getByManga(seriesId).mapTo(mutableSetOf()) { it.chapterUrl }
        val fresh = chapters
            .filter { it.chapterUrl.isNotBlank() && it.chapterUrl !in existing }
            .distinctBy { it.chapterUrl }
            .map { chapter ->
                SourceChapterEntity(
                    mangaId = seriesId,
                    chapterUrl = chapter.chapterUrl,
                    relativeUrl = chapter.relativeUrl,
                    name = chapter.name,
                    chapterNumber = chapter.chapterNumber,
                    dateUpload = chapter.dateUpload,
                    scanlator = chapter.scanlator,
                    read = false,
                    lastPageRead = 0,
                    discoveredAt = discoveredAt,
                    chapterMemo = chapter.chapterMemo,
                )
            }
        if (fresh.isEmpty()) return@withContext 0
        chapterDao.insertAll(fresh)
        fresh.size
    }
}
