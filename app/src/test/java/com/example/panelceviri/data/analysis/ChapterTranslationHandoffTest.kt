package com.example.panelceviri.data.analysis

import com.example.panelceviri.domain.model.ChapterStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterTranslationHandoffTest {

    @Test
    fun `analyze isareti olan sayfalar yeniden analiz edilmez`() {
        val analyzed = setOf("/p1", "/p2", "/p3")
        assertFalse(
            needsLocalAnalysis(
                status = ChapterStatus.RAW,
                pagePaths = listOf("/p1", "/p2", "/p3"),
                isAnalyzed = { it in analyzed },
            ),
        )
    }

    @Test
    fun `eksik analyze isareti yerel analiz tetikler`() {
        val analyzed = setOf("/p1")
        assertTrue(
            needsLocalAnalysis(
                status = ChapterStatus.RAW,
                pagePaths = listOf("/p1", "/p2"),
                isAnalyzed = { it in analyzed },
            ),
        )
    }

    @Test
    fun `analyzed bolumde eksik isaret olsa da yerel analiz tetiklenmez`() {
        assertFalse(
            needsLocalAnalysis(
                status = ChapterStatus.ANALYZED,
                pagePaths = listOf("/p1", "/p2"),
                isAnalyzed = { false },
            ),
        )
    }
}
