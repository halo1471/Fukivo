package com.example.panelceviri.ml.render

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.example.panelceviri.data.render.AiModelManager
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * LaMa (manga fine-tune) ONNX temizleyici.
 *
 * Model: `ogkalu/lama-manga-onnx-dynamic` (Apache-2.0), `AiModelManager` ile indirilir.
 * Giriş: `image` [1,3,H,W] float32 (RGB, 0..1f), `mask` [1,1,H,W] float32 (0/1);
 * çıkış `inpainted` [1,3,H,W] float32 (0..1f). Boyutlar dinamiktir; burada
 * en uzun kenar 384 px'e ölçeklenip sonuç orijinal kırpıma geri getirilir ve YALNIZ maskeli
 * pikseller LaMa çıktısından alınır (maske dışı orijinalle birebir aynı).
 *
 * Oturum tembel + thread-safe kurulur, çıkarım [Semaphore] ile tek seferde
 * çalışır. Parametre bitmap asla recycle edilmez.
 */
@Singleton
class LamaInpaintEngine @Inject constructor(
    private val modelManager: AiModelManager,
) {

    private val semaphore = Semaphore(1)
    private val sessionMutex = Mutex()

    @Volatile
    private var session: OrtSession? = null

    private val idleGuard = com.example.panelceviri.ml.common.IdleUnloadTimer(
        onIdle = { releaseSession() },
    )

    /** Boşta kalınca ağır LaMa oturumunu kapatır; sonraki çıkarım tembelce yeniden açar. */
    suspend fun releaseSession() {
        semaphore.withPermit {
            sessionMutex.withLock {
                runCatching { session?.close() }
                session = null
            }
        }
    }

    @Volatile
    private var imageInputName: String = "image"

    @Volatile
    private var maskInputName: String = "mask"

    fun isAvailable(): Boolean = modelManager.isReady()

    suspend fun inpaint(crop: Bitmap, mask: BooleanArray): IntArray? = withContext(Dispatchers.Default) {
        if (crop.isRecycled || crop.width <= 0 || crop.height <= 0) return@withContext null
        if (mask.size != crop.width * crop.height) return@withContext null
        if (!isAvailable()) return@withContext null
        semaphore.withPermit {
            if (!ensureSession()) return@withPermit null
            val result = runCatching { runInference(crop, mask) }
                .onFailure { Log.w(TAG, "LaMa çıkarımı başarısız", it) }
                .getOrNull()
            idleGuard.touch()
            result
        }
    }

    private fun runInference(crop: Bitmap, mask: BooleanArray): IntArray? {
        val width = crop.width
        val height = crop.height
        var scaledCrop: Bitmap? = null
        var maskBitmap: Bitmap? = null
        var scaledMask: Bitmap? = null
        var outputBitmap: Bitmap? = null
        var scaledOutput: Bitmap? = null
        var imageTensor: OnnxTensor? = null
        var maskTensor: OnnxTensor? = null
        try {
            val (targetWidth, targetHeight) = scaledSize(width, height)
            scaledCrop = Bitmap.createScaledBitmap(crop, targetWidth, targetHeight, true)
            maskBitmap = maskToBitmap(mask, width, height)
            scaledMask = Bitmap.createScaledBitmap(maskBitmap, targetWidth, targetHeight, true)
            val imageInput = normalizedImage(scaledCrop)
            val maskInput = normalizedMask(scaledMask)
            val active = session ?: return null
            val env = OrtEnvironment.getEnvironment()
            imageTensor = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(imageInput),
                longArrayOf(1, 3, targetHeight.toLong(), targetWidth.toLong()),
            )
            maskTensor = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(maskInput),
                longArrayOf(1, 1, targetHeight.toLong(), targetWidth.toLong()),
            )
            active.run(mapOf(imageInputName to imageTensor, maskInputName to maskTensor)).use { result ->
                val value = result[0] as? OnnxTensor ?: return null
                val shape = value.info.shape
                val outHeight = shape[shape.size - 2].toInt()
                val outWidth = shape[shape.size - 1].toInt()
                val buffer = value.floatBuffer
                val pixels = FloatArray(buffer.remaining())
                buffer.get(pixels)
                outputBitmap = outputToBitmap(pixels, outWidth, outHeight)
                scaledOutput = Bitmap.createScaledBitmap(outputBitmap, width, height, true)
                val original = IntArray(width * height)
                crop.getPixels(original, 0, width, 0, 0, width, height)
                val lama = IntArray(width * height)
                scaledOutput.getPixels(lama, 0, width, 0, 0, width, height)
                return mergeMasked(original, lama, mask)
            }
        } finally {
            runCatching { imageTensor?.close() }
            runCatching { maskTensor?.close() }
            listOf(scaledCrop, maskBitmap, scaledMask, outputBitmap, scaledOutput)
                .forEach { bitmap -> if (bitmap != null && !bitmap.isRecycled) bitmap.recycle() }
        }
    }

    /** Maske 0/1, [1,1,H,W] düz dizi (128 eşiği). */
    private fun normalizedMask(bitmap: Bitmap): FloatArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return FloatArray(width * height) { index ->
            if (((pixels[index] shr 16) and 0xFF) >= 128) 1f else 0f
        }
    }

    private fun maskToBitmap(mask: BooleanArray, width: Int, height: Int): Bitmap {
        val pixels = IntArray(width * height) { index ->
            if (mask[index]) Color.WHITE else Color.BLACK
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private suspend fun ensureSession(): Boolean = sessionMutex.withLock {
        if (session != null) return true
        runCatching {
            val file = modelManager.modelFile()
            if (!file.isFile) return false
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions()
            runCatching { options.setIntraOpNumThreads(SESSION_THREADS) }
            // Dosya yolundan yükle: 206 MB model Java heap'ine alınmaz (native mmap).
            val created = env.createSession(file.absolutePath, options)
            imageInputName = created.inputNames.firstOrNull() ?: "image"
            maskInputName = created.inputNames.lastOrNull() ?: "mask"
            session = created
            true
        }.onFailure { Log.w(TAG, "LaMa oturumu kurulamadı", it) }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "LamaInpaintEngine"

        /** Dinamik ONNX: en uzun kenar bu boyuta ölçeklenir (8'in katı, min 64). */
        const val MAX_DYNAMIC_SIDE = 384
        const val MIN_DYNAMIC_SIDE = 64
        const val SESSION_THREADS = 4

        /** Oran koruyarak en uzun kenarı [MAX_DYNAMIC_SIDE] yapar; 8'in katına yuvarlar. */
        fun scaledSize(width: Int, height: Int): Pair<Int, Int> {
            if (width <= 0 || height <= 0) return MIN_DYNAMIC_SIDE to MIN_DYNAMIC_SIDE
            val longest = maxOf(width, height)
            val scale = minOf(1f, MAX_DYNAMIC_SIDE.toFloat() / longest.toFloat())
            fun round(value: Int): Int {
                val scaled = (value * scale).toInt().coerceAtLeast(MIN_DYNAMIC_SIDE)
                return ((scaled + 7) / 8) * 8
            }
            return round(width) to round(height)
        }

        /** RGB 0..1f, [1,3,H,W] düz dizi (model 0..1f giriş bekler). */
        internal fun normalizedImage(bitmap: Bitmap): FloatArray {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val plane = width * height
            val out = FloatArray(3 * plane)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                out[i] = ((pixel shr 16) and 0xFF) / 255.0f
                out[plane + i] = ((pixel shr 8) and 0xFF) / 255.0f
                out[2 * plane + i] = (pixel and 0xFF) / 255.0f
            }
            return out
        }

        /** Model çıktısı 0..1f; piksel başına *255f ile 0..255 ARGB'ye çevrilir. */
        internal fun outputToBitmap(values: FloatArray, width: Int, height: Int): Bitmap {
            val plane = width * height
            val pixels = IntArray(plane) { index ->
                val r = (values[index] * 255f).roundToInt().coerceIn(0, 255)
                val g = (values[plane + index] * 255f).roundToInt().coerceIn(0, 255)
                val b = (values[2 * plane + index] * 255f).roundToInt().coerceIn(0, 255)
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }

        /**
         * Yalnız maskeli pikselleri LaMa'dan alır; maske dışı orijinalle birebir
         * aynı kalır (yama sınırı görünmesin). Saf; JVM'de test edilir.
         */
        fun mergeMasked(original: IntArray, lama: IntArray, mask: BooleanArray): IntArray {
            require(original.size == lama.size && original.size == mask.size)
            return IntArray(original.size) { index ->
                if (mask[index]) lama[index] else original[index]
            }
        }

        /**
         * Maskeyi [radius] piksel genişletir (kutu, ayrılabilir iki geçiş) ama
         * [wall] piksellerini asla maske yapmaz. Saf; JVM'de test edilir.
         */
        fun dilateMaskKeepWall(
            mask: BooleanArray,
            wall: BooleanArray?,
            width: Int,
            height: Int,
            radius: Int,
        ): BooleanArray {
            if (radius <= 0 || width <= 0 || height <= 0) {
                return BooleanArray(mask.size) { mask[it] && wall?.get(it) != true }
            }
            val horizontal = BooleanArray(mask.size)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    if (!mask[y * width + x]) continue
                    for (dx in -radius..radius) {
                        val nx = x + dx
                        if (nx in 0 until width) horizontal[y * width + nx] = true
                    }
                }
            }
            val out = BooleanArray(mask.size)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    if (!horizontal[y * width + x]) continue
                    for (dy in -radius..radius) {
                        val ny = y + dy
                        if (ny in 0 until height) {
                            val index = ny * width + x
                            if (wall?.get(index) != true) out[index] = true
                        }
                    }
                }
            }
            return out
        }
    }
}
