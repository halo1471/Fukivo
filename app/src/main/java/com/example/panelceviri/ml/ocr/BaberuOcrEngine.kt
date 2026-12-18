package com.example.panelceviri.ml.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.util.Log
import com.example.panelceviri.data.render.AiModelManager
import com.example.panelceviri.domain.analysis.SourceLang
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Baberu OCR (Apache-2.0): DINOv2 vision encoder + karakter düzeyi
 * otoregresif decoder, KV cache'li.
 *
 * Üç ONNX grafiği `AiModelManager` paketinden dosya yolundan yüklenir:
 * `vision_int4.onnx` (`pixel_values` [1,3,224,224] -> `vision_embeds`),
 * `decoder_prefill_int8.onnx` ve `decoder_step_int8.onnx` (logits + 6 katman
 * `past/present_k*`, `past/present_v*`). Ön işleme DINOv2/ImageNet'tir:
 * 224x224 bicubic RGB, `(x/255 - mean) / std`. Decode `onnx_infer.py` ile
 * birebir: greedy + tekrar cezası 1.2 + koşu sınırları (içerik 12, sembol 16).
 *
 * Korece seçiliyse (model ja/en/zh destekler) veya model yüklü değilse
 * [MlKitOcrEngine]'e delege eder. Parametre bitmap asla recycle edilmez.
 * Oturumlar tembel + thread-safe, çıkarım [Semaphore] ile tek seferde çalışır.
 */
