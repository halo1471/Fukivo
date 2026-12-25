package com.example.panelceviri.data.download

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.files.ChapterSaver
import com.example.panelceviri.data.files.ChapterStaging
import com.example.panelceviri.data.files.ImageFormat
import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.DownloadQueueEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.settings.DownloadSettingsStore
import com.example.panelceviri.domain.capture.CaptureImage
import com.example.panelceviri.domain.capture.CaptureImageType
import com.example.panelceviri.domain.download.ChapterDownloadRequest
import com.example.panelceviri.domain.download.DownloadQueueKind
import com.example.panelceviri.domain.download.DownloadQueueStatus
import com.example.panelceviri.domain.download.PageFailure
import com.example.panelceviri.domain.model.Folder
import com.example.panelceviri.domain.repository.LibraryRepository
import eu.kanade.tachiyomi.source.model.Page
import java.io.File
import java.lang.reflect.Proxy
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadCoordinatorTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var appContext: Context
    private lateinit var db: PanelCeviriDatabase
    private lateinit var staging: ChapterStaging
    private lateinit var libraryRoot: File
    private lateinit var streamCacheRoot: File
    private lateinit var settingsStore: DownloadSettingsStore
    private lateinit var coordinator: DownloadCoordinator
    private val wifiFlow = MutableStateFlow(true)

    @Volatile
    private var folderExists = true

    @Before
    fun setUp() = runBlocking {
        stopForeground()
        appContext = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(appContext, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.folderDao().insert(FolderEntity(id = 1L, parentId = null, name = "Seri", createdAt = 0L))
        staging = ChapterStaging(temporaryFolder.newFolder("staging"))
        libraryRoot = temporaryFolder.newFolder("library")
        streamCacheRoot = temporaryFolder.newFolder("stream-cache")
        settingsStore = DownloadSettingsStore(appContext)
        settingsStore.setWifiOnly(false)
        settingsStore.setMaxConcurrentChapters(1)
        wifiFlow.value = true
        coordinator = makeCoordinator()
        Unit
    }

    private fun makeCoordinator(
        database: PanelCeviriDatabase = db,
    ): DownloadCoordinator {
        val saver = ChapterSaver(
            chapterDao = database.chapterDao(),
            pageDao = database.pageDao(),
            fileStore = LibraryFileStore(libraryRoot),
            staging = staging,
            restitcher = com.example.panelceviri.data.files.WebtoonRestitcher(
                com.example.panelceviri.data.analysis.DetectionSettingsStore(appContext),
            ),
        )
        return DownloadCoordinator(
            database = database,
            queueDao = database.downloadQueueDao(),
            libraryRepository = fakeRepository(),
            fetcher = ImageFetcher(OkHttpClient()) { null },
            staging = staging,
            saver = saver,
            sourceResolver = DownloadSourceResolver { _, _ -> null },
            streamPageCache = StreamPageCache(streamCacheRoot),
            downloadSettingsStore = settingsStore,
            wifiAvailability = object : WifiAvailability {
                override val isOnWifi = wifiFlow
            },
            context = appContext,
        )
    }

    @After
    fun tearDown() {
        stopForeground()
        db.close()
    }

    private fun stopForeground() {
        repeat(10) {
            if (ForegroundTracker.isInForeground) ForegroundTracker.activityStopped() else return
        }
    }

    private fun startForeground() {
        if (!ForegroundTracker.isInForeground) ForegroundTracker.activityStarted()
    }

    private suspend fun waitUntil(timeoutMs: Long = 8_000L, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "waitUntil timeout" }
            delay(20L)
        }
    }

    private fun extensionRequest(
        chapterName: String,
        chapterUrl: String,
        sourceId: String = "pkg.test",
    ) = ChapterDownloadRequest(
        id = UUID.randomUUID().toString(),
        chapterName = chapterName,
        folderId = 1L,
        pageUrl = chapterUrl,
        pageTitle = "Seri",
        userAgent = "UA",
        sourceId = sourceId,
        mangaUrl = "https://x.test/manga",
        chapterUrl = chapterUrl,
        kind = DownloadQueueKind.EXTENSION,
        sourceRuntimeId = 42L,
        chapterRelativeUrl = "/ch",
        chapterMemo = "{}",
    )

    private fun captureRequest(chapterName: String) = ChapterDownloadRequest(
        id = UUID.randomUUID().toString(),
        chapterName = chapterName,
        folderId = 1L,
        pageUrl = "https://x.test/ch/$chapterName",
        pageTitle = "Seri",
        userAgent = "UA",
        images = listOf(
            CaptureImage(
                url = "data:image/png;base64,$PNG_BASE64",
                type = CaptureImageType.DATA,
                width = 1,
                height = 1,
                index = 1,
            ),
        ),
        kind = DownloadQueueKind.CAPTURE,
    )

    private suspend fun insertEntity(
        status: DownloadQueueStatus,
        chapterName: String = "Bölüm",
        downloaded: Int = 0,
        total: Int = 0,
        failures: List<PageFailure> = emptyList(),
        order: Long = 1024L,
        database: PanelCeviriDatabase = db,
    ): Long = database.downloadQueueDao().insert(
        DownloadQueueEntity(
            kind = DownloadQueueKind.EXTENSION.name,
            status = status.name,
            queueOrder = order,
            folderId = 1L,
            chapterName = chapterName,
            pageUrl = "https://x.test/ch/$chapterName",
            pageTitle = "Seri",
            userAgent = "UA",
            sourceId = "pkg.test",
            sourceRuntimeId = 42L,
            mangaUrl = "https://x.test/manga",
            chapterUrl = "https://x.test/ch/$chapterName",
            chapterRelativeUrl = "/ch",
            downloadedPages = downloaded,
            totalPages = total,
            failedPagesJson = if (failures.isEmpty()) null else encodeFailures(failures),
            createdAt = 1L,
            updatedAt = 1L,
        ),
    )

    @Test
    fun `ayni source ve chapter ikinci kez eklenmez cift satir olusmaz`() = runBlocking {
        val request = extensionRequest("Bölüm 1", "https://x.test/ch/1")
        val first = coordinator.enqueue(request, FakePageSource(pageCount = 1))
        val second = coordinator.enqueue(request.copy(id = UUID.randomUUID().toString()), FakePageSource(1))
        assertEquals(first, second)
        assertEquals(1, db.downloadQueueDao().getAllOnce().size)

        val otherSource = coordinator.enqueue(
            extensionRequest("Bölüm 1", "https://x.test/ch/1", sourceId = "pkg.other"),
            FakePageSource(1),
        )
        assertTrue(otherSource > 0L && otherSource != first)
        assertEquals(2, db.downloadQueueDao().getAllOnce().size)
    }

    @Test
    fun `siralama en basa en sona ve yukari asagi calisir`() = runBlocking {
        val a = coordinator.enqueue(extensionRequest("A", "https://x.test/ch/a"), FakePageSource(1))
        val b = coordinator.enqueue(extensionRequest("B", "https://x.test/ch/b"), FakePageSource(1))
        val c = coordinator.enqueue(extensionRequest("C", "https://x.test/ch/c"), FakePageSource(1))

        suspend fun names() = db.downloadQueueDao().getAllOnce().map { it.chapterName }

        assertEquals(listOf("A", "B", "C"), names())
        coordinator.moveItemToFront(c)
        assertEquals(listOf("C", "A", "B"), names())
        coordinator.moveItemToEnd(c)
        assertEquals(listOf("A", "B", "C"), names())
        coordinator.moveItemTo(b, 0)
        assertEquals(listOf("B", "A", "C"), names())
        coordinator.moveItemTo(b, 2)
        assertEquals(listOf("A", "C", "B"), names())
    }

    @Test
    fun `tumunu duraklat ve surdur durumlari toplu degistirir`() = runBlocking {
        coordinator.enqueue(extensionRequest("A", "https://x.test/ch/a"), FakePageSource(1))
        coordinator.enqueue(extensionRequest("B", "https://x.test/ch/b"), FakePageSource(1))
        coordinator.pauseAll()
        assertEquals(
            listOf(DownloadQueueStatus.PAUSED.name, DownloadQueueStatus.PAUSED.name),
            db.downloadQueueDao().getAllOnce().map { it.status },
        )
        coordinator.resumeAll()
        assertEquals(
            listOf(DownloadQueueStatus.PENDING.name, DownloadQueueStatus.PENDING.name),
            db.downloadQueueDao().getAllOnce().map { it.status },
        )
    }

    @Test
    fun `iptal satiri ve stagingi siler`() = runBlocking {
        val id = coordinator.enqueue(extensionRequest("A", "https://x.test/ch/a"), FakePageSource(1))
        val stagedFile = File(staging.tempDirectoryFor(id), "raw-0001.png").apply {
            writeBytes(PNG_BYTES)
        }
        assertTrue(stagedFile.exists())
        coordinator.cancelItem(id)
        assertTrue(db.downloadQueueDao().getAllOnce().isEmpty())
        assertFalse(stagedFile.exists())
    }

    @Test
    fun `tamamlananlari temizle yalniz kuyruk satirlarini siler`() = runBlocking {
        val pageFile = File(temporaryFolder.root, "sayfa.png").apply { writeBytes(PNG_BYTES) }
        val chapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = 1L,
                title = "Bölüm 1",
                sourceUrl = "https://x.test/ch/1",
                pageCount = 1,
                status = "RAW",
                createdAt = 0L,
            ),
        )
        db.pageDao().insertAll(
            listOf(
                PageEntity(
                    chapterId = chapterId,
                    index = 1,
                    originalPath = pageFile.absolutePath,
                    width = 1,
                    height = 1,
                    hash = "hash",
                ),
            ),
        )
        insertEntity(DownloadQueueStatus.COMPLETED, chapterName = "Tamam", order = 1024L)
        val pendingId = coordinator.enqueue(extensionRequest("Bekleyen", "https://x.test/ch/b"), FakePageSource(1))

        coordinator.clearCompleted()

        val remaining = db.downloadQueueDao().getAllOnce()
        assertEquals(listOf(pendingId), remaining.map { it.id })
        assertNotNull(db.chapterDao().getById(chapterId))
        assertEquals(1, db.pageDao().getByChapter(chapterId).size)
        assertTrue(pageFile.exists())
    }

    @Test
    fun `acilis kurtarmasi DOWNLOADINGi PENDINGe ceker ve stagingi temizler`() = runBlocking {
        val id = insertEntity(DownloadQueueStatus.DOWNLOADING, downloaded = 3, total = 10)
        val stagedFile = File(staging.tempDirectoryFor(id), "raw-0001.png").apply {
            writeBytes(PNG_BYTES)
        }
        makeCoordinator().recoverOnStartup()
        val row = db.downloadQueueDao().getById(id)
        assertEquals(DownloadQueueStatus.PENDING.name, row?.status)
        assertEquals(0, row?.downloadedPages)
        assertFalse(stagedFile.exists())
    }

    @Test
    fun `acilis kurtarmasi gecerli PARTIALi korur gecersizi PENDINGe alir`() = runBlocking {
        // Satirlar coordinator olusturulmadan once eklenir; arka plan gozlemcisi
        // erken kurtarma calistirip ikinci satiri atlamasin.
        val restartedDb = Room.inMemoryDatabaseBuilder(appContext, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            restartedDb.folderDao().insert(
                FolderEntity(id = 1L, parentId = null, name = "Seri", createdAt = 0L),
            )
            val validId = insertEntity(
                DownloadQueueStatus.PARTIAL,
                chapterName = "Gecerli",
                downloaded = 1,
                total = 2,
                failures = listOf(PageFailure(index = 2, reason = "hata")),
                order = 1024L,
                database = restartedDb,
            )
            File(staging.tempDirectoryFor(validId), "raw-0001.png").writeBytes(PNG_BYTES)
            val invalidId = insertEntity(
                DownloadQueueStatus.PARTIAL,
                chapterName = "Gecersiz",
                downloaded = 1,
                total = 2,
                failures = listOf(PageFailure(index = 2, reason = "hata")),
                order = 2048L,
                database = restartedDb,
            )

            makeCoordinator(database = restartedDb).recoverOnStartup()

            assertEquals(
                DownloadQueueStatus.PARTIAL.name,
                restartedDb.downloadQueueDao().getById(validId)?.status,
            )
            assertEquals(
                DownloadQueueStatus.PENDING.name,
                restartedDb.downloadQueueDao().getById(invalidId)?.status,
            )
        } finally {
            restartedDb.close()
        }
    }

    @Test
    fun `kurtarma sonrasi bekleyen ogeler DB degismese de schedule edilir`() = runBlocking {
        // Taze DB + yalnızca PENDING öğe: recovery hiçbir yazma yapmaz.
        val restartedDb = Room.inMemoryDatabaseBuilder(appContext, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            restartedDb.folderDao().insert(
                FolderEntity(id = 1L, parentId = null, name = "Seri", createdAt = 0L),
            )
            val pendingId = restartedDb.downloadQueueDao().insert(
                DownloadQueueEntity(
                    kind = DownloadQueueKind.CAPTURE.name,
                    status = DownloadQueueStatus.PENDING.name,
                    queueOrder = 1024L,
                    folderId = 1L,
                    chapterName = "Bekleyen Bölüm",
                    pageUrl = "https://x.test/ch/bekleyen",
                    pageTitle = "Seri",
                    userAgent = "UA",
                    captureImagesJson = encodeCaptureImages(
                        listOf(
                            CaptureImage(
                                url = "data:image/png;base64,$PNG_BASE64",
                                type = CaptureImageType.DATA,
                                width = 1,
                                height = 1,
                                index = 1,
                            ),
                        ),
                    ),
                    downloadedPages = 0,
                    totalPages = 1,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            startForeground()
            val restarted = makeCoordinator(database = restartedDb)
            restarted.recoverOnStartup()
            waitUntil {
                restartedDb.downloadQueueDao().getById(pendingId)?.status ==
                    DownloadQueueStatus.COMPLETED.name
            }
            assertEquals(
                1,
                restartedDb.chapterDao().getByFolder(1L).size,
            )
        } finally {
            restartedDb.close()
        }
    }

    @Test
    fun `yalnizca Wi-Fi acikken ve baglanti yokken baslamaz baglaninca surdurur`() = runBlocking {
        startForeground()
        settingsStore.setWifiOnly(true)
        wifiFlow.value = false
        delay(400L)
        val id = coordinator.enqueue(captureRequest("WiFi Bölüm"))
        delay(400L)
        assertEquals(DownloadQueueStatus.PENDING.name, db.downloadQueueDao().getById(id)?.status)
        assertTrue(coordinator.items.first().firstOrNull { it.id == id }?.waitingForWifi == true)

        wifiFlow.value = true
        waitUntil {
            db.downloadQueueDao().getById(id)?.status == DownloadQueueStatus.COMPLETED.name
        }
    }

    @Test
    fun `ayni anda en fazla N bolum calisir ve on planda baslayan is arka planda surer`() = runBlocking {
        startForeground()
        settingsStore.setMaxConcurrentChapters(2)
        delay(400L)
        val gate = CompletableDeferred<Unit>()
        val source = FakePageSource(pageCount = 1, gate = gate)
        val ids = (1..3).map { index ->
            coordinator.enqueue(
                extensionRequest("Bölüm $index", "https://x.test/ch/$index"),
                source,
            )
        }
        // İlk ikisi başlarken üçüncüsü bekler.
        waitUntil {
            db.downloadQueueDao().getAllOnce()
                .count { it.status == DownloadQueueStatus.DOWNLOADING.name } == 2
        }
        val during = db.downloadQueueDao().getAllOnce().associate { it.id to it.status }
        assertEquals(2, during.values.count { it == DownloadQueueStatus.DOWNLOADING.name })
        assertEquals(1, during.values.count { it == DownloadQueueStatus.PENDING.name })
        gate.complete(Unit)
        waitUntil {
            db.downloadQueueDao().getAllOnce().all { it.status == DownloadQueueStatus.COMPLETED.name }
        }
        assertEquals(3, ids.size)
        assertTrue(source.maxActive.get() <= 2)
        assertEquals(2, source.maxActive.get())
    }

    @Test
    fun `kismi hatali tekrar deneme yalniz hatali sayfayi indirir`() = runBlocking {
        startForeground()
        val source = FakePageSource(pageCount = 2)
        source.failPositions.add(2)
        val id = coordinator.enqueue(extensionRequest("Kısmi", "https://x.test/ch/kismi"), source)
        waitUntil {
            db.downloadQueueDao().getById(id)?.status == DownloadQueueStatus.PARTIAL.name
        }
        val partial = db.downloadQueueDao().getById(id)
        assertEquals(1, partial?.downloadedPages)
        assertEquals(1, decodeFailures(partial?.failedPagesJson).size)

        source.failPositions.clear()
        coordinator.retryItem(id)
        waitUntil {
            db.downloadQueueDao().getById(id)?.status == DownloadQueueStatus.COMPLETED.name
        }
        val chapters = db.chapterDao().getByFolder(1L)
        assertEquals(1, chapters.size)
        assertEquals(2, chapters.single().pageCount)
    }

    @Test
    fun `hatasizlari kaydet kismi bolumu kaydeder`() = runBlocking {
        startForeground()
        val source = FakePageSource(pageCount = 2)
        source.failPositions.add(2)
        val id = coordinator.enqueue(extensionRequest("Yarım", "https://x.test/ch/yarim"), source)
        waitUntil {
            db.downloadQueueDao().getById(id)?.status == DownloadQueueStatus.PARTIAL.name
        }
        coordinator.saveItemWithoutFailures(id)
        waitUntil {
            db.downloadQueueDao().getById(id)?.status == DownloadQueueStatus.COMPLETED.name
        }
        val chapters = db.chapterDao().getByFolder(1L)
        assertEquals(1, chapters.single().pageCount)
    }

    @Test
    fun `hedef klasor calisirken silinirse is cokmeden iptal edilir staging temizlenir`() = runBlocking {
        startForeground()
        val source = FakePageSource(pageCount = 1, delayMillis = 600L)
        val id = coordinator.enqueue(extensionRequest("Silinecek", "https://x.test/ch/sil"), source)
        waitUntil {
            db.downloadQueueDao().getById(id)?.status == DownloadQueueStatus.DOWNLOADING.name
        }
        folderExists = false
        db.folderDao().deleteById(1L)
        val stagedFile = File(staging.tempDirectoryFor(id), "raw-0001.png")
        waitUntil(timeoutMs = 8_000L) {
            db.downloadQueueDao().getById(id) == null && !stagedFile.exists()
        }
        assertTrue(db.chapterDao().getByFolder(1L).isEmpty())
    }

    @Suppress("UNCHECKED_CAST")
    private fun fakeRepository(): LibraryRepository = Proxy.newProxyInstance(
        LibraryRepository::class.java.classLoader,
        arrayOf(LibraryRepository::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getFolderPathNames" -> if (folderExists) listOf("Seri") else emptyList()
            "getFolder" -> if (folderExists) {
                Folder(id = 1L, parentId = null, name = "Seri", createdAt = 0L)
            } else {
                null
            }

            else -> defaultFor(method.returnType)
        }
    } as LibraryRepository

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
        const val PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4XmNgYAAAAAMAASsJTYQAAAAASUVORK5CYII="
        val PNG_BYTES: ByteArray = java.util.Base64.getDecoder().decode(PNG_BASE64)
    }
}

