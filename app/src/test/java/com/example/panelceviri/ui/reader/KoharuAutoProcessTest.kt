package com.example.panelceviri.ui.reader

import com.example.panelceviri.data.analysis.KOHARU_BRIDGE_DETECTOR_NAME
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.PageAnalysisResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KoharuAutoProcessTest {

    private fun bubble(
        id: String = "b1",
        translatedText: String? = null,
        isManual: Boolean = false,
        isTranslationManual: Boolean = false,
        translateOverride: String? = null,
        isIgnored: Boolean = false,
    ) = DetectedBubble(
        id = id,
        chapterId = 1L,
        pagePath = PAGE,
        pageIndex = 0,
        box = BubbleBox(0, 0, 10, 10),
        type = BubbleType.BUBBLE,
        detectionSource = DetectionSource.ONNX,
        isManual = isManual,
        isTranslationManual = isTranslationManual,
        translateOverride = translateOverride,
        translatedText = translatedText,
        isIgnored = isIgnored,
    )

    private fun shouldAutoProcess(
        pagePath: String = PAGE,
        pageState: ReaderPageState = ReaderPageState.READY,
        bubbles: List<DetectedBubble> = emptyList(),
        hasFullRendered: Boolean = false,
        hasCleanPage: Boolean = false,
        fullPipeline: Boolean = true,
        inFlightPages: Set<String> = emptySet(),
        autoCompletedPages: Set<String> = emptySet(),
    ): Boolean = shouldAutoProcessKoharuPage(
        pagePath = pagePath,
        pageState = pageState,
        bubbles = bubbles,
        hasFullRendered = hasFullRendered,
        hasCleanPage = hasCleanPage,
        fullPipeline = fullPipeline,
        inFlightPages = inFlightPages,
        autoCompletedPages = autoCompletedPages,
    )

    @Test
    fun `tam render onbellekte varken sayfa tekrar gonderilmez`() {
        assertFalse(shouldAutoProcess(hasFullRendered = true))
    }

    @Test
    fun `zaten cevrilmis baloncuk varken sayfa tekrar gonderilmez`() {
        assertFalse(shouldAutoProcess(bubbles = listOf(bubble(translatedText = "Merhaba"))))
        assertFalse(shouldAutoProcess(bubbles = listOf(bubble(translateOverride = "Merhaba"))))
    }

    @Test
    fun `manuel duzenlenmis baloncuk varken sayfa tekrar gonderilmez`() {
        assertFalse(shouldAutoProcess(bubbles = listOf(bubble(isManual = true))))
        assertFalse(shouldAutoProcess(bubbles = listOf(bubble(isTranslationManual = true))))
    }

    @Test
    fun `sifir baloncuklu oturumda tamamlanmis sayfa tekrar gonderilmez`() {
        assertFalse(
            shouldAutoProcess(
                bubbles = emptyList(),
                autoCompletedPages = setOf(PAGE),
            ),
        )
    }

    @Test
    fun `ucusta olan sayfa tekrar gonderilmez`() {
        assertFalse(shouldAutoProcess(inFlightPages = setOf(PAGE)))
    }

    @Test
    fun `temiz modda zaten algilanmis sayfa tekrar gonderilmez`() {
        assertFalse(
            shouldAutoProcess(
                bubbles = listOf(bubble()),
                fullPipeline = false,
            ),
        )
        assertFalse(
            shouldAutoProcess(
                bubbles = emptyList(),
                hasCleanPage = true,
                fullPipeline = false,
            ),
        )
    }

    @Test
    fun `yoksayilmis cevrilmis baloncuk sayfayi engellemez`() {
        assertTrue(
            shouldAutoProcess(
                bubbles = listOf(bubble(translatedText = "Merhaba", isIgnored = true)),
            ),
        )
    }

    @Test
    fun `hic islenmemis sayfa otomatik islenir`() {
        assertTrue(shouldAutoProcess())
        assertTrue(shouldAutoProcess(bubbles = listOf(bubble())))
    }

    @Test
    fun `pc ulasilamazsa tamamlanmis sayilmaz basarili sonuc sifir baloncukla bile sayilir`() {
        val completed = mutableSetOf<String>()
        val offline = PageAnalysisResult(
            chapterId = 1L,
            pagePath = PAGE,
            pageIndex = 0,
            detectorName = "ML Kit (yedek)",
            durationMs = 1L,
            bubbles = emptyList(),
        )
        assertFalse(recordAutoKoharuPageIfSuccess(completed, PAGE, offline))
        assertFalse(PAGE in completed)

        val bridgeResult = PageAnalysisResult(
            chapterId = 1L,
            pagePath = PAGE,
            pageIndex = 0,
            detectorName = KOHARU_BRIDGE_DETECTOR_NAME,
            durationMs = 1L,
            bubbles = emptyList(),
        )
        assertTrue(recordAutoKoharuPageIfSuccess(completed, PAGE, bridgeResult))
        assertTrue(PAGE in completed)
    }

    @Test
    fun `pc ulasilamazsa null sonuc tamamlanmis sayilmaz`() {
        val completed = mutableSetOf<String>()
        assertFalse(recordAutoKoharuPageIfSuccess(completed, PAGE, null))
        assertFalse(PAGE in completed)
    }

    private companion object {
        const val PAGE = "page.png"
    }
}
