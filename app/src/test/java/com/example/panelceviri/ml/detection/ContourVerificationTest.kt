package com.example.panelceviri.ml.detection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ContourVerification] saf ölçütleri: ferah/dikenli kapalı baloncuk kutuyu
 * kapsıyorsa kabul, kapsamıyor ya da kontur ince/kesikse red.
 */
class ContourVerificationTest {

    @Test
    fun `genis dikenli kapali kontur kutuyu kapsiyorsa kabul`() {
        // Dikenli/ferah baloncuk: kontur alanı metin kutusunun 4.2 katı.
        assertTrue(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 4200.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 10_000.0,
                boxArea = 1000.0,
            ),
        )
    }

    @Test
    fun `kutuyu kapsamayan kontur red`() {
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 4200.0,
                centerInside = true,
                textBoxCovered = false,
                boundingBoxArea = 10_000.0,
                boxArea = 1000.0,
            ),
        )
    }

    @Test
    fun `ince cizgi konturu dolgu oranindan red`() {
        // Dolgu oranı 0.30: tek çizgi, baloncuk zemini değil.
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 3000.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 10_000.0,
                boxArea = 1000.0,
            ),
        )
    }

    @Test
    fun `merkez kontur disindaysa red`() {
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 5000.0,
                centerInside = false,
                textBoxCovered = true,
                boundingBoxArea = 10_000.0,
                boxArea = 1000.0,
            ),
        )
    }

    @Test
    fun `kontur metin kutusundan kucukse red`() {
        // Kapsama 0.5: kontur metni içine almıyor.
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 500.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 1000.0,
                boxArea = 1000.0,
            ),
        )
    }

    @Test
    fun `dolgu orani alt sinirinda kabul edilir`() {
        assertTrue(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 4000.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 10_000.0,
                boxArea = 1000.0,
            ),
        )
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 3900.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 10_000.0,
                boxArea = 1000.0,
            ),
        )
    }

    @Test
    fun `dikdortgen ve metne gore devasa kontur baloncuk sayilmaz`() {
        // Kafe menü tahtası çerçevesi: oran 0.97, alan kutunun 6 katı.
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 60_000.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 61_856.0,
                boxArea = 10_000.0,
            ),
        )
        // Ferah oval baloncuk: oran 0.70, alan kutunun 8 katı -> kabul.
        assertTrue(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 80_000.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 114_286.0,
                boxArea = 10_000.0,
            ),
        )
    }

    @Test
    fun `sifir ya da negatif alanlar red`() {
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 0.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 10_000.0,
                boxArea = 1000.0,
            ),
        )
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 1000.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 0.0,
                boxArea = 1000.0,
            ),
        )
    }
}
