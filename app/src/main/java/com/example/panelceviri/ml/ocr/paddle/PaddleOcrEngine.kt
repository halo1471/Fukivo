package com.example.panelceviri.ml.ocr.paddle

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.example.panelceviri.data.model.ModelStore
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.SourceLang
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import com.example.panelceviri.ml.detection.OnnxSessionHolder
import com.example.panelceviri.ml.ocr.OcrEngine
import com.example.panelceviri.ml.ocr.OcrResult
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Paddle det+rec ile tanınmış tek metin satırı (bitmap koordinatlarında). */
data class PaddleLine(
    val box: BubbleBox,
    val text: String,
    val confidence: Float,
    /** Halka zemin istatistiği (Mod 4 karışmama koruması); yoksa null. */
    val bgLum: Float? = null,
    val bgVariance: Float? = null,
    val bgSaturation: Float? = null,
    val fgSaturation: Float? = null,
    val detScore: Float,
)

/**
 * PP-OCRv6 (det + rec + sözlük) cihaz içi OCR motoru (Aşama 13.2).
 *
 * Modeller `filesDir/models` altındadır (APK'ya gömülmez), tembel yüklenir:
 * - Det: küçük kenar 960, iki boyut 32'nin katı; DB post-process saf Kotlin.
 * - Rec: yükseklik 48, batch-8; CTC greedy çözücü + 18.708 girişli sözlük
 *   (18.708 + blank + boşluk = 18.710 sınıf).
 * - Baloncuk modu: çok satırlı kırpıntı doğrudan Rec'e **verilmez**; Det
 *   baloncuk içindeki tek satırları bulur, okuma sırasıyla Rec batch-8
 *   uygulanır ve satırlar `\n` ile birleşir. Satır bulunamazsa kırpım tek
 *   satır olarak bir kez Rec'e girer.
 *
 * Orijinal sayfa görseli asla değiştirilmez; tüm geçici bitmap'ler
 * `try/finally recycle()` ile bırakılır, ONNX işi `Dispatchers.Default`
 * üzerindedir. Modeller kurulu değilse sessizce boş sonuç döner; çağıran
 * ML Kit yedeğine düşer ([com.example.panelceviri.domain.analysis.DetectionModeResolver]).
 */
