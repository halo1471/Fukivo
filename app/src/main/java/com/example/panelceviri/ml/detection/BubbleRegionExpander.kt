package com.example.panelceviri.ml.detection

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.BubbleBox
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/** Doğrulanan baloncuk konturu (bitmap koordinatlarında noktalar). */
data class BubbleRegion(
    val points: List<Pair<Int, Int>>,
    val hasWhiteOutline: Boolean,
)

/**
 * Kapalı baloncuk konturunu doğrular ve konturun üzerinden akan beyaz
 * dış hattı kontrol eder. OpenCV başlatılamazsa/başarısızsa null döner;
 * çağıran taraf `hasBubbleRegion = false` ile ilerler.
 */
@Singleton
class BubbleRegionExpander @Inject constructor() {

    suspend fun expand(bitmap: Bitmap, box: BubbleBox): BubbleRegion? =
        withContext(Dispatchers.Default) {
            runCatching { expandInternal(bitmap, box) }.getOrNull()
        }

    private fun expandInternal(bitmap: Bitmap, box: BubbleBox): BubbleRegion? {
        if (!ensureOpenCv()) return null
        val padX = (box.width * 0.25f).toInt().coerceAtLeast(4)
        val padY = (box.height * 0.25f).toInt().coerceAtLeast(4)
        val cropBox = BubbleBox.of(
            box.left - padX,
            box.top - padY,
            box.right + padX,
            box.bottom + padY,
        ).clampTo(bitmap.width, bitmap.height)
        if (cropBox.width < 8 || cropBox.height < 8) return null

        val crop = Bitmap.createBitmap(bitmap, cropBox.left, cropBox.top, cropBox.width, cropBox.height)
        return try {
            val mat = Mat()
            Utils.bitmapToMat(crop, mat)
            val gray = Mat()
            Imgproc.cvtColor(mat, gray, Imgproc.COLOR_RGBA2GRAY)
            val binary = Mat()
            Imgproc.threshold(gray, binary, 190.0, 255.0, Imgproc.THRESH_BINARY)
            val contours = ArrayList<MatOfPoint>()
            val hierarchy = Mat()
            Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

            val centerLocal = Point(
                (box.centerX - cropBox.left).toDouble(),
                (box.centerY - cropBox.top).toDouble(),
            )
            var best: MatOfPoint? = null
            var bestArea = 0.0
            for (contour in contours) {
                val area = Imgproc.contourArea(contour)
                if (area <= bestArea) continue
                if (!ContourVerification.verifyClosedBubbleContour(area, contour, centerLocal, cropBox, box)) {
                    continue
                }
                best = contour
                bestArea = area
            }
            val chosen = best ?: return null
            val rect: Rect = Imgproc.boundingRect(chosen)
            val whiteOutline = hasWhiteOutlineOverArtwork(gray, rect)
            val points = chosen.toArray().map { point ->
                (point.x + cropBox.left).toInt() to (point.y + cropBox.top).toInt()
            }
            if (points.size < 8) null else BubbleRegion(points, whiteOutline)
        } finally {
            crop.recycle()
        }
    }

    /** Kontur çevresindeki halka çoğunlukla beyazsa dış hat vardır. */
    private fun hasWhiteOutlineOverArtwork(gray: Mat, rect: Rect): Boolean {
        val ring = Mat(
            gray,
            Rect(
                rect.x.coerceAtLeast(0),
                rect.y.coerceAtLeast(0),
                rect.width.coerceAtLeast(1),
                rect.height.coerceAtLeast(1),
            ),
        )
        val mean = Core.mean(ring)
        return mean.`val`[0] >= WHITE_OUTLINE_MEAN
    }

    companion object {
        const val WHITE_OUTLINE_MEAN = 165.0

        @Volatile
        private var openCvReady: Boolean? = null

        fun ensureOpenCv(): Boolean {
            openCvReady?.let { return it }
            val ready = runCatching { OpenCVLoader.initDebug() }.getOrDefault(false)
            openCvReady = ready
            return ready
        }
    }
}

/** Saf kontur doğrulama ölçütleri (birim test edilebilir çekirdek). */
object ContourVerification {

    fun verifyClosedBubbleContour(
        contourArea: Double,
        centerInside: Boolean,
        boundingBoxArea: Double,
        boxArea: Double,
    ): Boolean {
        if (contourArea <= 0.0 || boundingBoxArea <= 0.0 || boxArea <= 0.0) return false
        if (!centerInside) return false
        val contourRatio = contourArea / boundingBoxArea
        // Oval/daire kontur dolgu oranı kabaca 0.55..0.95 arasındadır.
        if (contourRatio !in 0.45..0.98) return false
        val coverage = contourArea / boxArea
        return coverage in 0.6..2.5
    }

    fun verifyClosedBubbleContour(
        contourArea: Double,
        contour: MatOfPoint,
        center: Point,
        cropBox: BubbleBox,
        box: BubbleBox,
    ): Boolean {
        if (contour.empty()) return false
        val rect = Imgproc.boundingRect(contour)
        val inside = center.x in rect.x.toDouble()..(rect.x + rect.width).toDouble() &&
            center.y in rect.y.toDouble()..(rect.y + rect.height).toDouble()
        val boundingArea = rect.width.toDouble() * rect.height.toDouble()
        // Kontur kırpma kenarına yapışık olmamalı (kesik kontur = kapalı değil).
        val touchesCropEdge = rect.x <= 1 || rect.y <= 1 ||
            rect.x + rect.width >= cropBox.width - 1 ||
            rect.y + rect.height >= cropBox.height - 1
        if (touchesCropEdge) return false
        return verifyClosedBubbleContour(contourArea, inside, boundingArea, box.area.toDouble())
    }
}