private class FakePageSource(
    private val pageCount: Int,
    private val delayMillis: Long = 0L,
    private val gate: CompletableDeferred<Unit>? = null,
) : PageSource {

    val failPositions = mutableSetOf<Int>()
    val active = AtomicInteger(0)
    val maxActive = AtomicInteger(0)

    override val client: OkHttpClient = OkHttpClient()

    override suspend fun getPageList(): List<DownloadPage> =
        (0 until pageCount).map { DownloadPage.Extension(Page(index = it)) }

    override suspend fun fetch(page: DownloadPage): FetchResult {
        val position = (page as DownloadPage.Extension).page.index + 1
        val nowActive = active.incrementAndGet()
        maxActive.updateAndGet { prev -> maxOf(prev, nowActive) }
        return try {
            if (gate != null) gate.await() else if (delayMillis > 0L) delay(delayMillis)
            if (position in failPositions) {
                FetchResult.Failure("hata $position")
            } else {
                FetchResult.Success(PNG_BYTES_INTERNAL, ImageFormat.PNG)
            }
        } finally {
            active.decrementAndGet()
        }
    }

    private companion object {
        val PNG_BYTES_INTERNAL: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4XmNgYAAAAAMAASsJTYQAAAAASUVORK5CYII=",
        )
    }
}
