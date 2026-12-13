package com.example.panelceviri.data.analysis

import com.example.panelceviri.domain.analysis.AnalysisProgress
import com.example.panelceviri.domain.analysis.PageAnalysisResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Kuyruk TRANSLATE kipinin gerçek çeviri koşucusuna bağlandığını doğrular (10-c):
 * başarılı iş girişi kapatır, hatalı sayfalar girişte kalır ve "tekrar dene"
 * yalnız hatalı sayfaları işler.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterTranslationQueueTranslationTest {

    private class FakeEngine : ChapterAnalysisEngine {
        val analyzed = mutableListOf<Long>()

        override suspend fun analyzeChapter(
            chapterId: Long,
            onProgress: suspend (AnalysisProgress) -> Unit,
        ) {
            analyzed += chapterId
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

        override suspend fun clearTranslations(chapterId: Long) = Unit

        override suspend fun clearDetection(chapterId: Long) = Unit

        override suspend fun onCancelled(chapterId: Long) = Unit
    }

    private class FakeRunner : ChapterTranslationRunner {
        val calls = mutableListOf<Set<Int>>()
        var summary = ChapterTranslationSummary(totalPages = 2, translatedPages = 2)

        override suspend fun translateChapter(
            chapterId: Long,
            pageIndices: Set<Int>,
            onProgress: suspend (AnalysisProgress) -> Unit,
        ): ChapterTranslationSummary {
            calls += pageIndices
            onProgress(AnalysisProgress(chapterId, "Çevriliyor", 50, 1, 2))
            return summary
        }
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        withTimeout(10_000) {
            while (!condition()) delay(20)
        }
    }

    @Test
    fun `translate kipi kosucuyu cagirir ve basarili isi kapatir`() = runBlocking {
        val engine = FakeEngine()
        val runner = FakeRunner()
        val queue = ChapterTranslationQueue(engine, runner)

        assertTrue(queue.enqueue(1L, TranslationQueueMode.TRANSLATE))
        waitUntil { queue.entries.value.isEmpty() }

        assertEquals(listOf(emptySet<Int>()), runner.calls)
        assertTrue(engine.analyzed.isEmpty())
    }

    @Test
    fun `hatali sayfalar girisde kalir ve tekrar deneme yalniz onlari isler`() = runBlocking {
        val engine = FakeEngine()
        val runner = FakeRunner().apply {
            summary = ChapterTranslationSummary(
                totalPages = 3,
                translatedPages = 1,
                failedPageIndices = listOf(2, 3),
                error = "2 sayfa çevrilemedi.",
            )
        }
        val queue = ChapterTranslationQueue(engine, runner)

        assertTrue(queue.enqueue(1L, TranslationQueueMode.TRANSLATE))
        waitUntil {
            queue.entries.value[1L]?.failedPageIndices == listOf(2, 3) &&
                queue.entries.value[1L]?.active == false
        }
        val entry = queue.entries.value[1L]
        assertNotNull(entry)
        assertEquals(listOf(2, 3), entry?.failedPageIndices)
        assertEquals(1, entry?.completedPages)

        runner.summary = ChapterTranslationSummary(totalPages = 2, translatedPages = 2)
        assertTrue(queue.retry(1L))
        waitUntil { queue.entries.value.isEmpty() }

        assertEquals(2, runner.calls.size)
        assertEquals(setOf(2, 3), runner.calls[1])
    }
}
