package com.example.panelceviri.ml.detection.ascon

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import com.example.panelceviri.data.model.ModelStore
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import com.example.panelceviri.ml.detection.RawDetection
import com.example.panelceviri.ml.detection.OnnxSessionHolder
import dagger.hilt.android.qualifiers.ApplicationContext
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
 * Ascon baloncuk dedektörü (Aşama 13.2 izolasyon; eski OnnxBubbleDetector'dan
 * çıkarıldı). Yalnız `filesDir/models/ascon/` altındaki indirilmiş/içe
 * aktarılmış Ascon int8 modeliyle çalışır; model yoksa sessizce boş liste
 * döner ve çağıran yedeğe düşer ([com.example.panelceviri.domain.analysis.DetectionModeResolver]).
 *
 * Model çıktısı `[1,4116,8]` (cx,cy,w,h,objectness,c0,c1,c2); girdi BGR
 * 0..255 normalizasyonsuz, sağ/alt letterbox. Yerel onnxruntime kanıtı:
 * düzen ve skor dağılımı doğrulandı (sentetik baloncuklar @0.40 → ~70 aday).
 *
 * Tanısal loglar (Sorun 2 kanıt toplama): her dilimde boyut/ölçek, sınıf
 * bazında ham aday sayısı (eşik öncesi/sonrası), max skor, NMS sonrası sayı.
 */
