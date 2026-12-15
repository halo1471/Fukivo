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
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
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
 * Cihaz içi ONNX baloncuk dedektörü.
 *
 * Model `assets/bubble_detector.onnx`, sınıflar `assets/bubble_labels.txt`
 * (yoksa varsayılan 0:bubble, 1:text_bubble, 2:text_free). Girdi/çıktı şekli
 * session metadata'sından okunur; YOLO `[1,4+nc,N]` / `[1,N,4+nc]` ve
 * RT-DETR-v2 (boxes/labels/scores) çıktıları desteklenir. Tek session
 * (Hilt singleton) kullanılır, çıkarım `Dispatchers.Default` üzerindedir.
 * Model yoksa sessizce boş liste döner; çağıran ML Kit yedeğine düşer.
 */
@Singleton
class OnnxBubbleDetector @Inject constructor(
    @ApplicationContext private val context: Context,
) : BubbleDetector {

    override val name: String = DETECTOR_NAME

    private val mutex = Mutex()

    private val sessionHolder = OnnxSessionHolder()

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var environment: OrtEnvironment? = null

    /** Ascon modeli `filesDir/models/` altına indirildiyse hazırdır (APK'ya gömülmez). */
    fun asconModelFile(): File =
        File(context.filesDir, ASCON_MODEL_DIR + File.separator + DetectionModelRegistry.ASCON_BUBBLE.fileName)

    fun isAsconAvailable(): Boolean = runCatching {
        asconModelFile().let { it.isFile && it.length() > 0L }
    }.getOrDefault(false)

    fun isModelAvailable(): Boolean = isAsconAvailable() || runCatching {
        context.assets.open(MODEL_ASSET).close()
        true
    }.getOrDefault(false)

    /** Eski (APK asset) ONNX modeli cihazda var mı? Mod 1 kullanılabilirliği. */
    fun isLegacyAssetAvailable(): Boolean = runCatching {
        context.assets.open(MODEL_ASSET).close()
        true
    }.getOrDefault(false)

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

    override suspend fun info(): DetectorInfo = withContext(Dispatchers.IO) {
        val labels = classLabels()
        val available = isModelAvailable()
        if (!available) {
            return@withContext DetectorInfo(name, false, labels, DEFAULT_INPUT_SIZE, DEFAULT_INPUT_SIZE)
        }
        val shape = runCatching {
            if (isAsconAvailable()) {
                ensureAsconSession()?.let { sessionHolder.inputShape() }
            } else {
                ensureSession()?.inputShape()
            }
        }.getOrNull()
        DetectorInfo(
            name = name,
            modelAvailable = true,
            classLabels = labels,
            inputWidth = shape?.getOrNull(3)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE,
            inputHeight = shape?.getOrNull(2)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE,
        )
    }

    override suspend fun detect(bitmap: Bitmap): List<RawDetection> = detect(bitmap, includeTextFree = false)

    /**
     * Ascon sınıf ayrımıyla algılama. `includeTextFree` kapalıyken (varsayılan)
     * baloncuk dışı/anlatı kutuları elenir ([BubbleTextReconciler]); açıkken
     * `text_free` kutuları FREE_TEXT olarak döner.
     */
    suspend fun detect(bitmap: Bitmap, includeTextFree: Boolean): List<RawDetection> {
        if (!isModelAvailable()) return emptyList()
        return mutex.withLock {
            withContext(Dispatchers.Default) {
                runCatching {
                    if (isAsconAvailable()) {
                        detectAscon(bitmap, includeTextFree)
                    } else {
                        detectLegacy(bitmap)
                    }
                }.getOrDefault(emptyList())
            }
        }
    }

    /**
     * Açık ONNX oturumlarını kapatır (Aşama 13.1: model silinince bellekten
     * düşürülür). Çalışan bir çıkarım varsa bitmesi beklenir.
     */
    suspend fun releaseSessions() {
        mutex.withLock {
            sessionHolder.close()
            runCatching { session?.close() }
            session = null
            environment = null
        }
    }

    private suspend fun ensureAsconSession(): OrtSession? {
        val file = asconModelFile()
        if (!file.isFile) return null
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        return sessionHolder.obtain(key) { file.readBytes() }
    }

    private suspend fun detectAscon(bitmap: Bitmap, includeTextFree: Boolean): List<RawDetection> {
        val activeSession = ensureAsconSession() ?: return emptyList()
        val env = sessionHolder.environmentOrNull() ?: return emptyList()
        val shape = sessionHolder.inputShape()
        val inputHeight = shape.getOrNull(2)?.takeIf { it > 0 } ?: ASCON_INPUT_SIZE
        val inputWidth = shape.getOrNull(3)?.takeIf { it > 0 } ?: ASCON_INPUT_SIZE
        val inputName = activeSession.inputInfo.keys.firstOrNull() ?: return emptyList()

        val scale = min(inputWidth.toFloat() / bitmap.width, inputHeight.toFloat() / bitmap.height)
        val scaledWidth = max(1, (bitmap.width * scale).roundToInt()).coerceAtMost(inputWidth)
        val scaledHeight = max(1, (bitmap.height * scale).roundToInt()).coerceAtMost(inputHeight)
        val letterboxed = Bitmap.createBitmap(inputWidth, inputHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(letterboxed)
            canvas.drawColor(Color.rgb(114, 114, 114))
            val scaled = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
            try {
                // Ascon sağ/alt letterbox: görüntü sol üstte.
                canvas.drawBitmap(scaled, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            } finally {
                scaled.recycle()
            }
            val pixels = IntArray(inputWidth * inputHeight)
            letterboxed.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
            val plane = inputWidth * inputHeight
            val input = FloatArray(3 * plane)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                // Ascon BGR 0..255 normalizasyonsuz bekler.
                input[i] = Color.blue(pixel).toFloat()
                input[plane + i] = Color.green(pixel).toFloat()
                input[2 * plane + i] = Color.red(pixel).toFloat()
            }
            val tensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(1, 3, inputHeight.toLong(), inputWidth.toLong()),
            )
            try {
                activeSession.run(mapOf(inputName to tensor)).use { results ->
                    if (results.size() == 0) return emptyList()
                    val flat = flattenValue(results[0].value) ?: return emptyList()
                    val regions = AsconYoloXDecoder.decode(
                        output = flat,
                        sourceWidth = bitmap.width,
                        sourceHeight = bitmap.height,
                        scale = scale,
                        padLeft = 0,
                        padTop = 0,
                    )
                    val reconciled = BubbleTextReconciler.reconcile(regions, includeTextFree)
                    return reconciled.map { region ->
                        RawDetection(
                            box = region.box,
                            type = when (region.kind) {
                                com.example.panelceviri.domain.analysis.DetectionRegionKind.TEXT_FREE ->
                                    BubbleType.FREE_TEXT
                                else -> BubbleType.BUBBLE
                            },
                            detectionSource = DetectionSource.ONNX,
                            score = region.score,
                        )
                    }
                }
            } finally {
                runCatching { tensor.close() }
            }
        } finally {
            letterboxed.recycle()
        }
        @Suppress("UNREACHABLE_CODE")
        return emptyList()
    }

    private fun detectLegacy(bitmap: Bitmap): List<RawDetection> =
        detectInternal(bitmap)

    private fun detectInternal(bitmap: Bitmap): List<RawDetection> {
        val activeSession = ensureSession() ?: return emptyList()
        val env = environment ?: return emptyList()
        val shape = activeSession.inputShape()
        val inputWidth = shape.getOrNull(3)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE
        val inputHeight = shape.getOrNull(2)?.takeIf { it > 0 } ?: DEFAULT_INPUT_SIZE
        val inputName = activeSession.inputInfo.keys.firstOrNull() ?: return emptyList()

        val scale = min(inputWidth.toFloat() / bitmap.width, inputHeight.toFloat() / bitmap.height)
        val scaledWidth = max(1, (bitmap.width * scale).roundToInt())
        val scaledHeight = max(1, (bitmap.height * scale).roundToInt())
        val padX = (inputWidth - scaledWidth) / 2
        val padY = (inputHeight - scaledHeight) / 2

        val letterboxed = Bitmap.createBitmap(inputWidth, inputHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(letterboxed)
            canvas.drawColor(Color.rgb(114, 114, 114))
            val scaled = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
            try {
                canvas.drawBitmap(scaled, padX.toFloat(), padY.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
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
            val labels = classLabels()
            try {
                activeSession.run(mapOf(inputName to tensor)).use { results ->
                    val outputs = mutableListOf<NamedTensor>()
                    val outputNames = activeSession.outputInfo.keys.toList()
                    for (index in 0 until results.size()) {
                        val value = results[index]
                        val outputShape = (activeSession.outputInfo.values.toList().getOrNull(index) as? TensorInfo)
                            ?.shape?.map { it.toInt() } ?: emptyList()
                        val name = outputNames.getOrNull(index) ?: "output$index"
                        val flat = flattenValue(value.value)
                        if (flat != null && outputShape.isNotEmpty()) {
                            outputs += NamedTensor(name, outputShape, flat)
                        }
                    }
                    return parseOutputs(
                        outputs = outputs,
                        labels = labels,
                        inputWidth = inputWidth,
                        inputHeight = inputHeight,
                        padX = padX,
                        padY = padY,
                        scale = scale,
                        bitmapWidth = bitmap.width,
                        bitmapHeight = bitmap.height,
                    )
                }
            } finally {
                runCatching { tensor.close() }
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
    ): List<RawDetection> {
        val candidates = mutableListOf<RawDetection>()

        fun typeForClass(classIndex: Int): BubbleType {
            val label = labels.getOrNull(classIndex)?.lowercase().orEmpty()
            return when {
                label.contains("sfx") -> BubbleType.SFX
                label.contains("free") -> BubbleType.FREE_TEXT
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
            val box = toBitmapBox(x1, y1, x2, y2) ?: return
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

    private fun ensureSession(): OrtSession? {
        session?.let { return it }
        return synchronized(this) {
            session?.let { return@synchronized it }
            val created = runCatching {
                val env = OrtEnvironment.getEnvironment()
                environment = env
                val bytes = context.assets.open(MODEL_ASSET).use { it.readBytes() }
                // Pil optimizasyonu (#56): ONNX iş parçacığı sayısını sınırla.
                val options = OrtSession.SessionOptions()
                options.setIntraOpNumThreads(INTRA_OP_THREADS)
                options.setInterOpNumThreads(INTER_OP_THREADS)
                options.use { env.createSession(bytes, it) }.also { session = it }
            }.getOrNull()
            created
        }
    }

    private fun OrtSession.inputShape(): List<Int> =
        (inputInfo.values.firstOrNull() as? TensorInfo)?.shape?.map { it.toInt() } ?: emptyList()

    companion object {
        const val DETECTOR_NAME = "ONNX"
        const val MODEL_ASSET = "bubble_detector.onnx"
        const val LABELS_ASSET = "bubble_labels.txt"
        const val DEFAULT_INPUT_SIZE = 640
        const val ASCON_INPUT_SIZE = 448
        const val ASCON_MODEL_DIR = "models"
        const val MIN_BOX_PX = 8
        const val INTRA_OP_THREADS = 2
        const val INTER_OP_THREADS = 1

        val DEFAULT_CLASS_LABELS: List<String> = listOf("bubble", "text_bubble", "text_free")
    }
}
