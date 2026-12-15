package com.example.panelceviri.ml.render

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.render.CleanMethod
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.photo.Photo

/**
 * OpenCV tabanlı temizleyici: orijinal sayfa yalnızca okunur; sonuç alpha kanallı
 * yama bitmap'idir. Tüm Mat/geçici Bitmap'ler `try/finally` ile bırakılır,
 * iş `Dispatchers.Default` üzerindedir. OpenCV yoksa TELEA, çekirdek SOLID'e düşer.
 */
@Singleton
class OpenCvInpainter @Inject constructor() : Inpainter {

    override suspend fun inpaint(
        pagePath: String,
        bubble: DetectedBubble,
        forcedMethod: CleanMethod,
        siblingBoxes: List<BubbleBox>,
    ): InpaintResult? =
        withContext(Dispatchers.Default) {
            runCatching {
                val (pageWidth, pageHeight) = CropBitmaps.pageSize(pagePath) ?: return@runCatching null
                val cropRect = InpaintPixelCore.expandCropRect(
                    box = bubble.box,
                    fallbackLike = CropBitmaps.fallbackLike(bubble),
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                )
                val crop = CropBitmaps.decodeCrop(pagePath, cropRect) ?: return@runCatching null
                val (workCrop, workRect) = CropBitmaps.padPageEdgeCrop(crop, cropRect, pageHeight)
                try {
                    val w = workCrop.width
                    val h = workCrop.height
                    val pixels = IntArray(w * h)
                    workCrop.getPixels(pixels, 0, w, 0, 0, w, h)
                    val core = InpaintPixelCore.compute(
                        pixels, w, h,
                        CropBitmaps.paramsFor(bubble, forcedMethod, workRect, siblingBoxes),
                    )
                    val filled: IntArray
                    var resolvedMethod = core.method
                    if (core.method == CleanMethod.TELEA && ensureOpenCv()) {
                        val telea = inpaintTelea(workCrop, core.mask, w, h)
                        if (telea != null) {
                            filled = telea
                        } else {
                            filled = pixels.copyOf().also { fillSolid(it, core.mask, core.dominantBg) }
                            resolvedMethod = CleanMethod.SOLID
                        }
                    } else {
                        filled = pixels.copyOf().also { fillSolid(it, core.mask, core.dominantBg) }
                        resolvedMethod = CleanMethod.SOLID
                    }
                    CropBitmaps.logMaskDiagnostics(bubble, core, resolvedMethod)
                    val (patch, maskBitmap) = CropBitmaps.buildResult(filled, core.mask, w, h)
                    InpaintResult(
                        patchBitmap = patch,
                        maskBitmap = maskBitmap,
                        method = resolvedMethod,
                        cropRect = workRect,
                        targetRect = CropBitmaps.offsetRect(core.targetRect, workRect),
                        shape = core.shape,
                        carvedCorner = core.carvedCorner,
                        dominantBg = core.dominantBg,
                    )
                } finally {
                    if (workCrop !== crop && !workCrop.isRecycled) workCrop.recycle()
                    if (!crop.isRecycled) crop.recycle()
                }
            }.getOrNull()
        }

    private fun inpaintTelea(crop: Bitmap, mask: BooleanArray, width: Int, height: Int): IntArray? {
        var src: Mat? = null
        var maskMat: Mat? = null
        var dst: Mat? = null
        return try {
            src = Mat(height, width, CvType.CV_8UC4)
            Utils.bitmapToMat(crop, src)
            maskMat = Mat(height, width, CvType.CV_8UC1)
            val maskBytes = ByteArray(width * height) { i -> if (mask[i]) 255.toByte() else 0 }
            maskMat.put(0, 0, maskBytes)
            dst = Mat()
            Photo.inpaint(src, maskMat, dst, TELEA_RADIUS, Photo.INPAINT_TELEA)
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(dst, out)
                val pixels = IntArray(width * height)
                out.getPixels(pixels, 0, width, 0, 0, width, height)
                pixels
            } finally {
                if (!out.isRecycled) out.recycle()
            }
        } catch (_: Throwable) {
            null
        } finally {
            src?.release()
            maskMat?.release()
            dst?.release()
        }
    }

    private companion object {
        const val TELEA_RADIUS = 3.0

        @Volatile
        private var openCvReady: Boolean? = null

        fun ensureOpenCv(): Boolean {
            openCvReady?.let { return it }
            val ready = runCatching { OpenCVLoader.initDebug() }.getOrDefault(false)
            openCvReady = ready
            return ready
        }
    }
}

/** OpenCV'siz deterministik temizleyici (testler ve OpenCV yoksa önizleme yedeği). */
@Singleton
class FakeInpainter @Inject constructor() : Inpainter {

    override suspend fun inpaint(
        pagePath: String,
        bubble: DetectedBubble,
        forcedMethod: CleanMethod,
        siblingBoxes: List<BubbleBox>,
    ): InpaintResult? =
        withContext(Dispatchers.Default) {
            runCatching {
                val (pageWidth, pageHeight) = CropBitmaps.pageSize(pagePath) ?: return@runCatching null
                val cropRect = InpaintPixelCore.expandCropRect(
                    box = bubble.box,
                    fallbackLike = CropBitmaps.fallbackLike(bubble),
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                )
                val crop = CropBitmaps.decodeCrop(pagePath, cropRect) ?: return@runCatching null
                val (workCrop, workRect) = CropBitmaps.padPageEdgeCrop(crop, cropRect, pageHeight)
                try {
                    runInpaintCore(workCrop, bubble, forcedMethod, workRect, siblingBoxes).second
                } finally {
                    if (workCrop !== crop && !workCrop.isRecycled) workCrop.recycle()
                    if (!crop.isRecycled) crop.recycle()
                }
            }.getOrNull()
        }
}
