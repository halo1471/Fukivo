package com.example.panelceviri.domain.analysis

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Foto 3 koruması: bölge kanıtsız küçük + metni zayıf kutular elenir;
 * beyaz baloncuk içindeki kısa diyaloglar ("OH.", "NO!", "?") bölge
 * kanıtıyla kesinlikle korunur.
 */
class DetectionPolicyTinyBoxTest {

    private fun box(width: Int, height: Int) = BubbleBox.of(0, 0, width, height)

    @Test
    fun `beyaz baloncuk kisa diyaloglari korunur`() {
        // Bölge kanıtı var: metin kısa olsa da elenmez.
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(30, 18), hasBubbleRegion = true, ocrText = "OH."))
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(30, 18), hasBubbleRegion = true, ocrText = "NO!"))
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(24, 20), hasBubbleRegion = true, ocrText = "?"))
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(30, 18), hasBubbleRegion = true, ocrText = ""))
    }

    @Test
    fun `bolgesiz ve metni zayif kucuk kutular elenir`() {
        assertTrue(DetectionPolicy.isTinyImplausibleBox(box(40, 20), hasBubbleRegion = false, ocrText = ""))
        assertTrue(DetectionPolicy.isTinyImplausibleBox(box(40, 20), hasBubbleRegion = false, ocrText = null))
        assertTrue(DetectionPolicy.isTinyImplausibleBox(box(40, 20), hasBubbleRegion = false, ocrText = "rn"))
        assertTrue(DetectionPolicy.isTinyImplausibleBox(box(40, 20), hasBubbleRegion = false, ocrText = "??"))
    }

    @Test
    fun `bolgesiz ama metni makul kucuk kutu korunur`() {
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(40, 20), hasBubbleRegion = false, ocrText = "HELLO"))
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(40, 20), hasBubbleRegion = false, ocrText = "WAIT."))
    }

    @Test
    fun `buyuk kutu hicbir zaman kucuk sayılmaz`() {
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(200, 80), hasBubbleRegion = false, ocrText = ""))
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(47, 80), hasBubbleRegion = false, ocrText = "rn"))
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(200, 23), hasBubbleRegion = false, ocrText = "rn"))
    }

    @Test
    fun `tur1 bolgesiz kisa mesru satirlar korunur`() {
        // "MY CARD." (7 harf) ve "OH." (2 harf, harf orani yeterli) elenmez.
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(44, 20), hasBubbleRegion = false, ocrText = "MY CARD."))
        assertFalse(DetectionPolicy.isTinyImplausibleBox(box(30, 18), hasBubbleRegion = false, ocrText = "OH."))
        assertTrue(DetectionPolicy.isTinyImplausibleBox(box(30, 18), hasBubbleRegion = false, ocrText = "I?"))
        assertTrue(DetectionPolicy.isTinyImplausibleBox(box(30, 18), hasBubbleRegion = false, ocrText = "O?"))
    }
}
