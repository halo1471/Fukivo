package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.max

/**
 * SFX adayı için baloncuk konturunu arayacak geniş pencere (sayfa koordinatı).
 *
 * Analiz kırpımı yalnız %8 padding'li olduğundan geniş/ferah baloncukların
 * konturu bu kırpımın dışında kalır ve bölge doğrulanamaz. SFX kararından önce
 * metin kutusunun çevresinden daha geniş bir bölge okunur: kenar payı kutunun
 * büyük kenarının %90'ı, en az 64 px, en çok 400 px. Pencere sayfaya kenetlenir.
 */
object SfxEnclosureWindow {

    const val PAD_FRACTION = 0.90f
    const val MIN_PAD_PX = 64
    const val MAX_PAD_PX = 400

    fun around(box: BubbleBox, pageWidth: Int, pageHeight: Int): BubbleBox {
        val pageW = pageWidth.coerceAtLeast(1)
        val pageH = pageHeight.coerceAtLeast(1)
        val pad = (max(box.width, box.height) * PAD_FRACTION).toInt()
            .coerceAtLeast(MIN_PAD_PX)
            .coerceAtMost(MAX_PAD_PX)
        val left = (box.left - pad).coerceIn(0, pageW - 1)
        val top = (box.top - pad).coerceIn(0, pageH - 1)
        val right = (box.right + pad).coerceIn(left + 1, pageW)
        val bottom = (box.bottom + pad).coerceIn(top + 1, pageH)
        return BubbleBox.of(left, top, right, bottom)
    }
}
