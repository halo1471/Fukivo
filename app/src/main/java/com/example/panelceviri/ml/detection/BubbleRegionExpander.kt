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
 *
 * [contextFraction] kırpımın kutu çevresine eklenecek pay oranıdır (varsayılan
 * %25). Çağıran geniş bir pencere bitmap'i verdiğinde [USE_FULL_BITMAP] ile
 * pencerenin tamamı kullanılır; böylece ferah baloncukların konturu görünür.
 */
@Singleton
class BubbleRegionExpander @Inject constructor() {

    suspend fun expand(
        bitmap: Bitmap,
        box: BubbleBox,
        contextFraction: Float = DEFAULT_CONTEXT_FRACTION,
    ): BubbleRegion? =
        withContext(Dispatchers.Default) {
            runCatching { expandInternal(bitmap, box, contextFraction) }.getOrNull()
        }

    private fun expandInternal(bitmap: Bitmap, box: BubbleBox, contextFraction: Float): BubbleRegion? {
        if (!ensureOpenCv()) return null
        val cropBox = if (contextFraction < 0f) {
            BubbleBox(0, 0, bitmap.width, bitmap.height)
        } else {
            val padX = (box.width * contextFraction).toInt()
                .coerceAtLeast(if (contextFraction > 0f) 4 else 0)
            val basePadY = (box.height * contextFraction).toInt()
                .coerceAtLeast(if (contextFraction > 0f) 4 else 0)
            // #52: tek satırlı kutularda bağlam penceresini geniş tut
            // (son satır bağlam dışında kalmasın).
            val padY = if (box.height <= box.width) {
                maxOf(basePadY, contextPadYFloor(box.height))
            } else {
                basePadY
            }
            BubbleBox.of(
                box.left - padX,
                box.top - padY,
                box.right + padX,
                box.bottom + padY,
            ).clampTo(bitmap.width, bitmap.height)
        }
        if (cropBox.width < 8 || cropBox.height < 8) return null

        val crop = Bitmap.createBitmap(bitmap, cropBox.left, cropBox.top, cropBox.width, cropBox.height)
        return try {
            val mat = Mat()
            val gray = Mat()
            try {
                Utils.bitmapToMat(crop, mat)
                Imgproc.cvtColor(mat, gray, Imgproc.COLOR_RGBA2GRAY)
                val centerLocal = Point(
                    (box.centerX - cropBox.left).toDouble(),
                    (box.centerY - cropBox.top).toDouble(),
                )
                // Otsu açık gri zeminlerde sabit eşikten daha güvenilir; sabit eşik
                // yalnız Otsu geçerli kontur bulamazsa denenir.
                var chosen: MatOfPoint? = null
                for (useOtsu in listOf(true, false)) {
                    val binary = Mat()
                    try {
                        if (useOtsu) {
                            Imgproc.threshold(
                                gray, binary, 0.0, 255.0,
                                Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU,
                            )
                        } else {
                            Imgproc.threshold(
                                gray, binary, FIXED_BINARY_THRESHOLD, 255.0, Imgproc.THRESH_BINARY,
                            )
                        }
                        chosen = bestContour(binary, centerLocal, cropBox, box)
                    } finally {
                        binary.release()
                    }
                    if (chosen != null) break
                }
                val contour = chosen ?: return null
                val rect: Rect = Imgproc.boundingRect(contour)
                val whiteOutline = hasWhiteOutlineOverArtwork(gray, rect)
                val points = contour.toArray().map { point ->
                    (point.x + cropBox.left).toInt() to (point.y + cropBox.top).toInt()
                }
                if (points.size < 8) null else BubbleRegion(points, whiteOutline)
            } finally {
                gray.release()
                mat.release()
            }
        } finally {
            recycleDerivedCrop(crop, bitmap)
        }
    }

    /**
     * Yalnız bu fonksiyonun türettiği kırpımı bırakır; çağıranın sahip olduğu
     * [source] asla recycle edilmez (Android tam bölgede aynı örneği döndürebilir).
     */
    internal fun recycleDerivedCrop(crop: Bitmap?, source: Bitmap) {
        if (crop != null && crop !== source && !crop.isRecycled) crop.recycle()
    }

