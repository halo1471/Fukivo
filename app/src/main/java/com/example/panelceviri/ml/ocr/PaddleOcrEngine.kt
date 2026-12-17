package com.example.panelceviri.ml.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.SourceLang
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * PaddleOCR PP-OCRv4 Mobile ONNX motoru (RapidOCR resmi model seti).
 *
 * - det: `assets/ocr/ch_PP-OCRv4_det_infer.onnx` (DBNet, giriş [N,3,H,W] float,
 *   çıkış [N,1,H,W] olasılık haritası)
 * - rec: `assets/ocr/en_PP-OCRv3_rec_infer.onnx` (SVTR, giriş [N,3,48,W],
 *   çıkış [N,T,97] softmax; 97 = 1 blank + 95 en_dict + 1 boşluk)
 * - sözlük: `assets/ocr/en_dict.txt`
 *
 * Modeller asset'te yoksa [isAvailable] false döner ve çökmez. Oturumlar
 * tembel + thread-safe kurulur; çıkarım [Semaphore] ile sınırlanır ve
 * `Dispatchers.Default` üzerinde çalışır. Parametre bitmap ASLA recycle edilmez;
 * yalnız bu sınıfın ürettiği geçici kopyalar `finally` içinde bırakılır.
 *
 * Çoklu dil kuralı: Korece/Japonca/Çince seçiliyse MlKitOcrEngine'e delege eder.
 */
