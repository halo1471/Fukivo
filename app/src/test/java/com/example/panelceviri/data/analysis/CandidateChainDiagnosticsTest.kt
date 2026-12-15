package com.example.panelceviri.data.analysis

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tur 1 kalan-3 tanı zinciri: sayaç formatı ve elenme örneği özeti.
 * Metin içeriği asla yer almaz; yalnızca uzunluk ve sayısal değerler.
 */
class CandidateChainDiagnosticsTest {

    private fun candidate(): DetectedBubble = DetectedBubble(
        id = "b1",
        chapterId = 1L,
        pagePath = "/p.png",
        pageIndex = 0,
        box = BubbleBox(10, 20, 110, 80),
        type = BubbleType.BUBBLE,
        detectionSource = DetectionSource.ONNX,
        ocrText = "gizli metin",
    )

    @Test
    fun `zincir ozeti tum sayaclari ve ornegi icerir`() {
        val diagnostics = ChapterAnalysisRepository.CandidateDiagnostics().apply {
            hataAtlanan = 1
            firstError = "IllegalStateException: kirpim acilamadi"
            ocrBos = 2
            tinyElenen = 1
            textFreeElenen = 3
            rescueElenen = 1
            mod1FreeElenen = 2
            recordExample(candidate(), "tiny", ocrLen = 5, region = false)
        }

        val suffix = ChapterAnalysisRepository.formatChainDiagnosticSuffix(
            primaryCandidates = 5,
            afterNms = 3,
            manuelSonrasi = 2,
            ocrSonrasi = 0,
            diagnostics = diagnostics,
        )

        assertTrue(suffix.contains("birincil=5"))
        assertTrue(suffix.contains("nmsSonrasi=3"))
        assertTrue(suffix.contains("manuelSonrasi=2"))
        assertTrue(suffix.contains("ocrSonrasi=0"))
        assertTrue(suffix.contains("hataAtlanan=1"))
        assertTrue(suffix.contains("ocrBos=2"))
        assertTrue(suffix.contains("tinyElenen=1"))
        assertTrue(suffix.contains("textFreeElenen=3"))
        assertTrue(suffix.contains("rescueElenen=1"))
        assertTrue(suffix.contains("mod1FreeElenen=2"))
        assertTrue(suffix.contains("ilkHata=IllegalStateException"))
        assertTrue(suffix.contains("ornek=(box=[10,20,110,80]"))
        assertTrue(suffix.contains("wxh=100x60"))
        assertTrue(suffix.contains("src=ONNX"))
        assertTrue(suffix.contains("type=BUBBLE"))
        assertTrue(suffix.contains("region=false"))
        assertTrue(suffix.contains("ocrLen=5"))
        assertTrue(suffix.contains("elenmeSebebi=tiny"))
        // Metin içeriği asla sızmaz (yalnız uzunluk + sayısal değer gösterilir).
        assertTrue(!suffix.contains("gizli metin"))
    }

    @Test
    fun `bos sayaclarda hata ve ornek kisimlari gizlenir`() {
        val suffix = ChapterAnalysisRepository.formatChainDiagnosticSuffix(
            primaryCandidates = 0,
            afterNms = 0,
            manuelSonrasi = 0,
            ocrSonrasi = 0,
            diagnostics = ChapterAnalysisRepository.CandidateDiagnostics(),
        )
        assertTrue(suffix.contains("hataAtlanan=0"))
        assertTrue(!suffix.contains("ilkHata"))
        assertTrue(!suffix.contains("ornek="))
        assertEquals(
            " adayZinciri[birincil=0 nmsSonrasi=0 manuelSonrasi=0 ocrSonrasi=0 " +
                "hataAtlanan=0 ocrBos=0 tinyElenen=0 textFreeElenen=0 rescueElenen=0 " +
                "mod1FreeElenen=0]",
            suffix,
        )
    }

    @Test
    fun `ilk ornek korunur sonrakiler yazilmaz`() {
        val diagnostics = ChapterAnalysisRepository.CandidateDiagnostics()
        diagnostics.recordExample(candidate(), "tiny", ocrLen = 3, region = false)
        diagnostics.recordExample(candidate(), "diger", ocrLen = 9, region = true)
        assertTrue(diagnostics.ornek!!.contains("elenmeSebebi=tiny"))
        assertTrue(!diagnostics.ornek!!.contains("diger"))
    }
}
