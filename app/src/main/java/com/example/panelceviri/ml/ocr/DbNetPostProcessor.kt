package com.example.panelceviri.ml.ocr

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.max

/**
 * DBNet olasılık haritasından metin satırı kutuları çıkarır.
 *
 * Eşik 0.3; kontur başına sınırlayıcı kutu 1.5x unclip ile genişletilir;
 * çok küçük (min kenar < 4 px) veya düşük skorlu (< 0.5) konturlar elenir;
 * kalanlar okuma sırasına (üst→alt, aynı satırda sol→sağ) dizilir.
 */
object DbNetPostProcessor {

    data class TextBox(val box: BubbleBox, val score: Float)

    const val THRESHOLD = 0.3f
    const val MIN_SIDE_PX = 4
    const val MIN_BOX_SCORE = 0.5f
    const val UNCLIP_RATIO = 1.5f

    /** OpenCV'li gerçek çıkarım (Android). [prob] [width]x[height] olasılık haritası. */
    fun extract(
        prob: FloatArray,
        width: Int,
        height: Int,
        threshold: Float = THRESHOLD,
    ): List<TextBox> {
        if (width <= 0 || height <= 0 || prob.size < width * height) return emptyList()
        val mat = org.opencv.core.Mat(height, width, org.opencv.core.CvType.CV_32FC1)
        val u8 = org.opencv.core.Mat()
        val binary = org.opencv.core.Mat()
        try {
            mat.put(0, 0, prob.copyOf(width * height))
            // findContours yalnız 8U derinliği destekler: 0..1 olasılık önce 0..255'e ölçeklenir.
            mat.convertTo(u8, org.opencv.core.CvType.CV_8UC1, 255.0, 0.0)
            org.opencv.imgproc.Imgproc.threshold(
                u8, binary, (threshold * 255f).toDouble(), 255.0,
                org.opencv.imgproc.Imgproc.THRESH_BINARY,
            )
            val contours = ArrayList<org.opencv.core.MatOfPoint>()
            val hierarchy = org.opencv.core.Mat()
            try {
                org.opencv.imgproc.Imgproc.findContours(
                    binary, contours, hierarchy,
                    org.opencv.imgproc.Imgproc.RETR_LIST,
                    org.opencv.imgproc.Imgproc.CHAIN_APPROX_SIMPLE,
                )
                val boxes = mutableListOf<TextBox>()
                for (contour in contours) {
                    val rect = org.opencv.imgproc.Imgproc.boundingRect(contour)
                    if (rect.width < MIN_SIDE_PX || rect.height < MIN_SIDE_PX) continue
                    val score = meanScore(prob, width, height, rect)
                    if (score < MIN_BOX_SCORE) continue
                    boxes += TextBox(unclip(rect, width, height), score)
                }
                return boxes.sortedWith(
                    compareBy({ it.box.top }, { it.box.left }),
                )
            } finally {
                hierarchy.release()
                contours.forEach { it.release() }
            }
        } finally {
            binary.release()
            u8.release()
            mat.release()
        }
    }

    /** [rect] içindeki olasılık ortalaması (kutu skoru). */
    fun meanScore(
        prob: FloatArray,
        width: Int,
        height: Int,
        rect: org.opencv.core.Rect,
    ): Float {
        if (rect.width <= 0 || rect.height <= 0) return 0f
        var sum = 0f
        var count = 0
        for (y in rect.y until minOf(rect.y + rect.height, height)) {
            for (x in rect.x until minOf(rect.x + rect.width, width)) {
                sum += prob[y * width + x]
                count += 1
            }
        }
        return if (count == 0) 0f else sum / count
    }

    /**
     * 1.5x unclip: her yöne (kenar uzunluğu * (oran - 1) / 2) genişletir,
     * sayfa sınırına kenetlenir. Saf Kotlin (birim test edilebilir).
     */
    fun unclip(rect: org.opencv.core.Rect, width: Int, height: Int): BubbleBox {
        val padX = max(1, ((rect.width * (UNCLIP_RATIO - 1f)) / 2f).toInt())
        val padY = max(1, ((rect.height * (UNCLIP_RATIO - 1f)) / 2f).toInt())
        return BubbleBox.of(
            rect.x - padX,
            rect.y - padY,
            rect.x + rect.width + padX,
            rect.y + rect.height + padY,
        ).clampTo(width, height)
    }
}
