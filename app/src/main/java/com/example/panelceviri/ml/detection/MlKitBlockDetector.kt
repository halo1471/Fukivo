package com.example.panelceviri.ml.detection

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionPolicy
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.SourceLang
import com.example.panelceviri.ml.ocr.MlKitRecognizers
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ML Kit tabanlı yedek dedektör ve kurtarma kaynağı.
 *
 * Satırlar, [BlockMerger] ile `dy <= 1.45 * avgLineHeight` kuralı ve tam
 * genişlik sürekli çizgi bariyeriyle (parlaklık taraması) bloklara
 * birleştirilir. [detectionSource] primary yedekte FALLBACK, ONNX yanında
 * kurtarma olarak kullanıldığında MLKIT_RESCUE olur.
 *
 * Recognizer'lar örnek yaşamı boyunca yeniden kullanılır; iş bitince [close].
 */
class MlKitBlockDetector(
    private val sourceLang: SourceLang,
    private val detectionSource: DetectionSource = DetectionSource.FALLBACK,
    private val syntheticScore: Float = DEFAULT_FALLBACK_SCORE,
) : BubbleDetector {

    override val name: String =
        if (detectionSource == DetectionSource.MLKIT_RESCUE) "ML Kit (kurtarma)" else "ML Kit (yedek)"

    private val recognizers = ConcurrentHashMap<SourceLang, TextRecognizer>()

    override suspend fun info(): DetectorInfo = DetectorInfo(
        name = name,
        modelAvailable = false,
        classLabels = emptyList(),
        inputWidth = 0,
        inputHeight = 0,
    )

    override suspend fun detect(bitmap: Bitmap): List<RawDetection> =
        withContext(Dispatchers.Default) {
            val visionText = recognizeBest(bitmap) ?: return@withContext emptyList()
            val lines = mutableListOf<TextLineBox>()
            for ((blockIndex, block) in visionText.textBlocks.withIndex()) {
                for (line in block.lines) {
                    val rect = line.boundingBox ?: continue
                    var text = line.text.trim()
                    if (text.isEmpty()) continue
                    val angle = runCatching { line.angle }.getOrDefault(0f)
                    // #54: eğik metinde (|angle| >= 12°) deskew OCR dene.
                    if (kotlin.math.abs(angle) >= DESKEW_MIN_ANGLE_DEG) {
                        deskewedLineText(bitmap, rect, angle)?.let { deskewed ->
                            if (DetectionPolicy.letterRatio(deskewed) >
                                DetectionPolicy.letterRatio(text)
                            ) {
                                text = deskewed
                            }
                        }
                    }
                    lines += TextLineBox(
                        text = text,
                        box = BubbleBox.of(rect.left, rect.top, rect.right, bottom = rect.bottom),
                        angleDeg = angle,
                        blockIndex = blockIndex,
                    )
                }
            }
            if (lines.isEmpty()) return@withContext emptyList()
            val barriers = computeLineBarriers(bitmap)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val withBg = lines.map { line ->
                val stats = sampleRingBackground(pixels, bitmap.width, bitmap.height, line.box)
                if (stats == null) line else line.copy(
                    bgLum = stats.lum,
                    bgVariance = stats.variance,
                    bgSaturation = stats.saturation,
                    fgSaturation = sampleForegroundSaturation(
                        pixels, bitmap.width, bitmap.height, line.box, stats.lum,
                    ),
                )
            }
            val merged = BlockMerger.merge(
                lines = withBg,
                barrierY = barriers,
                barrierBetween = { upper, lower ->
                    val bgLum = ((upper.bgLum ?: 128f) + (lower.bgLum ?: 128f)) / 2f
                    raysFormBarrier(
                        sampleLum = { x, y -> luminanceOf(pixels[y * bitmap.width + x]) },
                        width = bitmap.width,
                        height = bitmap.height,
                        upper = upper.box,
                        lower = lower.box,
                        bgLum = bgLum,
                    )
                },
            )
            merged.mapNotNull { block ->
                if (block.box.width < MIN_WIDTH_PX || block.box.height < MIN_HEIGHT_PX) {
                    android.util.Log.d("MlKitBlock", "satır elendi (boyut): ${block.box} '${block.text}'")
                    return@mapNotNull null
                }
                if (DetectionPolicy.letterRatio(block.text) < MIN_LETTER_RATIO) {
                    android.util.Log.d("MlKitBlock", "satır elendi (harf-oranı): ${block.box} '${block.text}'")
                    return@mapNotNull null
                }
                RawDetection(
                    box = block.box,
                    type = com.example.panelceviri.domain.analysis.BubbleType.FREE_TEXT,
                    detectionSource = detectionSource,
                    score = syntheticScore,
                    textHint = block.text,
                    maxLineAngleDeg = block.maxAngleDeg,
                    maxLineHeightPx = block.maxLineHeightPx,
                    bgLum = block.bgLum,
                    bgVariance = block.bgVariance,
                    bgSaturation = block.bgSaturation,
                    fgSaturation = block.fgSaturation,
                )
            }
        }

    private suspend fun recognizeBest(bitmap: Bitmap): Text? =
        if (sourceLang == SourceLang.AUTO) {
            val latin = MlKitRecognizers.process(recognizerFor(SourceLang.LATIN), bitmap)
            if (latin != null && latin.text.isNotBlank() &&
                DetectionPolicy.latinLetterRatio(latin.text) >= DetectionPolicy.LATIN_LETTER_RATIO_THRESHOLD
            ) {
                // Latin baskınken CJK'ya kayma.
                latin
            } else {
                var best: Text? = latin
                for (script in listOf(SourceLang.KOREAN, SourceLang.JAPANESE, SourceLang.CHINESE)) {
                    val candidate = MlKitRecognizers.process(recognizerFor(script), bitmap)
                    if (candidate != null && (best == null || candidate.text.length > best.text.length)) {
                        best = candidate
                    }
                    if (!candidate?.text.isNullOrBlank()) break
                }
                best
            }
        } else {
            MlKitRecognizers.process(recognizerFor(sourceLang), bitmap)
        }

    private fun recognizerFor(lang: SourceLang): TextRecognizer =
        recognizers.computeIfAbsent(lang) { MlKitRecognizers.create(it) }

    /** Eğik satır kırpımını düzleştirip yeniden tanır; sonuç yoksa null. */
    private suspend fun deskewedLineText(
        bitmap: Bitmap,
        rect: Rect,
        angleDeg: Float,
    ): String? {
        val padX = (rect.width() * 0.3f).toInt().coerceAtLeast(8)
        val padY = (rect.height() * 0.6f).toInt().coerceAtLeast(8)
        val left = (rect.left - padX).coerceAtLeast(0)
        val top = (rect.top - padY).coerceAtLeast(0)
        val right = (rect.right + padX).coerceAtMost(bitmap.width)
        val bottom = (rect.bottom + padY).coerceAtMost(bitmap.height)
        if (right - left < 8 || bottom - top < 8) return null
        val crop = runCatching { Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top) }
            .getOrNull() ?: return null
        val matrix = Matrix().apply {
            postRotate(-angleDeg, crop.width / 2f, crop.height / 2f)
        }
        val rotated = runCatching {
            Bitmap.createBitmap(crop, 0, 0, crop.width, crop.height, matrix, true)
        }.getOrNull()
        crop.recycle()
        val target = rotated ?: return null
        return try {
            val lang = if (sourceLang == SourceLang.AUTO) SourceLang.LATIN else sourceLang
            val vision = MlKitRecognizers.process(recognizerFor(lang), target)
            vision?.textBlocks
                ?.flatMap { it.lines }
                ?.maxByOrNull { DetectionPolicy.letterRatio(it.text) }
                ?.text
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } finally {
            target.recycle()
        }
    }

    fun close() {
        recognizers.values.forEach { runCatching { it.close() } }
        recognizers.clear()
    }

    companion object {
        const val DEFAULT_FALLBACK_SCORE = 0.90f
        const val DESKEW_MIN_ANGLE_DEG = 12f
        const val RESCUE_SCORE = 0.25f
        const val MIN_WIDTH_PX = 12
        const val MIN_HEIGHT_PX = 8
        const val MIN_LETTER_RATIO = 0.30f

        /**
         * Sürekli çizgi bariyeri: satır boyunca örneklenen piksellerin tamamına
         * yakını parlaksa (panel ayırıcı beyaz çizgi gibi) o y koordinatı bariyerdir.
         * Arka plan parlaklığına duyarlıdır: koyu sayfada beyaz çizgi yine yakalanır.
         */
        fun computeLineBarriers(bitmap: Bitmap): List<Int> {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return emptyList()
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val stepX = maxOf(1, width / 120)
            val barriers = mutableListOf<Int>()
            var runStart = -1
            var runLength = 0
            fun flushRun(endY: Int) {
                if (runLength >= 2 && runStart >= 0) {
                    barriers += (runStart + endY) / 2
                }
                runStart = -1
                runLength = 0
            }
            for (y in 0 until height) {
                var bright = 0
                var sampled = 0
                var x = 0
                while (x < width) {
                    val pixel = pixels[y * width + x]
                    val luminance = 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) +
                        0.114 * Color.blue(pixel)
                    if (luminance > BRIGHT_THRESHOLD) bright++
                    sampled++
                    x += stepX
                }
                val isLine = sampled > 0 && bright.toFloat() / sampled.toFloat() >= 0.98f
                if (isLine) {
                    if (runStart < 0) runStart = y
                    runLength++
                } else if (runLength > 0) {
                    flushRun(y - 1)
                }
            }
            if (runLength > 0) flushRun(height - 1)
            return barriers
        }

        const val BRIGHT_THRESHOLD = 235.0

        const val LIGHT_BG_BARRIER_DROP = 60f
        const val DARK_BG_BARRIER_RISE = 70f
        const val RAY_BLOCK_FRACTION = 0.60f
        const val RAYS_TO_BARRIER = 7

        fun luminanceOf(pixel: Int): Float =
            0.299f * Color.red(pixel) + 0.587f * Color.green(pixel) + 0.114f * Color.blue(pixel)

        /**
         * Kutu içi baskın zemin özeti (medyan lum/varyans/doygunluk).
         * FREE_TEXT adaylarının BUBBLE'a güvenli yükseltme kapısında kullanılır:
         * yalnız düz açık baloncuk zemini (lum>=165, varyans<55, sat<0.25) geçer.
         */
        fun dominantInside(
            pixels: IntArray,
            width: Int,
            height: Int,
            box: BubbleBox,
        ): BgStats? {
            if (width <= 0 || height <= 0 || pixels.size < width * height) return null
            val x0 = box.left.coerceIn(0, width - 1)
            val x1 = box.right.coerceIn(x0 + 1, width)
            val y0 = box.top.coerceIn(0, height - 1)
            val y1 = box.bottom.coerceIn(y0 + 1, height)
            if (x1 <= x0 || y1 <= y0) return null
            val lums = mutableListOf<Float>()
            val sats = mutableListOf<Float>()
            for (y in y0 until y1 step 2) {
                for (x in x0 until x1 step 2) {
                    val pixel = pixels[y * width + x]
                    lums += luminanceOf(pixel)
                    val r = Color.red(pixel).toFloat()
                    val g = Color.green(pixel).toFloat()
                    val b = Color.blue(pixel).toFloat()
                    val maxC = maxOf(r, g, b)
                    sats += if (maxC > 1f) (maxC - minOf(r, g, b)) / maxC else 0f
                }
            }
            if (lums.isEmpty()) return null
            val medianLum = lums.sorted()[lums.size / 2]
            val near = lums.filter { kotlin.math.abs(it - medianLum) <= 40f }
            val meanL = near.sumOf { it.toDouble() } / near.size
            val variance = kotlin.math.sqrt(
                near.sumOf { (it - meanL) * (it - meanL) } / near.size,
            ).toFloat()
            val medianSat = sats.sorted()[sats.size / 2]
            return BgStats(medianLum, variance, medianSat)
        }

        data class BgStats(val lum: Float, val variance: Float, val saturation: Float)

        /**
         * Kutu çevresindeki 3 px halkanın zemin istatistiği: ortalama parlaklık,
         * parlaklık standart sapması ve ortalama doygunluk. Örnek yoksa null.
         */
        fun sampleRingBackground(
            pixels: IntArray,
            width: Int,
            height: Int,
            box: BubbleBox,
        ): BgStats? {
            if (width <= 0 || height <= 0 || pixels.size < width * height) return null
            val ring = 3
            val x0 = (box.left - ring).coerceAtLeast(0)
            val x1 = (box.right + ring).coerceAtMost(width - 1)
            val y0 = (box.top - ring).coerceAtLeast(0)
            val y1 = (box.bottom + ring).coerceAtMost(height - 1)
            if (x1 < x0 || y1 < y0) return null
            val samples = mutableListOf<Pair<Float, Float>>()
            for (y in y0..y1 step 2) {
                for (x in x0..x1 step 2) {
                    val inside = x in box.left..box.right && y in box.top..box.bottom
                    if (inside) continue
                    val pixel = pixels[y * width + x]
                    val r = Color.red(pixel).toFloat()
                    val g = Color.green(pixel).toFloat()
                    val b = Color.blue(pixel).toFloat()
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val maxC = maxOf(r, g, b)
                    val sat = if (maxC > 1f) (maxC - minOf(r, g, b)) / maxC else 0f
                    samples += lum to sat
                }
            }
            if (samples.isEmpty()) return null
            // Mürekkep hariç: medyana yakın (zemin) piksellerle istatistik.
            val median = samples.map { it.first }.sorted()[samples.size / 2]
            val bg = samples.filter { kotlin.math.abs(it.first - median) <= 40f }
            val effective = if (bg.isEmpty()) samples else bg
            val meanL = effective.sumOf { it.first.toDouble() } / effective.size
            val variance = kotlin.math.sqrt(
                effective.sumOf { (it.first - meanL) * (it.first - meanL) } / effective.size,
            ).toFloat()
            val meanSat = effective.sumOf { it.second.toDouble() } / effective.size
            return BgStats(meanL.toFloat(), variance, meanSat.toFloat())
        }

        /**
         * Kutu içi glif piksellerinin (zemin medyanından uzak) ortalama doygunluğu;
         * neon/tabela yazılarını ayırt etmek için. Glif pikseli yoksa null.
         */
        fun sampleForegroundSaturation(
            pixels: IntArray,
            width: Int,
            height: Int,
            box: BubbleBox,
            bgLum: Float,
        ): Float? {
            if (width <= 0 || height <= 0 || pixels.size < width * height) return null
            val x0 = box.left.coerceAtLeast(0)
            val x1 = box.right.coerceAtMost(width - 1)
            val y0 = box.top.coerceAtLeast(0)
            val y1 = box.bottom.coerceAtMost(height - 1)
            if (x1 < x0 || y1 < y0) return null
            var count = 0
            var sumSat = 0.0
            for (y in y0..y1 step 2) {
                for (x in x0..x1 step 2) {
                    val pixel = pixels[y * width + x]
                    val lum = luminanceOf(pixel)
                    if (kotlin.math.abs(lum - bgLum) <= 40f) continue
                    val r = Color.red(pixel).toFloat()
                    val g = Color.green(pixel).toFloat()
                    val b = Color.blue(pixel).toFloat()
                    val maxC = maxOf(r, g, b)
                    val sat = if (maxC > 1f) (maxC - minOf(r, g, b)) / maxC else 0f
                    sumSat += sat
                    count++
                }
            }
            return if (count == 0) null else (sumSat / count).toFloat()
        }

        /**
         * İki satır arası 9 ışınlı (7 dikey + 2 çapraz) bariyer taraması (#48).
         *
         * Yalnızca koridorun ORTA BANDI örneklenir: satır kutularına yakın
         * kenarlarda harf ascender/descender uçları bulunur ve bunlar sahte
         * bariyer üretmemelidir. Orta bantta açık zeminde `lum < bgLum - 60`,
         * koyuda `lum > bgLum + 70` pikselleri bariyer sayılır; ışın, orta
         * bandın >= %60'ı blokluysa kapalıdır ve en az 7/9 ışın kapalıysa
         * (koridoru boydan boya ayıran gerçek kontur) birleştirme yasaktır.
         */
        fun raysFormBarrier(
            sampleLum: (Int, Int) -> Float,
            width: Int,
            height: Int,
            upper: BubbleBox,
            lower: BubbleBox,
            bgLum: Float,
        ): Boolean {
            val gapTop = upper.bottom + 1
            val gapBottom = lower.top - 1
            if (gapBottom < gapTop || gapTop < 0 || gapBottom >= height) return false
            val gapHeight = gapBottom - gapTop + 1
            // Tur 1 derin inset: satır kenarlarına yakın glif/ascender taçları
            // sahte bariyer üretmesin diye orta bandın kenarları daha derinden kesilir.
            val inset = maxOf(2, (gapHeight * 0.35f).toInt())
            val yTop = gapTop + inset
            val yBottom = gapBottom - inset
            if (yBottom < yTop) return false
            var x0 = maxOf(upper.left, lower.left)
            var x1 = minOf(upper.right, lower.right)
            if (x1 <= x0) {
                val center = ((upper.centerX + lower.centerX) / 2f).toInt()
                x0 = (center - 10).coerceAtLeast(0)
                x1 = (center + 10).coerceAtMost(width - 1)
                if (x1 <= x0) return false
            }
            fun isBarrierPixel(lum: Float): Boolean =
                if (bgLum >= 128f) lum < bgLum - LIGHT_BG_BARRIER_DROP else lum > bgLum + DARK_BG_BARRIER_RISE

            fun rayBlocked(fromX: Float, toX: Float): Boolean {
                val steps = (yBottom - yTop + 1).coerceAtLeast(1)
                var blocked = 0
                for (i in 0 until steps) {
                    val f = if (steps == 1) 0f else i.toFloat() / (steps - 1)
                    val x = (fromX + (toX - fromX) * f).toInt().coerceIn(0, width - 1)
                    val y = yTop + i
                    if (isBarrierPixel(sampleLum(x, y))) {
                        blocked++
                    }
                }
                return blocked.toFloat() / steps >= RAY_BLOCK_FRACTION
            }

            var blockedRays = 0
            for (i in 0..6) {
                val x = x0 + (x1 - x0) * i / 6f
                if (rayBlocked(x, x)) blockedRays++
            }
            if (rayBlocked(x0.toFloat(), x1.toFloat())) blockedRays++
            if (rayBlocked(x1.toFloat(), x0.toFloat())) blockedRays++
            return blockedRays >= RAYS_TO_BARRIER
        }
    }
}
