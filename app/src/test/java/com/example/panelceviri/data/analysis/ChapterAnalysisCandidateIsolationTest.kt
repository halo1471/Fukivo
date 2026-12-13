package com.example.panelceviri.data.analysis

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterAnalysisCandidateIsolationTest {

    @Test
    fun `tek kutu OCR hatasi sonraki kutuyu engellemez`() = runBlocking {
        val failed = ChapterAnalysisRepository.runCandidateSafely<String>("sayfa 18, kutu test") {
            throw IllegalStateException("InputImage width and height should be at least 32!")
        }
        assertNull(failed)

        val next = ChapterAnalysisRepository.runCandidateSafely("sayfa 18, kutu test") { "ok" }
        assertEquals("ok", next)
    }

    @Test
    fun `iptal hatasi yutulmadan firlatilir`() = runBlocking {
        var cancelled = false
        try {
            ChapterAnalysisRepository.runCandidateSafely<String>("sayfa 18, kutu test") {
                throw CancellationException("iptal")
            }
        } catch (expected: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}
