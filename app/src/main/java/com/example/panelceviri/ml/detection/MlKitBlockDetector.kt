package com.example.panelceviri.ml.detection

import android.graphics.Bitmap
import android.graphics.Color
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
            for (block in visionText.textBlocks) {
                for (line in block.lines) {
                    val rect = line.boundingBox ?: continue
                    val text = line.text.trim()
                    if (text.isEmpty()) continue
                    val angle = runCatching { line.angle }.getOrDefault(0f)
                    lines += TextLineBox(
                        text = text,
                        box = BubbleBox.of(rect.left, rect.top, rect.right, bottom = rect.bottom),
                        angleDeg = angle,
                    )
                }
            }
            if (lines.isEmpty()) return@withContext emptyList()
            val barriers = computeLineBarriers(bitmap)
            val merged = BlockMerger.merge(lines, barriers)
            merged.mapNotNull { block ->
                if (block.box.width < MIN_WIDTH_PX || block.box.height < MIN_HEIGHT_PX) return@mapNotNull null
                if (DetectionPolicy.letterRatio(block.text) < MIN_LETTER_RATIO) return@mapNotNull null
                RawDetection(
                    box = block.box,
                    type = com.example.panelceviri.domain.analysis.BubbleType.FREE_TEXT,
                    detectionSource = detectionSource,
                    score = syntheticScore,
                    textHint = block.text,
                    maxLineAngleDeg = block.maxAngleDeg,
                    maxLineHeightPx = block.maxLineHeightPx,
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

    fun close() {
        recognizers.values.forEach { runCatching { it.close() } }
        recognizers.clear()
    }

    companion object {
        const val DEFAULT_FALLBACK_SCORE = 0.90f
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
    }
}