@Singleton
class PaddleOcrEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mlKit: MlKitOcrEngine,
) : OcrEngine {

    private val semaphore = Semaphore(1)
    private val sessionMutex = Mutex()

    @Volatile
    private var detSession: OrtSession? = null

    @Volatile
    private var recSession: OrtSession? = null

    @Volatile
    private var detInputName: String = "x"

    @Volatile
    private var recInputName: String = "x"

    private val dictionary: List<String> by lazy {
        runCatching {
            context.assets.open(DICT_ASSET).bufferedReader().readLines()
        }.getOrDefault(emptyList())
    }

    fun isAvailable(): Boolean = runCatching {
        context.assets.open(DET_ASSET).close()
        context.assets.open(REC_ASSET).close()
        context.assets.open(DICT_ASSET).close()
        true
    }.getOrDefault(false)

    fun dictionarySize(): Int = dictionary.size

    override suspend fun recognize(bitmap: Bitmap, sourceLang: SourceLang): OcrResult =
        withContext(Dispatchers.Default) {
            if (sourceLang == SourceLang.KOREAN || sourceLang == SourceLang.JAPANESE ||
                sourceLang == SourceLang.CHINESE
            ) {
                return@withContext mlKit.recognize(bitmap, sourceLang)
            }
            if (!isAvailable()) {
                return@withContext OcrResult(text = "", confidence = null, engine = ENGINE_NAME)
            }
            semaphore.withPermit {
                if (!ensureSessions()) {
                    return@withPermit OcrResult(text = "", confidence = null, engine = ENGINE_NAME)
                }
                runCatching { runPipeline(bitmap) }
                    .onFailure { throwable ->
                        android.util.Log.w(ENGINE_NAME, "PaddleOCR hattı başarısız", throwable)
                    }
                    .getOrDefault(OcrResult(text = "", confidence = null, engine = ENGINE_NAME))
            }
        }

    private suspend fun runPipeline(bitmap: Bitmap): OcrResult {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return OcrResult(text = "", confidence = null, engine = ENGINE_NAME)
        }
        val det = detectLines(bitmap)
        val boxes = det.boxes
        val lines = mutableListOf<String>()
        val confidences = mutableListOf<Float>()
        var maxLineHeight = 0
        if (boxes.isEmpty()) {
            // det satır bulamadı: tüm kırpımı doğrudan rec'e ver.
            val decoded = recognizeRegion(bitmap, BubbleBox(0, 0, bitmap.width, bitmap.height))
            if (decoded != null && decoded.text.isNotBlank()) {
                lines += decoded.text
                confidences += decoded.confidence
                maxLineHeight = bitmap.height
            }
        } else {
            for (box in boxes) {
                val decoded = recognizeRegion(bitmap, box) ?: continue
                if (decoded.text.isBlank()) continue
                lines += decoded.text
                confidences += decoded.confidence
                maxLineHeight = max(maxLineHeight, box.height)
            }
        }
        return OcrResult(
            text = lines.joinToString("\n"),
            confidence = if (confidences.isEmpty()) null else confidences.average().toFloat(),
            maxLineHeightPx = maxLineHeight,
            engine = ENGINE_NAME,
        )
    }

    // ------------------------------------------------------------------ det

    private data class DetResult(val boxes: List<BubbleBox>)

    private fun detectLines(bitmap: Bitmap): DetResult {
        val session = detSession ?: return DetResult(emptyList())
        val maxSide = DET_MAX_SIDE
        val scale = min(1f, maxSide.toFloat() / max(bitmap.width, bitmap.height))
        var width = (bitmap.width * scale).roundToInt().coerceAtLeast(32)
        var height = (bitmap.height * scale).roundToInt().coerceAtLeast(32)
        width = ((width + 31) / 32) * 32
        height = ((height + 31) / 32) * 32
        val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val input = try {
            normalizedDetInput(scaled)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
        var tensor: OnnxTensor? = null
        try {
            val env = OrtEnvironment.getEnvironment()
            tensor = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(input), longArrayOf(1, 3, height.toLong(), width.toLong()),
            )
            session.run(mapOf(detInputName to tensor)).use { output ->
                val value = output[0] as? OnnxTensor ?: return DetResult(emptyList())
                val shape = value.info.shape
                val outHeight = shape[shape.size - 2].toInt()
                val outWidth = shape[shape.size - 1].toInt()
                val buffer = value.floatBuffer
                val prob = FloatArray(buffer.remaining())
                buffer.get(prob)
                val raw = DbNetPostProcessor.extract(prob, outWidth, outHeight)
                val scaleX = bitmap.width.toFloat() / outWidth.toFloat()
                val scaleY = bitmap.height.toFloat() / outHeight.toFloat()
                val boxes = raw.map { textBox ->
                    BubbleBox.of(
                        (textBox.box.left * scaleX).roundToInt(),
                        (textBox.box.top * scaleY).roundToInt(),
                        (textBox.box.right * scaleX).roundToInt(),
                        (textBox.box.bottom * scaleY).roundToInt(),
                    ).clampTo(bitmap.width, bitmap.height)
                }.filter { it.width >= DbNetPostProcessor.MIN_SIDE_PX && it.height >= DbNetPostProcessor.MIN_SIDE_PX }
                return DetResult(boxes)
            }
        } finally {
            runCatching { tensor?.close() }
        }
    }

    private fun normalizedDetInput(bitmap: Bitmap): FloatArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        val input = FloatArray(3 * plane)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val r = ((pixel shr 16) and 0xFF) / 255f
            val g = ((pixel shr 8) and 0xFF) / 255f
            val b = (pixel and 0xFF) / 255f
            // PaddleOCR standardı: BGR sırası + ImageNet normalizasyonu.
            input[index] = (b - DET_MEAN[0]) / DET_STD[0]
            input[plane + index] = (g - DET_MEAN[1]) / DET_STD[1]
            input[2 * plane + index] = (r - DET_MEAN[2]) / DET_STD[2]
        }
        return input
    }

    // ------------------------------------------------------------------ rec

    private fun recognizeRegion(bitmap: Bitmap, box: BubbleBox): CtcDecoder.Decoded? {
        val session = recSession ?: return null
        val clamped = box.clampTo(bitmap.width, bitmap.height)
        if (clamped.width < 2 || clamped.height < 2) return null
        val crop = Bitmap.createBitmap(bitmap, clamped.left, clamped.top, clamped.width, clamped.height)
        var scaled: Bitmap? = null
        try {
            var targetWidth = (crop.width * REC_HEIGHT / crop.height.toFloat()).roundToInt().coerceAtLeast(1)
            targetWidth = targetWidth.coerceIn(1, REC_MAX_WIDTH)
            scaled = Bitmap.createScaledBitmap(crop, targetWidth, REC_HEIGHT, true)
            val input = normalizedRecInput(scaled)
            var tensor: OnnxTensor? = null
            try {
                val env = OrtEnvironment.getEnvironment()
                tensor = OnnxTensor.createTensor(
                    env, FloatBuffer.wrap(input),
                    longArrayOf(1, 3, REC_HEIGHT.toLong(), targetWidth.toLong()),
                )
                session.run(mapOf(recInputName to tensor)).use { output ->
                    val value = output[0] as? OnnxTensor ?: return null
                    val shape = value.info.shape
                    val classes = shape[shape.size - 1].toInt()
                    val tokens = shape[shape.size - 2].toInt()
                    val buffer = value.floatBuffer
                    val rows = ArrayList<FloatArray>(tokens)
                    repeat(tokens) {
                        val row = FloatArray(classes)
                        buffer.get(row)
                        rows += row
                    }
                    return CtcDecoder.decode(
                        probabilities = rows,
                        dictionary = dictionary,
                        blankIndex = 0,
                        appendTrailingSpace = classes == dictionary.size + 2,
                    )
                }
            } finally {
                runCatching { tensor?.close() }
            }
        } finally {
            scaled?.let { if (it !== crop && !it.isRecycled) it.recycle() }
            if (!crop.isRecycled) crop.recycle()
        }
    }

    private fun normalizedRecInput(bitmap: Bitmap): FloatArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        val input = FloatArray(3 * plane)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            input[index] = (((pixel shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
            input[plane + index] = (((pixel shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
            input[2 * plane + index] = ((pixel and 0xFF) / 255f - 0.5f) / 0.5f
        }
        return input
    }

    // ------------------------------------------------------------------ oturum

    private suspend fun ensureSessions(): Boolean = sessionMutex.withLock {
        if (detSession != null && recSession != null) return true
        runCatching {
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions()
            runCatching { options.setIntraOpNumThreads(SESSION_THREADS) }
            val detBytes = context.assets.open(DET_ASSET).use { it.readBytes() }
            val recBytes = context.assets.open(REC_ASSET).use { it.readBytes() }
            val det = env.createSession(detBytes, options)
            val rec = env.createSession(recBytes, options)
            detInputName = det.inputNames.firstOrNull() ?: "x"
            recInputName = rec.inputNames.firstOrNull() ?: "x"
            detSession = det
            recSession = rec
            true
        }.onFailure { throwable ->
            android.util.Log.w(ENGINE_NAME, "PaddleOCR oturumu kurulamadı", throwable)
        }.getOrDefault(false)
    }

    companion object {
        const val ENGINE_NAME = "PADDLE_ONNX"
        const val DET_ASSET = "ocr/ch_PP-OCRv4_det_infer.onnx"
        const val REC_ASSET = "ocr/en_PP-OCRv3_rec_infer.onnx"
        const val DICT_ASSET = "ocr/en_dict.txt"
        const val DET_MAX_SIDE = 960
        const val REC_HEIGHT = 48
        const val REC_MAX_WIDTH = 960
        const val SESSION_THREADS = 4
        private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
