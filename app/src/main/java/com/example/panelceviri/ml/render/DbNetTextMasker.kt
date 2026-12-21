package com.example.panelceviri.ml.render

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.panelceviri.domain.analysis.BubbleBox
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
 * DBNet (`assets/ocr/ch_PP-OCRv4_det_infer.onnx`, Apache-2.0) ile harf-odaklı
 * maske çıkarır: dokulu zemin/çizim üstü kutularda LaMa'nın yalnız harfleri
 * onarması, baloncuk çerçevesi ve arka plan çizgisinin korunması için.
 *
 * Olasılık haritası eşiklenir (> [DEFAULT_THRESHOLD]) ve [DEFAULT_DILATE_PX]
 * genişletilir; sonuç kırpım boyutunda BooleanArray olarak döner. Oturum
 * tembel + thread-safe, çıkarım [Semaphore] ile sınırlıdır; tüm Mat/tensor
 * kaynakları `finally` içinde bırakılır.
 */
@Singleton
class DbNetTextMasker @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val semaphore = Semaphore(1)
    private val sessionMutex = Mutex()

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var inputName: String = "x"

    private val idleGuard = com.example.panelceviri.ml.common.IdleUnloadTimer(
        onIdle = { releaseSession() },
    )

    /** Boşta kalınca DBNet oturumunu kapatır; sonraki çıkarım tembelce yeniden açar. */
    suspend fun releaseSession() {
        semaphore.withPermit {
            sessionMutex.withLock {
                runCatching { session?.close() }
                session = null
            }
        }
    }

    fun isAvailable(): Boolean = runCatching {
        context.assets.open(ASSET).close()
        true
    }.getOrDefault(false)

    suspend fun letterMask(
        crop: Bitmap,
        threshold: Float = DEFAULT_THRESHOLD,
        dilatePx: Int = DEFAULT_DILATE_PX,
        lowContrast: Boolean = false,
    ): BooleanArray? = withContext(Dispatchers.Default) {
        if (crop.isRecycled || crop.width <= 0 || crop.height <= 0) return@withContext null
        if (!isAvailable()) return@withContext null
        semaphore.withPermit {
            if (!ensureSession()) return@withPermit null
            val result = runCatching { runMask(crop, threshold, dilatePx, lowContrast) }
                .onFailure { Log.w(TAG, "DBNet maske çıkarımı başarısız", it) }
                .getOrNull()
            idleGuard.touch()
            result
        }
    }

    private fun runMask(crop: Bitmap, threshold: Float, dilatePx: Int, lowContrast: Boolean): BooleanArray? {
        val maxSide = MAX_SIDE
        val scale = min(1f, maxSide.toFloat() / max(crop.width, crop.height))
        var width = (crop.width * scale).roundToInt().coerceAtLeast(32)
        var height = (crop.height * scale).roundToInt().coerceAtLeast(32)
        width = ((width + 31) / 32) * 32
        height = ((height + 31) / 32) * 32
        var scaled: Bitmap? = null
        var tensor: OnnxTensor? = null
        var maskBitmap: Bitmap? = null
        var dilatedBitmap: Bitmap? = null
        try {
            scaled = Bitmap.createScaledBitmap(crop, width, height, true)
            val input = normalizedInput(scaled)
            val active = session ?: return null
            val env = OrtEnvironment.getEnvironment()
            tensor = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(input), longArrayOf(1, 3, height.toLong(), width.toLong()),
            )
            active.run(mapOf(inputName to tensor)).use { result ->
                val value = result[0] as? OnnxTensor ?: return null
                val shape = value.info.shape
                val outHeight = shape[shape.size - 2].toInt()
                val outWidth = shape[shape.size - 1].toInt()
                val buffer = value.floatBuffer
                val prob = FloatArray(buffer.remaining())
                buffer.get(prob)
                val binary = binarizeMaskProbabilities(prob, threshold, lowContrast)
                maskBitmap = bitmapOf(binary, outWidth, outHeight)
                val radius = dilatePx.coerceAtLeast(0)
                val dilated = if (radius > 0) {
                    dilate(maskBitmap, radius)
                } else {
                    maskBitmap
                }
                dilatedBitmap = dilated
                val back = Bitmap.createScaledBitmap(dilated, crop.width, crop.height, false)
                try {
                    val pixels = IntArray(crop.width * crop.height)
                    back.getPixels(pixels, 0, crop.width, 0, 0, crop.width, crop.height)
                    return BooleanArray(pixels.size) { (((pixels[it] shr 16) and 0xFF) >= 128) }
                } finally {
                    if (back !== dilated && !back.isRecycled) back.recycle()
                }
            }
        } finally {
            runCatching { tensor?.close() }
            listOf(scaled, maskBitmap, dilatedBitmap)
                .forEach { bitmap -> if (bitmap != null && !bitmap.isRecycled) bitmap.recycle() }
        }
    }

    private fun dilate(source: Bitmap, radius: Int): Bitmap {
        if (!ensureOpenCv()) return source
        val src = org.opencv.core.Mat()
        val dst = org.opencv.core.Mat()
        var kernel: org.opencv.core.Mat? = null
        try {
            org.opencv.android.Utils.bitmapToMat(source, src)
            kernel = org.opencv.imgproc.Imgproc.getStructuringElement(
                org.opencv.imgproc.Imgproc.MORPH_RECT,
                org.opencv.core.Size((radius * 2 + 1).toDouble(), (radius * 2 + 1).toDouble()),
            )
            org.opencv.imgproc.Imgproc.dilate(src, dst, kernel)
            val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            org.opencv.android.Utils.matToBitmap(dst, out)
            return out
        } finally {
            src.release()
            dst.release()
            kernel?.release()
        }
    }

    private fun bitmapOf(mask: BooleanArray, width: Int, height: Int): Bitmap {
        val pixels = IntArray(width * height) { index ->
            if (mask[index]) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /** BGR sırası + ImageNet normalizasyonu (PaddleOCR det standardı). */
    private fun normalizedInput(bitmap: Bitmap): FloatArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        val out = FloatArray(3 * plane)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val r = ((pixel shr 16) and 0xFF) / 255f
            val g = ((pixel shr 8) and 0xFF) / 255f
            val b = (pixel and 0xFF) / 255f
            out[index] = (b - mean[0]) / std[0]
            out[plane + index] = (g - mean[1]) / std[1]
            out[2 * plane + index] = (r - mean[2]) / std[2]
        }
        return out
    }

    /** Maske kutusunu [bubbleRect] + [pad] ile keser (baloncuk dışına taşmaz). */
    fun restrictToBubble(
        mask: BooleanArray,
        width: Int,
        height: Int,
        bubbleRect: BubbleBox,
        pad: Int = 6,
    ): BooleanArray {
        if (width <= 0 || height <= 0 || mask.size != width * height) return mask
        val box = bubbleRect.copy(
            left = (bubbleRect.left - pad).coerceAtLeast(0),
            top = (bubbleRect.top - pad).coerceAtLeast(0),
            right = (bubbleRect.right + pad).coerceAtMost(width),
            bottom = (bubbleRect.bottom + pad).coerceAtMost(height),
        )
        return BooleanArray(mask.size) { index ->
            val x = index % width
            val y = index / width
            mask[index] && x in box.left until box.right && y in box.top until box.bottom
        }
    }

    private suspend fun ensureSession(): Boolean = sessionMutex.withLock {
        if (session != null) return true
        runCatching {
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions()
            runCatching { options.setIntraOpNumThreads(SESSION_THREADS) }
            val bytes = context.assets.open(ASSET).use { it.readBytes() }
            val created = env.createSession(bytes, options)
            inputName = created.inputNames.firstOrNull() ?: "x"
            session = created
            true
        }.onFailure { Log.w(TAG, "DBNet oturumu kurulamadı", it) }.getOrDefault(false)
    }

    @Volatile
    private var openCvReady: Boolean? = null

    private fun ensureOpenCv(): Boolean {
        openCvReady?.let { return it }
        // OpenCV 4.9+: initDebug() kaldırıldı, initLocal() gerekir (geriye dönük emniyetli).
        val ready = runCatching {
            org.opencv.android.OpenCVLoader.initLocal() ||
                org.opencv.android.OpenCVLoader.initDebug()
        }.getOrDefault(false)
        openCvReady = ready
        return ready
    }

    companion object {
        private const val TAG = "DbNetTextMasker"
        const val ASSET = "ocr/ch_PP-OCRv4_det_infer.onnx"
        const val MAX_SIDE = 960
        const val DEFAULT_THRESHOLD = 0.28f
        const val DEFAULT_DILATE_PX = 5
        const val SESSION_THREADS = 2
    }
}

