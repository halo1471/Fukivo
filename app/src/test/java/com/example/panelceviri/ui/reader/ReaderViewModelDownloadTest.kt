package com.example.panelceviri.ui.reader

import android.content.Context
import androidx.room.Room
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.download.ChapterDownloadManager
import com.example.panelceviri.data.download.DownloadCoordinator
import com.example.panelceviri.data.download.DownloadSourceResolver
import com.example.panelceviri.data.download.ForegroundTracker
import com.example.panelceviri.data.download.ImageFetcher
import com.example.panelceviri.data.download.WifiAvailability
import com.example.panelceviri.domain.download.DownloadPhase
import com.example.panelceviri.data.files.ChapterCacheKey
import com.example.panelceviri.data.files.ChapterSaver
import com.example.panelceviri.data.files.ChapterStaging
import com.example.panelceviri.data.files.Hashing
import com.example.panelceviri.data.files.ImageFormat
import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.settings.DownloadSettingsStore
import com.example.panelceviri.data.translation.TranslationGlossaryStore
import com.example.panelceviri.data.translation.TranslationProfileStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.domain.model.Folder
import com.example.panelceviri.domain.model.ReadingHistory
import com.example.panelceviri.domain.reader.InMemoryReadingProgressStore
import com.example.panelceviri.domain.reader.ReaderSeriesKey
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderSettingsOverride
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.reader.ReaderThemeMode
import com.example.panelceviri.domain.reader.StreamProgress
import com.example.panelceviri.domain.reader.StreamProgressStore
import com.example.panelceviri.domain.repository.LibraryRepository
import com.example.panelceviri.domain.repository.ReaderRepository
import com.example.panelceviri.domain.repository.ReadingHistoryRepository
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReaderViewModelDownloadTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `Bu bolumu indir full cached pages kopyalar eksik yok chapter page sha atomic`() = runBlocking {
        val cacheRoot = temporaryFolder.newFolder("stream-cache")
        val cache = StreamPageCache(cacheRoot)
        val cacheKey = ChapterCacheKey("pkg.test", "https://x.test/chapter/1")
        val pageBytes = listOf(
            PNG_BYTES + ByteArray(8) { 1 },
            PNG_BYTES + ByteArray(8) { 2 },
        )
        pageBytes.forEachIndexed { index, bytes ->
            cache.store(cacheKey, index, bytes, ImageFormat.PNG)
        }
        val cachedPagePaths = pageBytes.indices.map { cache.findCachedPage(cacheKey, it)!!.absolutePath }
        val cachedOriginalBytes = cachedPagePaths.map { File(it).readBytes() }

        val source = CountingSource()
        val request = StreamChapterRequest(
            sourceId = cacheKey.sourceId,
            sourceRuntimeId = 1L,
            source = source,
            manga = SManga.create().apply { url = "/manga"; title = "Seri Adı" },
            originalChapter = SChapter.create().apply { url = "/chapter"; name = "Bölüm 1" },
            chapterUrl = cacheKey.chapterUrl,
            mangaUrl = "https://x.test/manga",
            mangaTitle = "Seri Adı",
            chapterName = "Bölüm 1",
        )
        val progressStore = FakeStreamProgressStore(
            listOf(
                StreamProgress(
                    sourceId = cacheKey.sourceId,
                    chapterUrl = cacheKey.chapterUrl,
                    mangaUrl = request.mangaUrl,
                    lastPageIndex = 1,
                    pageCount = 2,
                    completed = true,
                    updatedAt = 1L,
                ),
            ),
        )

        var insertedChapter: ChapterEntity? = null
        var insertedPages: List<PageEntity> = emptyList()
        val chapterDao = proxy<ChapterDao> { methodName, args ->
            when (methodName) {
                "insert" -> {
                    insertedChapter = args?.get(0) as ChapterEntity
                    1L
                }
                "insertAll" -> {
                    @Suppress("UNCHECKED_CAST")
                    insertedPages = (args?.get(0) as List<PageEntity>).toList()
                    listOf(1L, 2L)
                }
                else -> defaultValue
            }
        }
        val pageDao = proxy<PageDao> { methodName, args ->
            if (methodName == "insertAll") {
                @Suppress("UNCHECKED_CAST")
                insertedPages = (args?.get(0) as List<PageEntity>).toList()
                insertedPages.map { it.id }
            } else {
                defaultValue
            }
        }
        val repository = proxy<LibraryRepository> { methodName, _ ->
            when (methodName) {
                "observeDownloadedChapters" -> flowOf(emptyList<com.example.panelceviri.domain.model.Chapter>())
                "observeAllFolders" -> flowOf(emptyList<Folder>())
                "getFolderPathNames" -> listOf("Seri Adı")
                else -> defaultValue
            }
        }
        val readerRepository = proxy<ReaderRepository> { _, _ -> defaultValue }
        val historyRepository = object : ReadingHistoryRepository {
            override fun observeAll(): Flow<List<ReadingHistory>> = flowOf(emptyList())
            override suspend fun getAllOnce(): List<ReadingHistory> = emptyList()
            override suspend fun record(entry: ReadingHistory) = Unit
            override suspend fun delete(id: Long) = Unit
            override suspend fun clear() = Unit
        }
        val libraryRoot = temporaryFolder.newFolder("library")
        val staging = ChapterStaging(temporaryFolder.newFolder("staging"))
        val saver = ChapterSaver(
            chapterDao = chapterDao,
            pageDao = pageDao,
            fileStore = LibraryFileStore(libraryRoot),
            staging = staging,
        )
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val queueDb = Room.inMemoryDatabaseBuilder(appContext, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queueDb.folderDao().insert(
            FolderEntity(id = 1L, parentId = null, name = "Seri Adı", createdAt = 0L),
        )
        ForegroundTracker.activityStarted()
        val coordinator = DownloadCoordinator(
            database = queueDb,
            queueDao = queueDb.downloadQueueDao(),
            libraryRepository = repository,
            fetcher = ImageFetcher(OkHttpClient(), { null }),
            staging = staging,
            saver = saver,
            sourceResolver = DownloadSourceResolver { _, _ -> null },
            streamPageCache = cache,
            downloadSettingsStore = DownloadSettingsStore(appContext),
            wifiAvailability = object : WifiAvailability {
                override val isOnWifi = MutableStateFlow(true)
            },
            context = appContext,
        )
        val downloadManager = ChapterDownloadManager(coordinator)
        val translationScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val translationDataStore = PreferenceDataStoreFactory.create(scope = translationScope) {
            File(temporaryFolder.root, "translation-test.preferences_pb")
        }
        val fakeCipher = object : com.example.panelceviri.data.translation.SecretCipher {
            override fun encrypt(plain: String): String = plain
            override fun decrypt(encoded: String): String = encoded
        }
        val viewModel = ReaderViewModel(
            readerRepository = readerRepository,
            readingProgressStore = InMemoryReadingProgressStore(),
            streamProgressStore = progressStore,
            readerSettingsStore = FakeReaderSettingsStore(),
            streamPageCache = cache,
            downloadManager = downloadManager,
            libraryRepository = repository,
            historyRepository = historyRepository,
            translationSettingsStore = TranslationSettingsStore(translationDataStore),
            translationProfileStore = TranslationProfileStore(translationDataStore, fakeCipher),
            translationGlossaryStore = TranslationGlossaryStore(translationDataStore),
            detectionSettingsStore = com.example.panelceviri.data.analysis.DetectionSettingsStore(appContext),
            modelStore = com.example.panelceviri.data.model.ModelStore(appContext),
            onnxBubbleDetector = com.example.panelceviri.ml.detection.OnnxBubbleDetector(
                appContext,
                com.example.panelceviri.data.model.ModelStore(appContext),
            ),
        )

        viewModel.loadStream(request)
        waitUntil { viewModel.state.value.pageCount == 2 && viewModel.state.value.pages.all { it.pageState == ReaderPageState.READY } }
        assertEquals(0, source.pageListCalls)
        assertEquals(0, source.imageUrlCalls)

        viewModel.downloadToFolder(folderId = 1L, userAgent = "UA")
        waitUntil { downloadManager.state.value.phase == DownloadPhase.DONE || downloadManager.state.value.phase == DownloadPhase.PARTIAL || downloadManager.state.value.phase == DownloadPhase.FAILED }
        check(downloadManager.state.value.phase == DownloadPhase.DONE) {
            downloadManager.state.value.message ?: downloadManager.state.value.failures.toString()
        }

        assertEquals(0, source.pageListCalls)
        assertEquals(0, source.imageUrlCalls)

        val chapter = insertedChapter
        check(chapter != null)
        assertEquals("pkg.test", chapter!!.sourceId)
        assertEquals(request.mangaUrl, chapter!!.mangaUrl)
        assertEquals(request.chapterUrl, chapter!!.chapterUrl)
        assertEquals(2, chapter!!.pageCount)
        assertEquals("Bölüm 1", chapter!!.title)
        assertEquals(2, insertedPages.size)
        assertEquals(listOf(1, 2), insertedPages.map { it.index })
        assertEquals(pageBytes.map { Hashing.sha256(it) }, insertedPages.map { it.hash })

        val savedChapterDir = File(libraryRoot, "Seri Adı").listFiles().orEmpty().single { it.isDirectory }
        val savedPages = savedChapterDir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }
        assertEquals(2, savedPages.size)
        savedPages.zip(pageBytes).forEach { (saved, original) ->
            assertTrue(saved.readBytes().contentEquals(original))
        }
        cachedPagePaths.forEachIndexed { index, path ->
            assertTrue(File(path).readBytes().contentEquals(cachedOriginalBytes[index]))
        }
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val started = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - started > timeoutMs) error("waitUntil timeout")
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            delay(10L)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> proxy(crossinline handler: (String, Array<out Any?>?) -> Any?): T =
        Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
        ) { _, method, args ->
            val result = handler(method.name, args)
            if (result === defaultValue) defaultFor(method.returnType) else result
        } as T

    private fun defaultFor(type: Class<*>): Any? = when {
        type == java.lang.Boolean.TYPE -> false
        type == java.lang.Integer.TYPE -> 0
        type == java.lang.Long.TYPE -> 0L
        type == java.lang.Float.TYPE -> 0f
        type == java.lang.Double.TYPE -> 0.0
        type == String::class.java -> ""
        Flow::class.java.isAssignableFrom(type) -> flowOf<Any>()
        type == List::class.java -> emptyList<Any>()
        type == Set::class.java -> emptySet<Any>()
        type == Map::class.java -> emptyMap<Any, Any>()
        else -> null
    }

    private companion object {
        val defaultValue = Any()
        val PNG_BYTES: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4XmNgYGAAAAAEAAEP0q3kAAAAAElFTkSuQmCC",
        )
    }
}