@Singleton
class PaddleOcrEngine @Inject constructor(
    private val modelStore: ModelStore,
) : OcrEngine {

    private val holder = OnnxSessionHolder()
    private val inferenceMutex = Mutex()

    @Volatile
    private var dictionary: List<String>? = null

    /** Det + Rec + Sözlük dosyaları doğrulanmış ve Rec sözlükle sınamalı eşleşmiş mi? */
    fun isAvailable(): Boolean = runCatching {
        modelStore.paddleInstalled() &&
            modelStore.isRecVerified() &&
            loadDictionary() != null
    }.getOrDefault(false)

    /** Açık det/rec oturumlarını ve sözlük önbelleğini bırakır (Aşama 13.1/13.2). */
    suspend fun release() {
        inferenceMutex.withLock {
            holder.close(DET_SLOT)
            holder.close(REC_SLOT)
            dictionary = null
        }
    }

    override suspend fun recognize(bitmap: Bitmap, sourceLang: SourceLang): OcrResult =
        withContext(Dispatchers.Default) {
            modelStore.ensureMigrated()
            if (!isAvailable()) return@withContext OcrResult(text = "", confidence = null)
            val (text, confidence) = recognizeBubbleInternal(bitmap)
            OcrResult(
                text = text,
                confidence = confidence,
                maxLineHeightPx = bitmap.height,
            )
        }

    /**
     * Bitmap içindeki tek satırları Det ile bulup Rec ile okur (batch-8).
     * Sonuç okuma sırasındadır (y artan, satırda x artan); boş metinli satırlar
     * atlanır. Model yoksa boş liste döner; girdi bitmap sahipliği çağırandadır.
     */
    suspend fun detectLines(bitmap: Bitmap): List<PaddleLine> = withContext(Dispatchers.Default) {
        modelStore.ensureMigrated()
        if (!isAvailable()) return@withContext emptyList()
        runCatching { detectLinesInternal(bitmap) }.getOrDefault(emptyList())
    }

    /**
     * Baloncuk kırpıntısını çok satırlı metne çevirir: Det satırları → okuma
     * sırası → Rec batch-8 → `\n` birleşimi. Satır yoksa kırpım tek satır
     * olarak bir kez Rec'e girer. Model yoksa boş metin döner.
     */
    suspend fun recognizeBubbleText(bitmap: Bitmap): String =
        withContext(Dispatchers.Default) {
            modelStore.ensureMigrated()
            if (!isAvailable()) return@withContext ""
            runCatching { recognizeBubbleInternal(bitmap).text }.getOrDefault("")
        }

    // ------------------------------------------------------------------ çekirdek

    private data class BubbleText(val text: String, val confidence: Float?)

    private suspend fun recognizeBubbleInternal(bitmap: Bitmap): BubbleText {
        val boxes = detectBoxes(bitmap)
        val dict = loadDictionary() ?: return BubbleText("", null)
        if (boxes.isEmpty()) {
            // Tek-satır fallback: baloncuk içinde satır bulunamazsa kırpımın
            // tamamı bir kez Rec'e girer (det ikinci kez çağrılmaz).
            val decoded = recognizeCropsInternal(listOf(bitmap), dict)
            val first = decoded.firstOrNull()
            return BubbleText(
                text = first?.text?.trim().orEmpty(),
                confidence = first?.confidence,
            )
        }
        val ordered = PaddleLineOrdering.readingOrderIndices(boxes.map { it.box })
            .map { boxes[it] }
        val crops = mutableListOf<Bitmap>()
        try {
            ordered.mapNotNullTo(crops) { detected ->
                copyRegionPadded(bitmap, detected.box)
            }
            val decoded = recognizeCropsInternal(crops, dict)
            val texts = decoded.map { it.text }
            val confidences = decoded.mapNotNullTo(mutableListOf<Float>()) { decodedText ->
                decodedText.text.takeIf { it.isNotBlank() }?.let { decodedText.confidence }
            }
            return BubbleText(
                text = PaddleLineOrdering.joinTexts(texts),
                confidence = confidences.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            )
        } finally {
            crops.forEach { runCatching { it.recycle() } }
        }
    }

    private suspend fun detectLinesInternal(bitmap: Bitmap): List<PaddleLine> {
        val boxes = detectBoxes(bitmap)
        if (boxes.isEmpty()) return emptyList()
        val dict = loadDictionary() ?: return emptyList()
        val ordered = PaddleLineOrdering.readingOrderIndices(boxes.map { it.box })
            .map { boxes[it] }
        val crops = mutableListOf<Bitmap>()
        try {
            ordered.mapNotNullTo(crops) { detected -> copyRegionPadded(bitmap, detected.box) }
            val decoded = recognizeCropsInternal(crops, dict)
            // Halka zemin istatistiği (Mod 4): kaynak bitmap'ten bir kez okunur.
            val sourcePixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(sourcePixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return ordered.mapIndexedNotNull { index, detected ->
                val result = decoded.getOrNull(index) ?: return@mapIndexedNotNull null
                val text = result.text.trim()
                if (text.isEmpty()) {
                    null
                } else {
                    val bg = PaddlePanelBarriers.ringBackground(
                        sourcePixels,
                        bitmap.width,
                        bitmap.height,
                        detected.box,
                    )
                    val fg = bg?.let { stats ->
                        PaddlePanelBarriers.foregroundSaturation(
                            sourcePixels,
                            bitmap.width,
                            bitmap.height,
                            detected.box,
                            stats.lum,
                        )
                    }
                    PaddleLine(
                        box = detected.box,
                        text = text,
                        confidence = result.confidence,
                        bgLum = bg?.lum,
                        bgVariance = bg?.variance,
                        bgSaturation = bg?.saturation,
                        fgSaturation = fg,
                        detScore = detected.score,
                    )
                }
            }
        } finally {
            crops.forEach { runCatching { it.recycle() } }
        }
    }

    /** DB olasılık haritasından bitmap koordinatlarında satır kutuları. */
    private suspend fun detectBoxes(bitmap: Bitmap): List<PaddleDbPostProcess.DetectedBox> {
        if (bitmap.width <= 0 || bitmap.height <= 0) return emptyList()
        val session = ensureSession(DET_SLOT, DetectionModelRegistry.PADDLE_DET) ?: return emptyList()
        val env = holder.environmentOrNull() ?: return emptyList()
        val size = PaddlePreprocess.detResize(bitmap.width, bitmap.height)
        val inputName = session.inputInfo.keys.firstOrNull() ?: return emptyList()
        return inferenceMutex.withLock {
            val scaled = scaledCopy(bitmap, size.width, size.height)
            try {
                val pixels = IntArray(size.width * size.height)
                scaled.getPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
                val input = PaddlePreprocess.toChwBgr(pixels, size.width, size.height)
                val tensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(input),
                    longArrayOf(1, 3, size.height.toLong(), size.width.toLong()),
                )
                try {
                    val probability = runSession(session, inputName, tensor)?.let { flat ->
                        probabilityPlane(flat, holder.outputShape(DET_SLOT), size.width, size.height)
                    } ?: return@withLock emptyList()
                    val detected = PaddleDbPostProcess.process(probability, size.width, size.height)
                    detected.mapNotNull { box ->
                        val left = (box.box.left / size.scaleX).roundToInt()
                            .coerceIn(0, bitmap.width)
                        val top = (box.box.top / size.scaleY).roundToInt()
                            .coerceIn(0, bitmap.height)
                        val right = (box.box.right / size.scaleX).roundToInt()
                            .coerceIn(left, bitmap.width)
                        val bottom = (box.box.bottom / size.scaleY).roundToInt()
                            .coerceIn(top, bitmap.height)
                        if (right - left < MIN_LINE_PX || bottom - top < MIN_LINE_PX) {
                            null
                        } else {
                            PaddleDbPostProcess.DetectedBox(
                                BubbleBox.of(left, top, right, bottom),
                                box.score,
                            )
                        }
                    }
                } finally {
                    runCatching { tensor.close() }
                }
            } finally {
                scaled.recycle()
            }
        }
    }

    /**
     * Satır kırpımlarını tek tek (batch=1) akışlı Rec ile çözer; girdi sırası
     * korunur. Batch-8 çıktısı (8x400x18710 float ≈ 239 MB + kopya/boxing)
     * LDPlayer'da OOM ile süreci öldürüyordu; batch=1 + FloatBuffer akışı
     * bellek tavanını tek satırla sınırlar (Baş Mimar şartı 1).
     */
    private suspend fun recognizeCropsInternal(
        crops: List<Bitmap>,
        dict: List<String>,
    ): List<PaddleCtcDecoder.DecodedText> {
        if (crops.isEmpty()) return emptyList()
        val session = ensureSession(REC_SLOT, DetectionModelRegistry.PADDLE_REC) ?: return emptyList()
        val env = holder.environmentOrNull() ?: return emptyList()
        val inputName = session.inputInfo.keys.firstOrNull() ?: return emptyList()
        val results = MutableList(crops.size) {
            PaddleCtcDecoder.DecodedText("", 0f, emptyList())
        }
        crops.forEachIndexed { index, crop ->
            results[index] = recognizeSingleCrop(session, env, inputName, crop, dict)
                ?: PaddleCtcDecoder.DecodedText("", 0f, emptyList())
        }
        return results
    }

    private suspend fun recognizeSingleCrop(
        session: OrtSession,
        env: ai.onnxruntime.OrtEnvironment,
        inputName: String,
        crop: Bitmap,
        dict: List<String>,
    ): PaddleCtcDecoder.DecodedText? = inferenceMutex.withLock {
        val requested = PaddlePreprocess.recResize(crop.width, crop.height)
        val targetWidth = requested.width.coerceAtMost(MAX_EFFECTIVE_REC_WIDTH)
        val height = PaddlePreprocess.REC_HEIGHT
        val scaled = scaledCopy(crop, targetWidth, height)
        try {
            val pixels = IntArray(targetWidth * height)
            scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, height)
            val input = PaddlePreprocess.toChwBgr(
                pixels = pixels,
                width = targetWidth,
                height = height,
                mean = REC_MEAN,
                std = REC_STD,
            )
            val tensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(1, 3, height.toLong(), targetWidth.toLong()),
            )
            try {
                session.run(mapOf(inputName to tensor)).use { results ->
                    if (results.size() == 0) return@withLock null
                    val outTensor = results[0] as? OnnxTensor ?: return@withLock null
                    val runtimeShape = outTensor.info?.shape?.map { it.toInt() } ?: emptyList()
                    val classCount = runtimeShape.getOrNull(2)?.takeIf { it > 0 }
                        ?: holder.outputShape(REC_SLOT).getOrNull(2)?.takeIf { it > 0 }
                        ?: (dict.size + 2)
                    val total = outTensor.floatBuffer.remaining()
                    val timeSteps = runtimeShape.getOrNull(1)?.takeIf { it > 0 }
                        ?: (total / classCount).takeIf { it > 0 }
                        ?: return@withLock null
                    val buffer = outTensor.floatBuffer.duplicate()
                    PaddleCtcDecoder.decodeStreaming(
                        buffer = buffer,
                        timeSteps = timeSteps,
                        classCount = classCount,
                        dictionary = dict,
                        applySoftmax = true,
                    )
                }
            } finally {
                runCatching { tensor.close() }
            }
        } finally {
            scaled.recycle()
        }
    }

    // ------------------------------------------------------------------ oturumlar

    private suspend fun ensureSession(
        slot: String,
        model: com.example.panelceviri.domain.detection.DetectionModel,
    ): OrtSession? {
        val file = modelStore.fileFor(model)
        if (!file.isFile || file.length() <= 0L) return null
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        return holder.obtainNamed(slot, key) { file.readBytes() }
    }

    /** Kurulu sözlük girişleri; boşluk-glyph'ler korunur (trim yok — Baş Mimar şartı 1). */
    private fun loadDictionary(): List<String>? {
        dictionary?.let { return it }
        val file = modelStore.fileFor(DetectionModelRegistry.PADDLE_DICT)
        if (!file.isFile) return null
        val entries = runCatching {
            file.readLines(Charsets.UTF_8).dropLastWhile { it.isEmpty() }
        }.getOrNull() ?: return null
        if (entries.size != DetectionModelRegistry.PADDLE_DICT.expectedDictionaryEntries) {
            return null
        }
        dictionary = entries
        return entries
    }

    private fun runSession(
        session: OrtSession,
        inputName: String,
        tensor: OnnxTensor,
    ): FloatArray? = runCatching {
        session.run(mapOf(inputName to tensor)).use { results ->
            if (results.size() == 0) {
                null
            } else {
                val value = results[0]
                if (value is OnnxTensor) {
                    // Toplu FloatBuffer kopyası: boxing yok, tek tahsis.
                    val buffer = value.floatBuffer.duplicate()
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                } else {
                    flattenValue(value.value)
                }
            }
        }
    }.getOrNull()

    /** Det çıktısından olasılık düzlemini çıkarır ([1,1,H,W] veya [1,2,H,W]). */
    private fun probabilityPlane(
        flat: FloatArray,
        outputShape: List<Int>,
        width: Int,
        height: Int,
    ): FloatArray? {
        val plane = width * height
        if (plane <= 0) return null
        val channels = when {
            outputShape.size >= 4 && outputShape[1] > 0 -> outputShape[1]
            flat.size >= plane * 2 && flat.size % plane == 0 -> flat.size / plane
            else -> 1
        }
        if (flat.size < plane) return null
        // 1 kanal: düzlemin kendisi; 2 kanal: ilk kanal olasılıktır (ikinci eşik haritası).
        return if (channels == 1 || flat.size == plane) {
            flat.copyOfRange(0, plane)
        } else {
            flat.copyOfRange(0, plane)
        }
    }

    private fun flattenValue(value: Any?): FloatArray? {
        if (value == null) return null
        return when (value) {
            is FloatArray -> value
            is Array<*> -> {
                val out = ArrayList<Float>(value.size * 8)
                fun walk(node: Any?) {
                    when (node) {
                        null -> Unit
                        is FloatArray -> node.forEach { out += it }
                        is Array<*> -> node.forEach { walk(it) }
                        is Number -> out += node.toFloat()
                        else -> Unit
                    }
                }
                value.forEach { walk(it) }
                out.toFloatArray()
            }
            is Number -> floatArrayOf(value.toFloat())
            else -> null
        }
    }

    // ------------------------------------------------------------------ bitmap kopyaları

    /** Sahibi yeni bitmap olan ölçekli kopya (girdi asla recycle edilmez). */
    private fun scaledCopy(source: Bitmap, width: Int, height: Int): Bitmap {
        val copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(copy)
        canvas.drawBitmap(
            source,
            Rect(0, 0, source.width, source.height),
            Rect(0, 0, width, height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return copy
    }

    /** Sahibi yeni bitmap olan bölge kopyası; kutu bitmap sınırlarına kırpılır. */
    private fun copyRegion(source: Bitmap, box: BubbleBox): Bitmap? {
        val clamped = box.clampTo(source.width, source.height)
        if (clamped.width < MIN_LINE_PX || clamped.height < MIN_LINE_PX) return null
        val copy = Bitmap.createBitmap(clamped.width, clamped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(copy)
        canvas.drawBitmap(
            source,
            Rect(clamped.left, clamped.top, clamped.right, clamped.bottom),
            Rect(0, 0, clamped.width, clamped.height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return copy
    }

    /**
     * Rec için paylı kırpım: Det kutusu etrafına (yüksekliğin ~%18'i, 4-12 px)
     * kenar medyan rengiyle dolu pay eklenir. Sıkı kırpım harf kenarlarını
     * kesip "S"yi "G"ye çeviriyordu (yerel kanıt: sıkı "RUTYOUSEEMSURR",
     * paylı "BUTYOUSEEMSUPR"). Pay rengi sabiti beyaz değil kırpım kenar
     * medyanıdır (açık baloncukta beyaz, koyu baloncukta koyu — kontrast
     * korunur).
     */
    private fun copyRegionPadded(source: Bitmap, box: BubbleBox): Bitmap? {
        val clamped = box.clampTo(source.width, source.height)
        if (clamped.width < MIN_LINE_PX || clamped.height < MIN_LINE_PX) return null
        val pad = (clamped.height * 0.18f).roundToInt().coerceIn(4, 12)
        val expanded = clamped.expanded(pad, pad).clampTo(source.width, source.height)
        val fillColor = medianEdgeColor(source, clamped)
        val copy = Bitmap.createBitmap(expanded.width, expanded.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(copy)
        canvas.drawColor(fillColor)
        val offsetX = clamped.left - expanded.left
        val offsetY = clamped.top - expanded.top
        canvas.drawBitmap(
            source,
            Rect(clamped.left, clamped.top, clamped.right, clamped.bottom),
            Rect(offsetX, offsetY, offsetX + clamped.width, offsetY + clamped.height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return copy
    }

    /** Kutu kenar piksellerinin kanal bazlı medyan rengi. */
    private fun medianEdgeColor(source: Bitmap, box: BubbleBox): Int {
        val reds = mutableListOf<Int>()
        val greens = mutableListOf<Int>()
        val blues = mutableListOf<Int>()
        fun sample(x: Int, y: Int) {
            val pixel = source.getPixel(x, y)
            reds += android.graphics.Color.red(pixel)
            greens += android.graphics.Color.green(pixel)
            blues += android.graphics.Color.blue(pixel)
        }
        for (x in box.left until box.right) {
            sample(x, box.top)
            if (box.bottom - 1 > box.top) sample(x, box.bottom - 1)
        }
        for (y in box.top until box.bottom) {
            sample(box.left, y)
            if (box.right - 1 > box.left) sample(box.right - 1, y)
        }
        fun median(values: List<Int>): Int =
            if (values.isEmpty()) 255 else values.sorted()[values.size / 2]
        return android.graphics.Color.rgb(median(reds), median(greens), median(blues))
    }

    companion object {
        const val DET_SLOT = "paddle-det"
        const val REC_SLOT = "paddle-rec"
        const val MIN_LINE_PX = 3

        /**
         * Rec etkin genişlik tavanı (batch=1'de bile): T azami 200 adım
         * (1600/8) => çıktı ~15 MB ile sınırlı. Resmi aralık 3200'e çıksa da
         * mobil bellek güvenliği önceliklidir; uzun satırlar oran korunarak
         * bu genişliğe sığar.
         */
        const val MAX_EFFECTIVE_REC_WIDTH = 1600

        val REC_MEAN = floatArrayOf(0.5f, 0.5f, 0.5f)
        val REC_STD = floatArrayOf(0.5f, 0.5f, 0.5f)
    }
}