internal const val DBNET_LOW_CONTRAST_THRESHOLD = 0.18f
internal const val DBNET_ADAPTIVE_PEAK_RATIO = 0.35f
internal const val DBNET_ADAPTIVE_MIN_THRESHOLD = 0.04f
internal const val DBNET_ADAPTIVE_MIN_PEAK = 0.05f

/**
 * Olasilik haritasini esikler. [lowContrast] aciksa (FREE_TEXT/SFX) once
 * [DBNET_LOW_CONTRAST_THRESHOLD] kullanilir; sonuc bos kalirsa tepe olasiligin
 * %35'i (en az [DBNET_ADAPTIVE_MIN_THRESHOLD]) ile adaptif esik denenir.
 */
internal fun binarizeMaskProbabilities(
    probabilities: FloatArray,
    threshold: Float = 0.28f,
    lowContrast: Boolean = false,
): BooleanArray {
    if (probabilities.isEmpty()) return BooleanArray(0)
    val primary = if (lowContrast) minOf(threshold, DBNET_LOW_CONTRAST_THRESHOLD) else threshold
    val direct = BooleanArray(probabilities.size) { probabilities[it] > primary }
    if (!lowContrast || direct.any { it }) return direct
    var peak = 0f
    for (value in probabilities) if (value > peak) peak = value
    if (peak <= DBNET_ADAPTIVE_MIN_PEAK) return direct
    val adaptive = maxOf(
        DBNET_ADAPTIVE_MIN_THRESHOLD,
        peak * DBNET_ADAPTIVE_PEAK_RATIO,
    ).coerceAtMost(peak * 0.9f)
    val refined = BooleanArray(probabilities.size) { probabilities[it] > adaptive }
    return if (refined.any { it }) refined else direct
}