private class CountingSource : HttpSource() {
    override val name: String = "Fake"
    override val lang: String = "en"
    override val baseUrl: String = "https://x.test"
    override val supportsLatest: Boolean = false

    var pageListCalls = 0
        private set
    var imageUrlCalls = 0
        private set

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        pageListCalls += 1
        return listOf(Page(0), Page(1))
    }

    override suspend fun getImageUrl(page: Page): String {
        imageUrlCalls += 1
        return "https://x.test/$page"
    }
}

private class FakeStreamProgressStore(
    initial: List<StreamProgress> = emptyList(),
) : StreamProgressStore {
    private val data = MutableStateFlow(initial)
    override suspend fun get(sourceId: String, chapterUrl: String): StreamProgress? =
        data.value.firstOrNull { it.sourceId == sourceId && it.chapterUrl == chapterUrl }
    override suspend fun save(progress: StreamProgress) {
        data.value = data.value.filterNot { it.sourceId == progress.sourceId && it.chapterUrl == progress.chapterUrl } + progress
    }
    override fun observeAll(): Flow<List<StreamProgress>> = data.asStateFlow()
}

private class FakeReaderSettingsStore : ReaderSettingsStore {
    override suspend fun themeMode(): ReaderThemeMode = ReaderThemeMode.SYSTEM
    override suspend fun setThemeMode(mode: ReaderThemeMode) = Unit
    override fun observeGlobal(): Flow<ReaderSettings> = flowOf(ReaderSettings.DEFAULTS)
    override fun observeSeriesOverride(key: ReaderSeriesKey): Flow<ReaderSettingsOverride?> = flowOf(null)
    override suspend fun saveGlobal(settings: ReaderSettings) = Unit
    override suspend fun saveSeriesOverride(key: ReaderSeriesKey, override: ReaderSettingsOverride?) = Unit
    override suspend fun resetSeries(key: ReaderSeriesKey) = Unit
    override suspend fun resetGlobal() = Unit
}