    private fun bestContour(
        binary: Mat,
        centerLocal: Point,
        cropBox: BubbleBox,
        box: BubbleBox,
    ): MatOfPoint? {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        try {
            Imgproc.findContours(
                binary, contours, hierarchy,
                Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE,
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
            return best
        } finally {
            hierarchy.release()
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
        const val FIXED_BINARY_THRESHOLD = 190.0
        const val DEFAULT_CONTEXT_FRACTION = 0.25f

        /** #52 tek satır bağlam penceresi tabanı: max(h * 0.60, 90px). */
        fun contextPadYFloor(boxHeight: Int): Int =
            maxOf((boxHeight * 0.60f).toInt(), 90)

        /** Geniş pencere çağrısı: verilen bitmap'in tamamı bağlamdır. */
        const val USE_FULL_BITMAP = -1f

        @Volatile
        private var openCvReady: Boolean? = null

        fun ensureOpenCv(): Boolean {
            openCvReady?.let { return it }
            // OpenCV 4.9+: initDebug() kaldırıldı, initLocal() gerekir (geriye dönük emniyetli).
            val ready = runCatching {
                org.opencv.android.OpenCVLoader.initLocal() ||
                    org.opencv.android.OpenCVLoader.initDebug()
            }.getOrDefault(false)
            openCvReady = ready
            return ready
        }
    }
}

/** Saf kontur doğrulama ölçütleri (birim test edilebilir çekirdek). */
object ContourVerification {

    /** Kontur dolgu oranı alt sınırı (dikenli/oyuklu baloncuklar için). */
    const val MIN_CONTOUR_RATIO = 0.40
    const val MAX_CONTOUR_RATIO = 0.98

    /** Kontur alanı metin kutusundan en az bu kadar büyük olmalı. */
    const val MIN_BOX_COVERAGE = 0.60

    /** Metin kutusunun kontur sınırlayıcısı tarafından kapsanma oranı. */
    const val TEXT_BOX_CONTAINMENT = 0.85

    fun verifyClosedBubbleContour(
        contourArea: Double,
        centerInside: Boolean,
        textBoxCovered: Boolean,
        boundingBoxArea: Double,
        boxArea: Double,
    ): Boolean {
        if (contourArea <= 0.0 || boundingBoxArea <= 0.0 || boxArea <= 0.0) return false
        if (!centerInside || !textBoxCovered) return false
        val contourRatio = contourArea / boundingBoxArea
        // Oval/daire/dikenli kontur dolgu oranı kabaca 0.40..0.98 arasındadır.
        if (contourRatio !in MIN_CONTOUR_RATIO..MAX_CONTOUR_RATIO) return false
        // Dikdörtgen + metin kutusuna göre devasa kontur baloncuk değil
        // tahta/çerçeve sınırıdır (kafe menüsü gibi dekor yüzeyleri).
        if (contourRatio > 0.95 && contourArea / boxArea > 4.0) return false
        // Geniş baloncukta kontur alanı metin kutusunun çok üstünde olabilir;
        // bu yüzden yalnız alt sınır vardır (üst sınır ferah baloncuğu eliyordu).
        return contourArea / boxArea >= MIN_BOX_COVERAGE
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
        // Metin kutusu (kırpım koordinatına çevrilir) konturun sınırlayıcı
        // dikdörtgeni tarafından yeterince kapsanmalı: baloncuk metni içine alır.
        val localLeft = (box.left - cropBox.left).toDouble()
        val localTop = (box.top - cropBox.top).toDouble()
        val localRight = (box.right - cropBox.left).toDouble()
        val localBottom = (box.bottom - cropBox.top).toDouble()
        val coveredWidth = (minOf(rect.x + rect.width.toDouble(), localRight) -
            maxOf(rect.x.toDouble(), localLeft)).coerceAtLeast(0.0)
        val coveredHeight = (minOf(rect.y + rect.height.toDouble(), localBottom) -
            maxOf(rect.y.toDouble(), localTop)).coerceAtLeast(0.0)
        val textBoxArea = box.area.toDouble()
        val containment = if (textBoxArea > 0.0) coveredWidth * coveredHeight / textBoxArea else 0.0
        return verifyClosedBubbleContour(
            contourArea = contourArea,
            centerInside = inside,
            textBoxCovered = containment >= TEXT_BOX_CONTAINMENT,
            boundingBoxArea = boundingArea,
            boxArea = textBoxArea,
        )
    }
}