@Singleton
class BaberuOcrEngine @Inject constructor(
    private val modelManager: AiModelManager,
    private val mlKit: MlKitOcrEngine,
) : OcrEngine {

    private val semaphore = Semaphore(1)
    private val sessionMutex = Mutex()

    @Volatile
    private var vision: OrtSession? = null

    @Volatile
    private var prefill: OrtSession? = null

    @Volatile
    private var step: OrtSession? = null

    @Volatile
    private var tokenizer: BaberuTokenizer? = null

    private val idleGuard = com.example.panelceviri.ml.common.IdleUnloadTimer(
        onIdle = { releaseSession() },
    )

    /** Boşta kalınca ağır ONNX oturumlarını kapatır; sonraki çıkarım tembelce yeniden açar. */
    suspend fun releaseSession() {
        semaphore.withPermit {
            sessionMutex.withLock {
                runCatching { vision?.close() }
                runCatching { prefill?.close() }
                runCatching { step?.close() }
                vision = null
                prefill = null
                step = null
                tokenizer = null
            }
        }
    }

    fun isAvailable(): Boolean = modelManager.isBaberuReady()

    override suspend fun recognize(bitmap: Bitmap, sourceLang: SourceLang): OcrResult =
        withContext(Dispatchers.Default) {
            if (sourceLang == SourceLang.KOREAN || !isAvailable()) {
                return@withContext mlKit.recognize(bitmap, sourceLang)
            }
            semaphore.withPermit {
                if (!ensureSessions()) {
                    mlKit.recognize(bitmap, sourceLang)
                } else {
                    val outcome = runCatching { runInference(bitmap) }
                        .onFailure { Log.w(TAG, "Baberu OCR çıkarımı başarısız", it) }
                        .getOrNull()
                    idleGuard.touch()
                    if (outcome == null) {
                        mlKit.recognize(bitmap, sourceLang)
                    } else {
                        OcrResult(
                            text = outcome.first,
                            confidence = null,
                            engine = ENGINE_NAME,
                            chunked = outcome.second,
                        )
                    }
                }
            }
        }

    private suspend fun ensureSessions(): Boolean = sessionMutex.withLock {
        if (vision != null && prefill != null && step != null && tokenizer != null) return true
        runCatching {
            val dir = modelManager.baberuDir()
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions()
            runCatching { options.setIntraOpNumThreads(SESSION_THREADS) }
            fun session(relative: String): OrtSession =
                env.createSession(File(dir, relative).absolutePath, options)
            val createdVision = session(VISION_FILE)
            val createdPrefill = session(PREFILL_FILE)
            val createdStep = session(STEP_FILE)
            val createdTokenizer = BaberuTokenizer.load(File(dir, VOCAB_FILE))
            vision = createdVision
            prefill = createdPrefill
            step = createdStep
            tokenizer = createdTokenizer
            true
        }.onFailure { Log.w(TAG, "Baberu OCR oturumları kurulamadı", it) }.getOrDefault(false)
    }

    /** @return okunan metin + uzun panel parçalama kullanıldı mı. */
    private fun runInference(bitmap: Bitmap): Pair<String, Boolean> {
        val ranges = chunkRanges(bitmap)
        if (ranges.size <= 1) return runSingleChunkInference(bitmap) to false
        val texts = ArrayList<String>(ranges.size)
        for (range in ranges) {
            val part = Bitmap.createBitmap(
                bitmap,
                0,
                range.first,
                bitmap.width,
                range.last - range.first + 1,
            )
            try {
                texts += runSingleChunkInference(part)
            } finally {
                if (!part.isRecycled) part.recycle()
            }
        }
        return joinChunkTexts(texts) to true
    }

    /**
     * Uzun panelde (yükseklik > 280 ve yükseklik/genişlik > 0.85) satır
     * mürekkebine göre parça aralıkları; kısa kırpımda tek parça.
     */
    private fun chunkRanges(bitmap: Bitmap): List<IntRange> {
        val width = bitmap.width
        val height = bitmap.height
        if (height <= BaberuChunkSplitter.MIN_SPLITTABLE_HEIGHT ||
            height <= width * BaberuChunkSplitter.MIN_ASPECT_RATIO
        ) {
            return listOf(0 until height)
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return BaberuChunkSplitter.chunkRanges(
            width,
            height,
            BaberuChunkSplitter.rowInk(pixels, width, height),
        )
    }

    /** Tek parça çıkarımı: çağıran zaten semaphore iznini tutar, yeniden kilit alınmaz. */
    private fun runSingleChunkInference(bitmap: Bitmap): String {
        val visionSession = vision ?: return ""
        val prefillSession = prefill ?: return ""
        val stepSession = step ?: return ""
        val tokenizer = tokenizer ?: return ""
        val env = OrtEnvironment.getEnvironment()

        val scaled = Bitmap.createScaledBitmap(bitmap, IMAGE_SIZE, IMAGE_SIZE, true)
        try {
            val pixels = IntArray(IMAGE_SIZE * IMAGE_SIZE)
            scaled.getPixels(pixels, 0, IMAGE_SIZE, 0, 0, IMAGE_SIZE, IMAGE_SIZE)
            val pixelTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(preprocessPixels(pixels)),
                longArrayOf(1, 3, IMAGE_SIZE.toLong(), IMAGE_SIZE.toLong()),
            )
            val prefillResult = try {
                visionSession.run(mapOf("pixel_values" to pixelTensor)).use { visionResult ->
                    val bosTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(longArrayOf(BOS.toLong())),
                        longArrayOf(1, 1),
                    )
                    try {
                        prefillSession.run(
                            mapOf(
                                "vision_embeds" to (visionResult[0] as OnnxTensor),
                                "input_ids" to bosTensor,
                            ),
                        )
                    } finally {
                        bosTensor.close()
                    }
                }
            } finally {
                pixelTensor.close()
            }

            val generated = ArrayList<Int>()
            var past: OrtSession.Result = prefillResult
            try {
                var logits = lastLogits(past[0] as OnnxTensor, rows = VISION_TOKENS + 1)
                var position = (VISION_TOKENS + 1).toLong()
                while (generated.size < MAX_NEW_TOKENS) {
                    applyRepetitionPenalty(logits, generated)
                    applyRunCap(logits, generated, tokenizer)
                    val next = argMax(logits)
                    if (next == BaberuTokenizer.EOS) break
                    generated += next
                    if (generated.size >= MAX_NEW_TOKENS) break

                    val idTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(longArrayOf(next.toLong())),
                        longArrayOf(1, 1),
                    )
                    val positionTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(longArrayOf(position)),
                        longArrayOf(1, 1),
                    )
                    try {
                        val inputs = HashMap<String, OnnxTensor>()
                        inputs["input_ids"] = idTensor
                        inputs["position_ids"] = positionTensor
                        for (i in PAST_NAMES.indices) {
                            inputs[PAST_NAMES[i]] = past[i + 1] as OnnxTensor
                        }
                        val stepResult = stepSession.run(inputs)
                        // run() girdileri tüketti: eski KV tensörleri artık serbest bırakılabilir.
                        past.close()
                        past = stepResult
                        logits = lastLogits(past[0] as OnnxTensor, rows = 1)
                        position++
                    } finally {
                        idTensor.close()
                        positionTensor.close()
                    }
                }
            } finally {
                past.close()
            }
            return tokenizer.decode(generated.toIntArray())
        } finally {
            // createScaledBitmap girdi zaten 224x224 ise aynı örneği döndürebilir:
            // çağıranın bitmap'i asla recycle edilmez.
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }
    }

    /** Oturum çıktısının son satırının logitleri (prefill: 257 satır, step: 1). */
    private fun lastLogits(tensor: OnnxTensor, rows: Int): FloatArray {
        val buffer = tensor.floatBuffer
        val vocab = buffer.remaining() / rows
        if (rows > 1) buffer.position((rows - 1) * vocab)
        return FloatArray(vocab).also { buffer.get(it) }
    }

    private fun applyRepetitionPenalty(logits: FloatArray, generated: List<Int>) {
        val ids = HashSet<Int>(generated.size + 1)
        ids += BaberuTokenizer.BOS
        ids += generated
        for (id in ids) {
            if (id !in logits.indices) continue
            val score = logits[id]
            logits[id] = if (score < 0f) score * REPETITION_PENALTY else score / REPETITION_PENALTY
        }
    }

    private fun applyRunCap(logits: FloatArray, generated: List<Int>, tokenizer: BaberuTokenizer) {
        val last = generated.lastOrNull() ?: return
        val cap = when {
            last in tokenizer.contentIds -> MAX_CONTENT_RUN
            last > BaberuTokenizer.UNK -> MAX_SYMBOL_RUN
            else -> 0
        }
        if (cap <= 0) return
        var run = 0
        for (token in generated.asReversed()) {
            if (token == last) run++ else break
        }
        if (run >= cap && last in logits.indices) logits[last] = Float.NEGATIVE_INFINITY
    }

    private fun argMax(values: FloatArray): Int {
        var best = 0
        for (i in 1 until values.size) if (values[i] > values[best]) best = i
        return best
    }

    companion object {
        private const val TAG = "BaberuOcrEngine"
        const val ENGINE_NAME = "BABERU_ONNX"

        const val VISION_FILE = "onnx/vision_int4.onnx"
        const val PREFILL_FILE = "onnx/decoder_prefill_int8.onnx"
        const val STEP_FILE = "onnx/decoder_step_int8.onnx"
        const val VOCAB_FILE = "tokenizer/vocab.json"

        const val IMAGE_SIZE = 224
        const val VISION_TOKENS = 256
        const val MAX_NEW_TOKENS = 128
        const val REPETITION_PENALTY = 1.2f
        const val MAX_CONTENT_RUN = 12
        const val MAX_SYMBOL_RUN = 16
        const val SESSION_THREADS = 4

        /**
         * Parça çıktılarını birleştirir: boş parça diğer parçaların sonucunu
         * yutmasın diye yalnız dolu olanlar "\n" ile birleşir. Saf; JVM'de test edilir.
         */
        fun joinChunkTexts(parts: List<String>): String =
            parts.filter { it.isNotBlank() }.joinToString("\n")

        private const val BOS = BaberuTokenizer.BOS

        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
        private val PAST_NAMES: List<String> =
            (0 until 6).map { "past_k$it" } + (0 until 6).map { "past_v$it" }

        /**
         * 224x224 ARGB piksellerini DINOv2/ImageNet normalizasyonuyla
         * [1,3,224,224] CHW float dizisine çevirir. Saf; JVM'de test edilir.
         */
        fun preprocessPixels(pixels: IntArray): FloatArray {
            require(pixels.size == IMAGE_SIZE * IMAGE_SIZE) {
                "beklenen ${IMAGE_SIZE * IMAGE_SIZE} piksel, gelen ${pixels.size}"
            }
            val plane = IMAGE_SIZE * IMAGE_SIZE
            val out = FloatArray(3 * plane)
            for (i in 0 until plane) {
                val pixel = pixels[i]
                out[i] = (((pixel shr 16) and 0xFF) / 255f - MEAN[0]) / STD[0]
                out[plane + i] = (((pixel shr 8) and 0xFF) / 255f - MEAN[1]) / STD[1]
                out[2 * plane + i] = ((pixel and 0xFF) / 255f - MEAN[2]) / STD[2]
            }
            return out
        }
    }
}
