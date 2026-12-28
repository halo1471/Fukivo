package com.fukivo.app.data.analysis

import com.fukivo.app.data.local.ChapterDao
import com.fukivo.app.data.local.entity.ChapterEntity
import com.fukivo.app.domain.analysis.AnalysisProgress
import com.fukivo.app.domain.analysis.PageAnalysisResult
import com.fukivo.app.domain.model.ChapterStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterTranslationQueueTest {

    private class FakeEngine : ChapterAnalysisEngine {
        @Volatile
        var queue: ChapterTranslationQueue? = null

        val observedStages = mutableListOf<Pair<String, Int>>()
        val cancelled = mutableListOf<Long>()
        val clearedTranslations = mutableListOf<Long>()
        val clearedDetections = mutableListOf<Long>()
        val analyzed = mutableListOf<Long>()

        @Volatile
        var failChapterId: Long? = null

        @Volatile
        var failClearDetectionId: Long? = null

        @Volatile
        var hangChapterId: Long? = null

        @Volatile
        var onCancelledHook: (suspend (Long) -> Unit)? = null

        override suspend fun analyzeChapter(
            chapterId: Long,
            onProgress: suspend (AnalysisProgress) -> Unit,
        ) {
            analyzed += chapterId
            if (chapterId == hangChapterId) {
                while (true) delay(20)
            }
            if (chapterId == failChapterId) {
                throw IllegalStateException("sahte hata")
            }
            val stages = listOf(
                "Analiz ediliyor" to 0,
                "Analiz ediliyor" to 100,
                "Analiz tamamlandı" to 100,
            )
            for ((stage, percent) in stages) {
                onProgress(AnalysisProgress(chapterId, stage, percent))
                // Suspend onStageStatus: bildirim döndükten sonra kuyruk durumu
                // çoktan güncellenmiş olmalı ("Analiz %100" yarışı yok).
                val entry = queue?.entries?.value?.get(chapterId)
                observedStages += (entry?.stage ?: "yok") to (entry?.percent ?: -1)
                delay(5)
            }
        }

        override suspend fun analyzePage(
            chapterId: Long?,
            pagePath: String,
            pageIndex: Int,
            pageWidth: Int,
            pageHeight: Int,
        ): PageAnalysisResult = PageAnalysisResult(
            chapterId = chapterId,
            pagePath = pagePath,
            pageIndex = pageIndex,
            detectorName = "sahte",
            durationMs = 1L,
            bubbles = emptyList(),
        )

        override suspend fun clearTranslations(chapterId: Long) {
            clearedTranslations += chapterId
        }

        override suspend fun clearDetection(chapterId: Long) {
            if (chapterId == failClearDetectionId) {
                throw IllegalStateException("sahte algilama temizleme hatasi")
            }
            clearedDetections += chapterId
        }

        override suspend fun onCancelled(chapterId: Long) {
            cancelled += chapterId
            onCancelledHook?.invoke(chapterId)
        }
    }

    private class StatusChapterDao(
        private val statuses: MutableMap<Long, String>,
    ) : ChapterDao {
        private val entities = mutableMapOf<Long, ChapterEntity>()

        private fun entity(id: Long): ChapterEntity = entities.getOrPut(id) {
            ChapterEntity(
                id = id,
                folderId = 1L,
                title = "Bölüm $id",
                status = statuses[id] ?: ChapterStatus.RAW,
                createdAt = 0L,
            )
        }

        override suspend fun getById(id: Long): ChapterEntity? =
            if (id in statuses) entity(id).copy(status = statuses.getValue(id)) else null

        override suspend fun getByStatuses(statuses: List<String>): List<ChapterEntity> =
            this.statuses.filterValues { it in statuses }.keys.map { id ->
                entity(id).copy(status = this.statuses.getValue(id))
            }

        override fun observeByFolder(folderId: Long): Flow<List<ChapterEntity>> = flowOf(emptyList())
        override suspend fun getByFolder(folderId: Long): List<ChapterEntity> = emptyList()
        override suspend fun getBySourceUrl(sourceUrl: String): ChapterEntity? = null
        override suspend fun getByChapterUrl(chapterUrl: String): ChapterEntity? = null
        override fun observeChapterUrlsByManga(mangaUrl: String): Flow<List<String>> = flowOf(emptyList())
        override fun observeByMangaUrl(mangaUrl: String): Flow<List<ChapterEntity>> = flowOf(emptyList())
        override suspend fun insert(chapter: ChapterEntity): Long = chapter.id
        override suspend fun insertAll(chapters: List<ChapterEntity>): List<Long> = chapters.map { it.id }
        override suspend fun update(chapter: ChapterEntity) {
            statuses[chapter.id] = chapter.status
        }
        override suspend fun delete(chapter: ChapterEntity) = Unit
        override suspend fun deleteById(id: Long) = Unit
        override suspend fun deleteByFolder(folderId: Long) = Unit
        override fun observeById(id: Long): Flow<ChapterEntity?> = flowOf(null)
        override suspend fun updateStatus(id: Long, status: String) {
            if (id in statuses) statuses[id] = status
        }
    }

    private fun newQueue(engine: FakeEngine): ChapterTranslationQueue {
        val queue = ChapterTranslationQueue(engine)
        engine.queue = queue
        return queue
    }

    private class FakeChapterDao(private val titles: Map<Long, String>) : ChapterDao {
        override suspend fun getById(id: Long): ChapterEntity? =
            titles[id]?.let { title ->
                ChapterEntity(id = id, folderId = 1L, title = title, status = "RAW", createdAt = 0L)
            }

        override suspend fun getByStatuses(statuses: List<String>): List<ChapterEntity> = emptyList()
        override fun observeByFolder(folderId: Long): Flow<List<ChapterEntity>> = flowOf(emptyList())
        override suspend fun getByFolder(folderId: Long): List<ChapterEntity> = emptyList()
        override suspend fun getBySourceUrl(sourceUrl: String): ChapterEntity? = null
        override suspend fun getByChapterUrl(chapterUrl: String): ChapterEntity? = null
        override fun observeChapterUrlsByManga(mangaUrl: String): Flow<List<String>> = flowOf(emptyList())
        override fun observeByMangaUrl(mangaUrl: String): Flow<List<ChapterEntity>> = flowOf(emptyList())
        override suspend fun insert(chapter: ChapterEntity): Long = chapter.id
        override suspend fun insertAll(chapters: List<ChapterEntity>): List<Long> = chapters.map { it.id }
        override suspend fun update(chapter: ChapterEntity) = Unit
        override suspend fun delete(chapter: ChapterEntity) = Unit
        override suspend fun deleteById(id: Long) = Unit
        override suspend fun deleteByFolder(folderId: Long) = Unit
        override fun observeById(id: Long): Flow<ChapterEntity?> = flowOf(null)
        override suspend fun updateStatus(id: Long, status: String) = Unit
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        withTimeout(10_000) {
            while (!condition()) delay(20)
        }
    }

    @Test
    fun `asama bildirimleri suspend sirada islenir`() = runBlocking {
        val engine = FakeEngine()
        val queue = newQueue(engine)

        assertTrue(queue.enqueue(1L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value.isEmpty() }

        assertEquals(
            listOf(
                "Analiz ediliyor" to 0,
                "Analiz ediliyor" to 100,
                "Analiz tamamlandı" to 100,
            ),
            engine.observedStages,
        )
        assertEquals(listOf(1L), engine.analyzed)
    }

    @Test
    fun `iptal calisan isi durdurur ve sonraki is ilerler`() = runBlocking {
        val engine = FakeEngine().apply { hangChapterId = 999L }
        val queue = newQueue(engine)

        assertTrue(queue.enqueue(999L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value[999L]?.active == true }

        queue.cancel(999L)
        waitUntil { 999L in engine.cancelled && queue.entries.value[999L] == null }

        assertTrue(queue.enqueue(2L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value.isEmpty() }
        assertTrue(2L in engine.analyzed)
    }

    @Test
    fun `ceviri temizleme ile algilama temizleme ayri yollardir`() = runBlocking {
        val engine = FakeEngine()
        val queue = newQueue(engine)

        assertTrue(queue.enqueue(3L, TranslationQueueMode.CLEAR_TRANSLATION))
        waitUntil { queue.entries.value.isEmpty() }
        assertEquals(listOf(3L), engine.clearedTranslations)
        assertTrue(engine.clearedDetections.isEmpty())

        assertTrue(queue.enqueue(4L, TranslationQueueMode.CLEAR_DETECTION))
        waitUntil { queue.entries.value.isEmpty() }
        assertEquals(listOf(4L), engine.clearedDetections)
    }

    @Test
    fun `hata girisi tutulur ve tekrar denenebilir`() = runBlocking {
        val engine = FakeEngine().apply { failChapterId = 5L }
        val queue = newQueue(engine)

        assertTrue(queue.enqueue(5L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value[5L]?.error != null }
        assertEquals("Hata", queue.entries.value[5L]?.stage)

        engine.failChapterId = null
        assertTrue(queue.retry(5L))
        waitUntil { queue.entries.value.isEmpty() }
        assertEquals(2, engine.analyzed.count { it == 5L })
    }

    @Test
    fun `on plan servisi yalnizca tarama ve ceviride baslar`() {
        assertTrue(shouldStartForeground(TranslationQueueMode.SCAN))
        assertTrue(shouldStartForeground(TranslationQueueMode.TRANSLATE))
        assertFalse(shouldStartForeground(TranslationQueueMode.CLEAR_TRANSLATION))
        assertFalse(shouldStartForeground(TranslationQueueMode.CLEAR_DETECTION))
    }

    @Test
    fun `hata artigi yeni istegi engellemez aktif is engeller`() = runBlocking {
        val engine = FakeEngine().apply { failChapterId = 11L }
        val queue = newQueue(engine)

        assertTrue(queue.enqueue(11L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value[11L]?.error != null && queue.entries.value[11L]?.active == false }

        // Hata artığı varken yeni istek (kapatmadan) kabul edilmeli.
        engine.failChapterId = null
        assertTrue(queue.enqueue(11L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value.isEmpty() }
        assertEquals(2, engine.analyzed.count { it == 11L })

        // Çalışan iş varken ikinci istek reddedilmeli.
        engine.hangChapterId = 12L
        assertTrue(queue.enqueue(12L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value[12L]?.active == true }
        assertFalse(queue.enqueue(12L, TranslationQueueMode.TRANSLATE))
        queue.cancel(12L)
        waitUntil { queue.entries.value[12L] == null }
    }

    @Test
    fun `kuyruk girisi bolum basligini tasir`() = runBlocking {
        val engine = FakeEngine()
        val queue = ChapterTranslationQueue(
            engine,
            FakeChapterDao(mapOf(21L to "Chapter 121 Memory Probing")),
            null,
            NoopChapterTranslationRunner,
        )
        engine.queue = queue

        assertTrue(queue.enqueue(21L, TranslationQueueMode.SCAN))
        assertEquals("Chapter 121 Memory Probing", queue.entries.value[21L]?.chapterTitle)
        waitUntil { queue.entries.value.isEmpty() }
    }

    @Test
    fun `yetim calisan durum iptal edilince kuyruk ve db temizlenir`() = runBlocking {
        val statuses = mutableMapOf(41L to ChapterStatus.ANALYZING)
        val dao = StatusChapterDao(statuses)
        val engine = FakeEngine().apply {
            onCancelledHook = { id -> dao.updateStatus(id, ChapterStatus.RAW) }
        }
        val queue = ChapterTranslationQueue(engine, dao, null, NoopChapterTranslationRunner)

        queue.cancel(41L)

        assertEquals(ChapterStatus.RAW, statuses[41L])
        assertEquals(listOf(41L), engine.cancelled)
        assertTrue(queue.entries.value[41L] == null)
    }

    @Test
    fun `yetim calisan durum duraklatilinca takilmaz`() = runBlocking {
        val statuses = mutableMapOf(42L to ChapterStatus.TRANSLATING)
        val dao = StatusChapterDao(statuses)
        val engine = FakeEngine().apply {
            onCancelledHook = { id -> dao.updateStatus(id, ChapterStatus.RAW) }
        }
        val queue = ChapterTranslationQueue(engine, dao, null, NoopChapterTranslationRunner)

        queue.pause(42L)

        assertEquals(ChapterStatus.RAW, statuses[42L])
        assertEquals(listOf(42L), engine.cancelled)
    }

    @Test
    fun `acilista yetim calisan durumlar toparlanir canli is korunur`() = runBlocking {
        val statuses = mutableMapOf(
            50L to ChapterStatus.TRANSLATING,
            51L to ChapterStatus.ANALYZING,
            52L to ChapterStatus.ANALYZED,
        )
        val dao = StatusChapterDao(statuses)
        val engine = FakeEngine().apply {
            hangChapterId = 51L
            onCancelledHook = { id -> dao.updateStatus(id, ChapterStatus.RAW) }
        }
        val queue = ChapterTranslationQueue(engine, dao, null, NoopChapterTranslationRunner)
        assertTrue(queue.enqueue(51L, TranslationQueueMode.SCAN))
        waitUntil { queue.entries.value[51L]?.active == true }

        queue.recoverOrphanedRuns()

        assertEquals(ChapterStatus.RAW, statuses[50L])
        assertEquals(ChapterStatus.ANALYZING, statuses[51L])
        assertEquals(ChapterStatus.ANALYZED, statuses[52L])
        assertEquals(listOf(50L), engine.cancelled)

        queue.cancel(51L)
        waitUntil { queue.entries.value[51L] == null }
        assertEquals(ChapterStatus.RAW, statuses[51L])
    }

    @Test
    fun `algilama temizleme hatasi kuyrugu ve sonraki islemi bozmez`() = runBlocking {
        val engine = FakeEngine().apply { failClearDetectionId = 7L }
        val queue = newQueue(engine)

        assertTrue(queue.enqueue(7L, TranslationQueueMode.CLEAR_DETECTION))
        waitUntil { queue.entries.value[7L]?.error != null }
        assertEquals("Hata", queue.entries.value[7L]?.stage)

        engine.failClearDetectionId = null
        queue.cancel(7L)
        assertTrue(queue.enqueue(8L, TranslationQueueMode.CLEAR_DETECTION))
        waitUntil { queue.entries.value[8L]?.error == null && queue.entries.value.isEmpty() }
        assertEquals(listOf(8L), engine.clearedDetections)
    }
}