@Singleton
class AsconBubbleDetector @Inject constructor(
    @ApplicationContext private val context: android.content.Context,
    private val modelStore: ModelStore,
) : com.example.panelceviri.ml.detection.BubbleDetector {

    private val mutex = Mutex()
    private val sessionHolder = OnnxSessionHolder()

    // Son sayfa taramasının tanı sayaçları (Okuyucu debug bloğunda gösterilir;
    // ADB'siz LDPlayer'da Ascon 0-kutu sebebini tek bakışta gösterir).
    @Volatile
    private var sliceCount = 0

    @Volatile
    private var rawTotal = 0

    @Volatile
    private var abovePrimaryTotal = 0

    @Volatile
    private var reconciledTotal = 0

    @Volatile
    private var maxScoreOverall = 0f

    @Volatile
    private var lastError: String? = null

    /** Yeni sayfa taraması öncesi sayaçları sıfırlar. */
    suspend fun resetDiagnostics() {
        mutex.withLock {
            sliceCount = 0
            rawTotal = 0
            abovePrimaryTotal = 0
            reconciledTotal = 0
            maxScoreOverall = 0f
            lastError = null
        }
    }

    /** Dilim/ham/eşik/NMS özeti ya da ilk hata metni (UI'da aynen gösterilir). */
    fun diagnosticSummary(): String {
        val error = lastError
        val counts = "dilim=$sliceCount ham=$rawTotal eşikÜstü0.40=$abovePrimaryTotal " +
            "maxScore=${String.format(java.util.Locale.US, "%.3f", maxScoreOverall)} " +
            "sonuç=$reconciledTotal"
        return if (error != null) "Hata: $error ($counts)" else "Ascon tanı: $counts"
    }

    override val name: String = DETECTOR_NAME

    override suspend fun info(): com.example.panelceviri.ml.detection.DetectorInfo {
        val shape = sessionHolder.inputShape()
        return com.example.panelceviri.ml.detection.DetectorInfo(
            name = name,
            modelAvailable = isAvailable(),
            classLabels = listOf("bubble", "text_bubble", "text_free"),
            inputWidth = shape.getOrNull(3)?.takeIf { it > 0 } ?: ASCON_INPUT_SIZE,
            inputHeight = shape.getOrNull(2)?.takeIf { it > 0 } ?: ASCON_INPUT_SIZE,
        )
    }

    /** Eski BubbleDetector arayüzü: text_free varsayılan kapalı. */
    override suspend fun detect(bitmap: Bitmap): List<RawDetection> =
        detect(bitmap, includeTextFree = false)

    fun asconModelFile(): java.io.File = modelStore.fileFor(
        DetectionModelRegistry.ASCON_BUBBLE,
    )

    fun isAvailable(): Boolean = runCatching {
        asconModelFile().isFile && asconModelFile().length() > 0L
    }.getOrDefault(false)

    /**
     * Ascon sınıf ayrımıyla algılama. `includeTextFree` kapalıyken (varsayılan)
     * baloncuk dışı/anlatı kutuları elenir ([BubbleTextReconciler]); açıkken
     * `text_free` kutuları FREE_TEXT olarak döner.
     */
    suspend fun detect(bitmap: Bitmap, includeTextFree: Boolean): List<RawDetection> =
        mutex.withLock {
            withContext(Dispatchers.Default) {
                runCatching { modelStore.ensureMigrated() }
                if (!isAvailable()) return@withContext emptyList()
                runCatching { detectInternal(bitmap, includeTextFree) }
                    .onFailure { throwable ->
                        if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                        lastError =
                            "${throwable.javaClass.simpleName}: ${throwable.message ?: "bilinmeyen hata"}"
                        Log.w(TAG, "Ascon çıkarımı başarısız; yedeğe düşülüyor", throwable)
                    }
                    .getOrDefault(emptyList())
            }
        }

    /**
     * Açık ONNX oturumunu kapatır (model silinince/mod değişince bellekten
     * düşürülür; Aşama 13.1).
     */
    suspend fun releaseSessions() {
        mutex.withLock { sessionHolder.close() }
    }

    private suspend fun detectInternal(bitmap: Bitmap, includeTextFree: Boolean): List<RawDetection> {
        val activeSession = ensureSession()
        if (activeSession == null) {
            val file = asconModelFile()
            if (file.isFile) {
                lastError = "OrtSession oluşturulamadı (dosya var: ${file.absolutePath})"
                Log.w(TAG, lastError ?: "bilinmeyen hata")
            }
            return emptyList()
        }
        val env = sessionHolder.environmentOrNull()
        if (env == null) {
            lastError = "ONNX Runtime ortamı alınamadı"
            Log.w(TAG, lastError ?: "bilinmeyen hata")
            return emptyList()
        }
        val shape = sessionHolder.inputShape()
        val inputHeight = shape.getOrNull(2)?.takeIf { it > 0 } ?: ASCON_INPUT_SIZE
        val inputWidth = shape.getOrNull(3)?.takeIf { it > 0 } ?: ASCON_INPUT_SIZE
        val inputName = activeSession.inputInfo.keys.firstOrNull()
        if (inputName == null) {
            lastError = "Ascon girdi adı okunamadı"
            Log.w(TAG, lastError ?: "bilinmeyen hata")
            return emptyList()
        }

        // Kare tiling (896px karo, %25 bindirme): 1500px dilimi tek letterbox'a
        // ezmek yerine her karo 448'e ölçeklenir; kutular karo ofsetiyle sayfa
        // koordinatına çevrilip sınıf başına global NMS uygulanır.
        val originsX = AsconYoloXDecoder.tileOrigins(bitmap.width)
        val originsY = AsconYoloXDecoder.tileOrigins(bitmap.height)
        val allRegions = mutableListOf<com.example.panelceviri.domain.analysis.DetectionRegion>()
        for (originY in originsY) {
            for (originX in originsX) {
                val tileWidth = minOf(AsconYoloXDecoder.TILE_SIZE_PX, bitmap.width - originX)
                val tileHeight = minOf(AsconYoloXDecoder.TILE_SIZE_PX, bitmap.height - originY)
                val ownedTile = if (
                    originX == 0 && originY == 0 &&
                    tileWidth == bitmap.width && tileHeight == bitmap.height
                ) {
                    null
                } else {
                    copyTileRegion(bitmap, originX, originY, tileWidth, tileHeight)
                }
                val tileBitmap = ownedTile ?: bitmap
                try {
                    val tileRegions = decodeTile(
                        tileBitmap,
                        activeSession,
                        env,
                        inputName,
                        inputWidth,
                        inputHeight,
                    )
                    if (tileRegions != null) {
                        allRegions += tileRegions.map { region ->
                            region.copy(
                                box = com.example.panelceviri.domain.analysis.BubbleBox.of(
                                    region.box.left + originX,
                                    region.box.top + originY,
                                    region.box.right + originX,
                                    region.box.bottom + originY,
                                ),
                            )
                        }
                    }
                } finally {
                    ownedTile?.recycle()
                }
            }
        }
        val rawRegions = nmsGlobal(allRegions)
        val reconciled = BubbleTextReconciler.reconcile(rawRegions, includeTextFree)
        sliceCount += originsX.size * originsY.size
        rawTotal += allRegions.size
        abovePrimaryTotal += allRegions.count {
            it.score >= com.example.panelceviri.domain.analysis.DetectionPolicy.PRIMARY_CONFIDENCE
        }
        reconciledTotal += reconciled.size
        allRegions.maxOfOrNull { it.score }?.let { tileMax ->
            if (tileMax > maxScoreOverall) maxScoreOverall = tileMax
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            val perClass = rawRegions.groupingBy { it.kind }.eachCount()
            Log.d(
                TAG,
                String.format(
                    "dilim %dx%d karolar=%d ham=%d %s reconcile=%d textFree=%b",
                    bitmap.width,
                    bitmap.height,
                    originsX.size * originsY.size,
                    allRegions.size,
                    perClass,
                    reconciled.size,
                    includeTextFree,
                ),
            )
        }
        return reconciled.map { region ->
            RawDetection(
                box = region.box,
                type = when (region.kind) {
                    com.example.panelceviri.domain.analysis.DetectionRegionKind.TEXT_FREE ->
                        BubbleType.FREE_TEXT
                    else -> BubbleType.BUBBLE
                },
                detectionSource = com.example.panelceviri.domain.analysis.DetectionSource.ONNX,
                score = region.score,
                bubbleRegionPresent = region.enclosedByBubble,
            )
        }
    }

    /** Tek karoyu Ascon ile çözer; kutular karo koordinatlarındadır. */
    private fun decodeTile(
        bitmap: Bitmap,
        activeSession: OrtSession,
        env: OrtEnvironment,
        inputName: String,
        inputWidth: Int,
        inputHeight: Int,
    ): List<com.example.panelceviri.domain.analysis.DetectionRegion>? {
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
                // Ascon BGR 0..255 normalizasyonsuz bekler (yerel kanıt: /255 modeli öldürür).
                input[i] = Color.blue(pixel).toFloat()
                input[plane + i] = Color.green(pixel).toFloat()
                input[2 * plane + i] = Color.red(pixel).toFloat()
            }
            val tensor = OnnxTensor.createTensor(
                env,
                java.nio.FloatBuffer.wrap(input),
                longArrayOf(1, 3, inputHeight.toLong(), inputWidth.toLong()),
            )
            try {
                activeSession.run(mapOf(inputName to tensor)).use { results ->
                    if (results.size() == 0) {
                        lastError = "Ascon çıktısı boş (sonuç sayısı 0)"
                        Log.w(TAG, lastError ?: "bilinmeyen hata")
                        return null
                    }
                    val flat = flattenValue(results[0].value)
                    if (flat == null) {
                        lastError = "Ascon çıktısı FloatArray'e çevrilemedi"
                        Log.w(TAG, lastError ?: "bilinmeyen hata")
                        return null
                    }
                    return AsconYoloXDecoder.decode(
                        output = flat,
                        sourceWidth = bitmap.width,
                        sourceHeight = bitmap.height,
                        scale = scale,
                        padLeft = 0,
                        padTop = 0,
                        scoreThreshold = DETECTION_SCORE_FLOOR,
                    )
                }
            } finally {
                runCatching { tensor.close() }
            }
        } finally {
            letterboxed.recycle()
        }
    }

    /** Karo kopyası (sahibi çağırandır). */
    private fun copyTileRegion(
        source: Bitmap,
        originX: Int,
        originY: Int,
        width: Int,
        height: Int,
    ): Bitmap? {
        if (width < 1 || height < 1) return null
        val copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(copy)
        canvas.drawBitmap(
            source,
            android.graphics.Rect(originX, originY, originX + width, originY + height),
            android.graphics.Rect(0, 0, width, height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return copy
    }

    /** Karolar arası sınıf-başına global NMS (bindirme bölgelerindeki kopyalar elenir). */
    private fun nmsGlobal(
        regions: List<com.example.panelceviri.domain.analysis.DetectionRegion>,
    ): List<com.example.panelceviri.domain.analysis.DetectionRegion> {
        val kept = mutableListOf<com.example.panelceviri.domain.analysis.DetectionRegion>()
        for (kind in com.example.panelceviri.domain.analysis.DetectionRegionKind.entries) {
            val selected = mutableListOf<com.example.panelceviri.domain.analysis.DetectionRegion>()
            for (candidate in regions.filter { it.kind == kind }.sortedByDescending { it.score }) {
                val overlaps = selected.any {
                    it.box.iouWith(candidate.box) >= AsconYoloXDecoder.DEFAULT_IOU_THRESHOLD
                }
                if (!overlaps) selected += candidate
            }
            kept += selected
        }
        return kept.sortedByDescending { it.score }
    }

    private suspend fun ensureSession(): OrtSession? {
        val file = asconModelFile()
        if (!file.isFile) return null
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        return sessionHolder.obtain(key) { file.readBytes() }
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

    companion object {
        private const val TAG = "AsconDetect"

        const val DETECTOR_NAME = "ONNX (Ascon)"
        const val ASCON_INPUT_SIZE = 448

        /**
         * Decoder'ın kendi alt eşiği; deposel filtre ayrıca
         * [com.example.panelceviri.domain.analysis.DetectionPolicy.PRIMARY_CONFIDENCE]
         * (0.40) ile yapılır. Skorlar yerel kanıtta 0..1 olasılıktır.
         */
        const val DETECTION_SCORE_FLOOR = 0.20f
    }
}
