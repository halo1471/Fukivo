package com.example.panelceviri.ml.detection

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectionPolicy
import com.example.panelceviri.domain.analysis.DetectionSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ESKİ ANA dedektör (Mod 1 "ONNX + ML Kit"): yalnız APK asset'i
 * `assets/bubble_detector.onnx` ile çalışır (Aşama 13.2'de Ascon kodu
 * `ml.detection.ascon.AsconBubbleDetector` paketine taşındı; bu sınıfın
 * birebir eski davranışı korur).
 *
 * Sınıflar `assets/bubble_labels.txt` (yoksa varsayılan 0:bubble,
 * 1:text_bubble, 2:text_free). Girdi/çıktı şekli session metadata'sından
 * okunur; YOLO `[1,4+nc,N]` / `[1,N,4+nc]` ve RT-DETR-v2
 * (boxes/labels/scores) çıktıları desteklenir. Tek session (Hilt singleton)
 * kullanılır, çıkarım `Dispatchers.Default` üzerindedir. Asset yoksa sessizce
 * boş liste döner; çağıran resolver ile ML Kit yedeğine düşer.
 */
@Singleton
class OnnxBubbleDetector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelStore: com.example.panelceviri.data.model.ModelStore,
) : BubbleDetector {

    override val name: String = DETECTOR_NAME

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var environment: OrtEnvironment? = null

    /** Eski (APK asset) ONNX modeli cihazda var mı? Mod 1 kullanılabilirliği. */
    fun isLegacyAssetAvailable(): Boolean = runCatching {
        context.assets.open(MODEL_ASSET).close()
        true
    }.getOrDefault(false)

    /** İndirilen eski ONNX dosyası (filesDir/models/onnx/bubble_detector.onnx). */
    fun legacyModelFile(): java.io.File =
        modelStore.fileFor(com.example.panelceviri.domain.detection.DetectionModelRegistry.ONNX_LEGACY)

    /** Asset veya indirilen dosya var mı? (asset önceliklidir.) */
    fun isLegacyModelAvailable(): Boolean = isLegacyAssetAvailable() ||
        runCatching { legacyModelFile().let { it.isFile && it.length() > 0L } }.getOrDefault(false)

    fun isModelAvailable(): Boolean = isLegacyModelAvailable()

    fun classLabels(): List<String> {
        val fromFile = runCatching {
            context.assets.open(LABELS_ASSET).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
            }
        }.getOrDefault(emptyList())
        if (fromFile.isEmpty()) return DEFAULT_CLASS_LABELS
        // "3:bubble" biçimi de, düz "bubble" biçimi de kabul edilir.
        val parsed = fromFile.map { line ->
            line.substringAfter(':', line).trim().ifBlank { line }
        }
        return parsed.ifEmpty { DEFAULT_CLASS_LABELS }
    }

    override suspend fun info(): DetectorInfo = withContext2 {
        val labels = classLabels()
        val available = isModelAvailable()
        if (!available) {
            return@withContext2 DetectorInfo(name, false, labels, DEFAULT_INPUT_SIZE, DEFAULT_INPUT_SIZE)
        }
        val shape = runCatching { ensureSession()?.inputShape() }.getOrNull()
        DetectorInfo(
            name = name,
            modelAvailable = true,
            classLabels = labels,
            inputWidth = shape?.getOrNull(3)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE,
            inputHeight = shape?.getOrNull(2)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE,
        )
    }

    override suspend fun detect(bitmap: Bitmap): List<RawDetection> {
        if (!isModelAvailable()) return emptyList()
        return mutex.withLock {
            withContext(Dispatchers.Default) {
                runCatching { detectInternal(bitmap) }
                    .onFailure { throwable ->
                        if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                        lastError =
                            "${throwable.javaClass.simpleName}: ${throwable.message ?: "bilinmeyen hata"}"
                        android.util.Log.w(TAG, "ONNX çıkarımı başarısız", throwable)
                    }
                    .getOrDefault(emptyList())
            }
        }
    }

    private val mutex = Mutex()

    // Son sayfa taramasının tanı sayaçları (Okuyucu debug bloğunda gösterilir;
    // Mod 1'in sessizce düştüğünü ADB'siz ortamda ayırt eder).
    @Volatile
    private var loadedSource: String? = null

    @Volatile
    private var sliceCount = 0

    @Volatile
    private var rawCandidates = 0

    @Volatile
    private var maxScoreOverall = 0f

    @Volatile
    private var lastError: String? = null

    /** Son oturum bilgisi (OK veya hata sınıfı+mesajı). */
    @Volatile
    private var sessionState: String? = null

    /** İlk girdinin adı+şekli (cihazda tanı satırına yazılır). */
    @Volatile
    private var inputInfo: String? = null

    /** Eşik öncesi ham aday sayısı (score>0.05). */
    @Volatile
    private var rawAbove005 = 0

    /** Eşik üstü (0.20) aday sayısı. */
    @Volatile
    private var aboveThreshold = 0

    /** İşlem öncesi ham max skor (eşik filtresi öncesi gözlem). */
    @Volatile
    private var rawMaxScore = 0f

    /** Son çalışmada okunan çıktı tensörü sayısı. */
    @Volatile
    private var lastOutputsCount = 0

    /** İlk çıktının tür+şekli (cihaz tanısında gösterilir). */
    @Volatile
    private var outputShapeText: String? = null

    /** Yeni sayfa taraması öncesi sayaçları sıfırlar (loadedSource korunur). */
    fun resetDiagnostics() {
        synchronized(this) {
            sliceCount = 0
            rawCandidates = 0
            maxScoreOverall = 0f
            lastError = null
            sessionState = null
            inputInfo = null
            rawAbove005 = 0
            aboveThreshold = 0
            rawMaxScore = 0f
            lastOutputsCount = 0
            outputShapeText = null
        }
    }

    /** Tam tanı özeti: kaynak/oturum/girdi/dilim/hamAday/eşikÜstü/maxScore/sonuç. */
    fun diagnosticSummary(): String {
        val session = sessionState ?: if (lastError != null) "Hata" else "yok"
        val error = lastError
        val counts = "kaynak=${loadedSource ?: "yok"} oturum=$session " +
            "girdi=${inputInfo ?: "yok"} dilim=$sliceCount hamAday(>0.05)=$rawAbove005 " +
            "eşikÜstü=$aboveThreshold aday=$rawCandidates " +
            "maxScore=${String.format(java.util.Locale.US, "%.3f", maxScoreOverall)} " +
            "rawMax=${String.format(java.util.Locale.US, "%.3f", rawMaxScore)} " +
            "outputs=$lastOutputsCount ilkÇıktı=${outputShapeText ?: "yok"}"
        return if (error != null) "Hata: $error ($counts)" else "ONNX tanı: $counts"
    }

    private suspend fun withContext2(block: suspend () -> DetectorInfo): DetectorInfo =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { block() }

    private fun detectInternal(bitmap: Bitmap): List<RawDetection> {
        val activeSession = ensureSession() ?: run {
            lastError = "Oturum kurulamadı (ensureSession null)"
            return emptyList()
        }
        val env = environment ?: run {
            lastError = "ONNX ortamı yok"
            return emptyList()
        }
        val shape = activeSession.inputShape()
        val inputWidth = shape.getOrNull(3)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE
        val inputHeight = shape.getOrNull(2)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE
        val inputName = activeSession.inputInfo.keys.firstOrNull() ?: run {
            lastError = "Girdi adı okunamadı"
            return emptyList()
        }
        if (inputInfo == null) {
            val shapeText = shape.joinToString(",")
            inputInfo = "$inputName [$shapeText]"
        }
        if (sessionState == null) sessionState = "OK"
        // RT-DETR-v2 (ogkalu) çift girdi ister: images + orig_target_sizes [W,H]
        // ve resmi ön-işleme 640x640 STRETCH'tir (letterbox değil). Yalnız bu
        // imzaya sahip session'da devreye girer; tek girdili eski YOLO yolu
        // merkez letterbox ile aynen korunur (Baş Mimar şartı 4).
        val absoluteBoxes = ORIG_TARGET_SIZES_INPUT in activeSession.inputInfo

        val scale = min(inputWidth.toFloat() / bitmap.width, inputHeight.toFloat() / bitmap.height)
        val scaledWidth = max(1, (bitmap.width * scale).roundToInt())
        val scaledHeight = max(1, (bitmap.height * scale).roundToInt())
        val padX = (inputWidth - scaledWidth) / 2
        val padY = (inputHeight - scaledHeight) / 2

        val letterboxed = Bitmap.createBitmap(inputWidth, inputHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(letterboxed)
            canvas.drawColor(Color.rgb(114, 114, 114))
            val scaled = if (absoluteBoxes) {
                Bitmap.createScaledBitmap(bitmap, inputWidth, inputHeight, true)
            } else {
                Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
            }
            try {
                canvas.drawBitmap(
                    scaled,
                    if (absoluteBoxes) 0f else padX.toFloat(),
                    if (absoluteBoxes) 0f else padY.toFloat(),
                    Paint(Paint.FILTER_BITMAP_FLAG),
                )
            } finally {
                scaled.recycle()
            }
            val pixels = IntArray(inputWidth * inputHeight)
            letterboxed.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
            val input = FloatArray(3 * inputWidth * inputHeight)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                input[i] = Color.red(pixel) / 255f
                input[inputWidth * inputHeight + i] = Color.green(pixel) / 255f
                input[2 * inputWidth * inputHeight + i] = Color.blue(pixel) / 255f
            }
            val tensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(1, 3, inputHeight.toLong(), inputWidth.toLong()),
            )
            // Çift girdi besleme: orig_target_sizes yalnız RT-DETR imzasında.
            var sizesTensor: OnnxTensor? = null
            val feed = mutableMapOf<String, OnnxTensor>(inputName to tensor)
            if (absoluteBoxes) {
                sizesTensor = OnnxTensor.createTensor(
                    env,
                    java.nio.LongBuffer.wrap(
                        longArrayOf(bitmap.width.toLong(), bitmap.height.toLong()),
                    ),
                    longArrayOf(1, 2),
                )
                feed[ORIG_TARGET_SIZES_INPUT] = sizesTensor
            }
            val labels = classLabels()
            try {
                activeSession.run(feed).use { results ->
                    val outputs = mutableListOf<NamedTensor>()
                    val outputNames = activeSession.outputInfo.keys.toList()
                    for (index in 0 until results.size()) {
                        val value = results[index]
                        // Çalışma anı şekli öncelikli (metadata dinamik boyutlarda boş dönebilir).
                        val runtimeShape = (value as? OnnxTensor)?.info?.shape
                            ?.map { it.toInt() } ?: emptyList()
                        val outputShape = runtimeShape.ifEmpty {
                            (activeSession.outputInfo.values.toList().getOrNull(index) as? TensorInfo)
                                ?.shape?.map { it.toInt() } ?: emptyList()
                        }
                        val name = outputNames.getOrNull(index) ?: "output$index"
                        val flat = if (value is OnnxTensor) {
                            readTensorValues(value)
                        } else {
                            flattenValue(value.value)
                        }
                        if (flat == null) {
                            lastError = "Çıktı okunamadı: $name (${value.javaClass.simpleName})"
                            android.util.Log.w(TAG, lastError ?: "bilinmeyen hata")
                        } else if (outputShape.isNotEmpty()) {
                            outputs += NamedTensor(name, outputShape, flat)
                        }
                    }
                    val parsed = parseOutputs(
                        outputs = outputs,
                        labels = labels,
                        inputWidth = inputWidth,
                        inputHeight = inputHeight,
                        padX = padX,
                        padY = padY,
                        scale = scale,
                        bitmapWidth = bitmap.width,
                        bitmapHeight = bitmap.height,
                        absoluteBoxes = absoluteBoxes,
                    )
                    sliceCount++
                    rawCandidates += parsed.size
                    aboveThreshold += parsed.size
                    lastOutputsCount = outputs.size
                    if (parsed.isNotEmpty()) lastError = null
                    parsed.maxOfOrNull { it.score }?.let { sliceMax ->
                        if (sliceMax > maxScoreOverall) maxScoreOverall = sliceMax
                        if (sliceMax > rawMaxScore) rawMaxScore = sliceMax
                    }
                    return parsed
                }
            } finally {
                runCatching { tensor.close() }
                runCatching { sizesTensor?.close() }
            }
        } finally {
            letterboxed.recycle()
        }
    }

    private data class NamedTensor(val name: String, val shape: List<Int>, val values: FloatArray)

    private fun parseOutputs(
        outputs: List<NamedTensor>,
        labels: List<String>,
        inputWidth: Int,
        inputHeight: Int,
        padX: Int,
        padY: Int,
        scale: Float,
        bitmapWidth: Int,
        bitmapHeight: Int,
        absoluteBoxes: Boolean = false,
    ): List<RawDetection> {
        val candidates = mutableListOf<RawDetection>()

        fun typeForClass(classIndex: Int): BubbleType {
            // ogkalu README: 0=bubble, 1=text_bubble (sıkı iç kutu), 2=text_free.
            // Mutlak dalda indeks doğrudan eşlenir; eski YOLO etiketi label listesinden.
            if (absoluteBoxes) {
                return when (classIndex) {
                    2 -> BubbleType.FREE_TEXT
                    else -> BubbleType.BUBBLE
                }
            }
            val label = labels.getOrNull(classIndex)?.lowercase().orEmpty()
            return when {
                label.contains("sfx") -> BubbleType.SFX
                label == "text_free" || label == "free_text" || label == "free" ->
                    BubbleType.FREE_TEXT
                else -> BubbleType.BUBBLE
            }
        }

        fun toBitmapBox(x1: Float, y1: Float, x2: Float, y2: Float): BubbleBox? {
            var left = (x1 - padX) / scale
            var top = (y1 - padY) / scale
            var right = (x2 - padX) / scale
            var bottom = (y2 - padY) / scale
            // Normalize çıktı (0..1) ise önce girdi boyutuna çevir.
            if (max(left, right) <= 1.5f && max(top, bottom) <= 1.5f) {
                left = (left * inputWidth - padX) / scale
                right = (right * inputWidth - padX) / scale
                top = (top * inputHeight - padY) / scale
                bottom = (bottom * inputHeight - padY) / scale
            }
            val box = BubbleBox.of(
                left.roundToInt(),
                top.roundToInt(),
                right.roundToInt(),
                bottom.roundToInt(),
            ).clampTo(bitmapWidth, bitmapHeight)
            return if (box.width >= MIN_BOX_PX && box.height >= MIN_BOX_PX) box else null
        }

        fun addCandidate(cx: Float, cy: Float, w: Float, h: Float, score: Float, classIndex: Int, xywh: Boolean) {
            // Tanı: eşik öncesi ham aday sayacı (score>0.05).
            if (score > 0.05f) rawAbove005++
            if (score < DetectionPolicy.RESCUE_CONFIDENCE) return
            val x1: Float
            val y1: Float
            val x2: Float
            val y2: Float
            if (xywh) {
                x1 = cx - w / 2f; y1 = cy - h / 2f; x2 = cx + w / 2f; y2 = cy + h / 2f
            } else {
                x1 = cx; y1 = cy; x2 = w; y2 = h
            }
            val box = if (absoluteBoxes) {
                // RT-DETR-v2 (ogkalu): kutular orig_target_sizes ile orijinal
                // bitmap koordinatlarındadır; letterbox dönüşümü uygulanmaz.
                val absolute = BubbleBox.of(
                    x1.roundToInt(),
                    y1.roundToInt(),
                    x2.roundToInt(),
                    y2.roundToInt(),
                ).clampTo(bitmapWidth, bitmapHeight)
                if (absolute.width >= MIN_BOX_PX && absolute.height >= MIN_BOX_PX) absolute else null
            } else {
                toBitmapBox(x1, y1, x2, y2)
            } ?: return
            candidates += RawDetection(box, typeForClass(classIndex), DetectionSource.ONNX, score)
        }

        // RT-DETR-v2: [1,N,4] boxes + labels/scores (sırasıyla [1,N] tensörler).
        val rtdetrBoxes = outputs.firstOrNull { it.shape.size == 3 && it.shape[2] == 4 }
        val rtdetrLabels = outputs.firstOrNull {
            (it.name.contains("label", ignoreCase = true)) && it.values.size == rtdetrBoxes?.values?.size?.div(4)
        }
        val rtdetrScores = outputs.firstOrNull {
            (it.name.contains("score", ignoreCase = true) || it.name.contains("prob", ignoreCase = true)) &&
                it.values.size == rtdetrBoxes?.values?.size?.div(4)
        }
        if (rtdetrBoxes != null && rtdetrLabels != null && rtdetrScores != null) {
            val count = rtdetrBoxes.shape[1]
            for (i in 0 until count) {
                val offset = i * 4
                addCandidate(
                    cx = rtdetrBoxes.values.getOrElse(offset) { 0f },
                    cy = rtdetrBoxes.values.getOrElse(offset + 1) { 0f },
                    w = rtdetrBoxes.values.getOrElse(offset + 2) { 0f },
                    h = rtdetrBoxes.values.getOrElse(offset + 3) { 0f },
                    score = rtdetrScores.values.getOrElse(i) { 0f },
                    classIndex = rtdetrLabels.values.getOrElse(i) { 0f }.roundToInt(),
                    xywh = false,
                )
            }
            return candidates
        }

        for (output in outputs) {
            val shape = output.shape
            if (shape.size != 3) continue
            val dim1 = shape[1]
            val dim2 = shape[2]
            // [1, 4+nc, N] (YOLO düz)
            if (dim1 >= 5 && dim2 > 4) {
                val numClasses = dim1 - 4
                val count = dim2
                for (i in 0 until count) {
                    var bestScore = 0f
                    var bestClass = 0
                    for (c in 0 until numClasses) {
                        val value = output.values.getOrElse(c * count + i) { 0f }
                        if (value > bestScore) {
                            bestScore = value
                            bestClass = c
                        }
                    }
                    addCandidate(
                        cx = output.values.getOrElse(i) { 0f },
                        cy = output.values.getOrElse(count + i) { 0f },
                        w = output.values.getOrElse(2 * count + i) { 0f },
                        h = output.values.getOrElse(3 * count + i) { 0f },
                        score = bestScore,
                        classIndex = bestClass,
                        xywh = true,
                    )
                }
            } else if (dim2 >= 5) {
                // [1, N, 4+nc] (YOLO transpoze)
                val rowSize = dim2
                val count = dim1
                for (i in 0 until count) {
                    val base = i * rowSize
                    var bestScore = 0f
                    var bestClass = 0
                    for (c in 4 until rowSize) {
                        val value = output.values.getOrElse(base + c) { 0f }
                        if (value > bestScore) {
                            bestScore = value
                            bestClass = c - 4
                        }
                    }
                    addCandidate(
                        cx = output.values.getOrElse(base) { 0f },
                        cy = output.values.getOrElse(base + 1) { 0f },
                        w = output.values.getOrElse(base + 2) { 0f },
                        h = output.values.getOrElse(base + 3) { 0f },
                        score = bestScore,
                        classIndex = bestClass,
                        xywh = true,
                    )
                }
            }
        }
        return candidates
    }

    /**
     * Çıktı tensörünü TensorInfo.type'a göre doğru tamponla okur (ORT 1.20):
     * FLOAT->floatBuffer, INT64->longBuffer, INT32->intBuffer. Tip uyumsuz
     * tampon null döner (Kotlin platform tipi bunu gizleyip NPE'e çevirir);
     * bu yüzden önce tip seçilir, tampon null ise zincire girilmez.
     * Okunamayan çıktı lastError'a yazılır; hiçbiri sessizce geçilmez.
     */
    private fun readTensorValues(tensor: OnnxTensor): FloatArray? {
        val info = tensor.info
        if (outputShapeText == null) {
            val shapeText = info?.shape?.joinToString(",") ?: "?"
            val typeName = info?.type?.name ?: "?"
            outputShapeText = "$typeName [$shapeText]"
        }
        val branch = bufferBranchFor(info?.type?.name)
        val fromBuffer: FloatArray? = when (branch) {
            TensorBufferBranch.FLOAT -> runCatching {
                tensor.floatBuffer?.duplicate()?.let { buffer ->
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }.getOrNull()
            TensorBufferBranch.LONG -> runCatching {
                tensor.longBuffer?.duplicate()?.let { buffer ->
                    FloatArray(buffer.remaining()) { buffer.get().toFloat() }
                }
            }.getOrNull()
            TensorBufferBranch.INT -> runCatching {
                tensor.intBuffer?.duplicate()?.let { buffer ->
                    FloatArray(buffer.remaining()) { buffer.get().toFloat() }
                }
            }.getOrNull()
            TensorBufferBranch.VALUE -> null
        }
        if (fromBuffer != null) return fromBuffer
        val fallback = flattenValue(runCatching { tensor.value }.getOrNull())
        if (fallback == null) {
            lastError = "Çıktı tensörü okunamadı (tip=${info?.type?.name}, dal=$branch)"
            android.util.Log.w(TAG, lastError ?: "bilinmeyen hata")
        }
        return fallback
    }

    /** TensorInfo.type adından tampon dalı seçimi (saf; birim test edilebilir). */
    internal enum class TensorBufferBranch { FLOAT, LONG, INT, VALUE }

    private fun flattenValue(value: Any?): FloatArray? {
        if (value == null) return null
        return when (value) {
            is FloatArray -> value
            is LongArray -> FloatArray(value.size) { value[it].toFloat() }
            is IntArray -> FloatArray(value.size) { value[it].toFloat() }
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

    /** Açık oturumu kapatır (model silinince bellekten düşürülür). */
    fun releaseSession() {
        synchronized(this) {
            runCatching { session?.close() }
            session = null
            environment = null
        }
    }

    private fun ensureSession(): OrtSession? {
        session?.let { return it }
        return synchronized(this) {
            session?.let { return@synchronized it }
            val created = runCatching {
                val env = OrtEnvironment.getEnvironment()
                environment = env
                // Asset öncelikli; yoksa indirilen filesDir/models/onnx dosyası.
                val fromAsset = isLegacyAssetAvailable()
                val bytes = if (fromAsset) {
                    context.assets.open(MODEL_ASSET).use { it.readBytes() }
                } else {
                    legacyModelFile().readBytes()
                }
                loadedSource = if (fromAsset) {
                    "asset:$MODEL_ASSET"
                } else {
                    "dosya:${legacyModelFile().absolutePath}"
                }
                // Pil optimizasyonu (#56): ONNX iş parçacığı sayısını sınırla.
                val options = OrtSession.SessionOptions()
                options.setIntraOpNumThreads(INTRA_OP_THREADS)
                options.setInterOpNumThreads(INTER_OP_THREADS)
                options.use { env.createSession(bytes, it) }.also { session = it }
            }.onFailure { throwable ->
                if (throwable !is kotlinx.coroutines.CancellationException) {
                    lastError =
                        "${throwable.javaClass.simpleName}: ${throwable.message ?: "bilinmeyen hata"}"
                    sessionState = "Hata:${throwable.javaClass.simpleName}"
                    android.util.Log.w(TAG, "ONNX oturumu kurulamadı", throwable)
                }
            }.getOrNull()
            created
        }
    }

    private fun OrtSession.inputShape(): List<Int> =
        (inputInfo.values.firstOrNull() as? TensorInfo)?.shape?.map { it.toInt() } ?: emptyList()

    companion object {
        private const val TAG = "OnnxBubble"
        const val DETECTOR_NAME = "ONNX"
        const val MODEL_ASSET = "bubble_detector.onnx"
        const val ORIG_TARGET_SIZES_INPUT = "orig_target_sizes"
        const val LABELS_ASSET = "bubble_labels.txt"
        const val DEFAULT_INPUT_SIZE = 640
        const val MIN_BOX_PX = 8
        const val INTRA_OP_THREADS = 2
        const val INTER_OP_THREADS = 1

        val DEFAULT_CLASS_LABELS: List<String> = listOf("bubble", "text_bubble", "text_free")

        internal fun bufferBranchFor(typeName: String?): TensorBufferBranch = when (typeName?.uppercase()) {
            "FLOAT" -> TensorBufferBranch.FLOAT
            "INT64" -> TensorBufferBranch.LONG
            "INT32" -> TensorBufferBranch.INT
            else -> TensorBufferBranch.VALUE
        }
    }
}
