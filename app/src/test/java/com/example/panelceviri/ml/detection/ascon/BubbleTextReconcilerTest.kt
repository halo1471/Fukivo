package com.example.panelceviri.ml.detection.ascon

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionRegion
import com.example.panelceviri.domain.analysis.DetectionRegionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ascon sınıf uzlaştırıcısı: baloncuk içindeki `text_bubble` yutulur, ayrı
 * anlatı kutuları korunur; `text_free` varsayılan kapalıdır (kullanıcı
 * şikâyeti: baloncuk dışı gereksiz algılama).
 */
class BubbleTextReconcilerTest {

    private fun region(
        box: BubbleBox,
        kind: DetectionRegionKind,
        score: Float = 0.9f,
    ) = DetectionRegion(box, kind, score)

    @Test
    fun `baloncuk icindeki text_bubble sikisi tercih edilir`() {
        // Geniş bubble (dış siyah çerçeve dahil) yerine sıkı text_bubble kutusu
        // kullanılır; kapalı baloncuk bilgisi enclosedByBubble ile korunur.
        val bubble = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE, 0.8f)
        val textBubble = region(BubbleBox(10, 10, 90, 90), DetectionRegionKind.TEXT_BUBBLE, 0.9f)
        val result = BubbleTextReconciler.reconcile(listOf(bubble, textBubble))
        assertEquals(1, result.size)
        assertEquals(DetectionRegionKind.TEXT_BUBBLE, result[0].kind)
        assertEquals(BubbleBox(10, 10, 90, 90), result[0].box)
        assertTrue(result[0].enclosedByBubble)
        assertEquals(0.9f, result[0].score, 0.0001f)
    }

    @Test
    fun `kismen kapsanan text_bubble ayri kalir`() {
        val bubble = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE)
        val partial = region(BubbleBox(60, 10, 160, 90), DetectionRegionKind.TEXT_BUBBLE)
        val result = BubbleTextReconciler.reconcile(listOf(bubble, partial))
        assertEquals(2, result.size)
        assertTrue(result.any { it.kind == DetectionRegionKind.BUBBLE })
        assertTrue(result.any { it.kind == DetectionRegionKind.TEXT_BUBBLE && !it.enclosedByBubble })
    }

    @Test
    fun `baloncuk disindaki text_bubble anlati kutusu olarak kalir`() {
        val bubble = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE)
        val caption = region(BubbleBox(200, 200, 320, 260), DetectionRegionKind.TEXT_BUBBLE)
        val result = BubbleTextReconciler.reconcile(listOf(bubble, caption))
        assertEquals(2, result.size)
        assertTrue(result.any { it.kind == DetectionRegionKind.TEXT_BUBBLE })
    }

    @Test
    fun `text_free varsayilan kapali`() {
        val bubble = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE)
        val free = region(BubbleBox(300, 0, 400, 60), DetectionRegionKind.TEXT_FREE)
        val result = BubbleTextReconciler.reconcile(listOf(bubble, free))
        assertEquals(1, result.size)
        assertEquals(DetectionRegionKind.BUBBLE, result[0].kind)
    }

    @Test
    fun `text_free ayar acikken tutulur`() {
        val bubble = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE)
        val free = region(BubbleBox(300, 0, 400, 60), DetectionRegionKind.TEXT_FREE)
        val result = BubbleTextReconciler.reconcile(listOf(bubble, free), includeTextFree = true)
        assertEquals(2, result.size)
        assertTrue(result.any { it.kind == DetectionRegionKind.TEXT_FREE })
    }

    @Test
    fun `cok yuksek IoU lu iki baloncuk birlestirilir`() {
        val first = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE, 0.9f)
        val second = region(BubbleBox(2, 2, 102, 102), DetectionRegionKind.BUBBLE, 0.8f)
        val result = BubbleTextReconciler.reconcile(listOf(first, second))
        assertEquals(1, result.size)
        assertEquals(0.9f, result[0].score, 0.0001f)
        assertEquals(BubbleBox(0, 0, 102, 102), result[0].box)
    }

    @Test
    fun `zayif ortusen iki baloncuk ayri kalir`() {
        val first = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE)
        val second = region(BubbleBox(60, 0, 160, 100), DetectionRegionKind.BUBBLE)
        assertEquals(2, BubbleTextReconciler.reconcile(listOf(first, second)).size)
    }

    @Test
    fun `bos girdi bos liste`() {
        assertTrue(BubbleTextReconciler.reconcile(emptyList()).isEmpty())
    }

    @Test
    fun `sonuc skora gore azalan ve baloncuklar basta`() {
        val bubble = region(BubbleBox(0, 0, 100, 100), DetectionRegionKind.BUBBLE, 0.5f)
        val caption = region(BubbleBox(200, 0, 300, 60), DetectionRegionKind.TEXT_BUBBLE, 0.95f)
        val result = BubbleTextReconciler.reconcile(listOf(caption, bubble))
        assertEquals(DetectionRegionKind.BUBBLE, result.first().kind)
    }
}
