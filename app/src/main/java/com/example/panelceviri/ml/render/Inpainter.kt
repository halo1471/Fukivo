package com.example.panelceviri.ml.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod

/** Temizleme sonucu: alpha kanallı yama + maske + sayfa koordinatlarında dikdörtgenler. */
data class InpaintResult(
    val patchBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val method: CleanMethod,
    val cropRect: BubbleBox,
    val targetRect: BubbleBox,
    val shape: BubbleShapeKind,
    val carvedCorner: Boolean,
)

interface Inpainter {
    suspend fun inpaint(pagePath: String, bubble: DetectedBubble, forcedMethod: CleanMethod): InpaintResult?
}

/** Sayfa dosyasını salt-okunur okuyup bölge kırpımı üretir; orijinale asla yazmaz. */
internal object CropBitmaps {

    fun pageSize(pagePath: String): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(pagePath, options)
        val w = options.outWidth
        val h = options.outHeight
        return if (w > 0 && h > 0) w to h else null
    }

    fun decodeCrop(pagePath: String, rect: BubbleBox): Bitmap? {
        val decoder = runCatching { BitmapRegionDecoder.newInstance(pagePath, false) }.getOrNull() ?: return null
        return try {
            val region = Rect(rect.left, rect.top, rect.right, rect.bottom)
            val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            decoder.decodeRegion(region, options)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { decoder.recycle() }
        }
    }

    fun fallbackLike(bubble: DetectedBubble): Boolean =
        bubble.detectionSource == DetectionSource.FALLBACK ||
            bubble.detectionSource == DetectionSource.STITCH ||
            bubble.detectionSource == DetectionSource.MLKIT_RESCUE

    fun onnxBubble(bubble: DetectedBubble): Boolean =
        bubble.detectionSource == DetectionSource.ONNX && bubble.type.name == "BUBBLE"

    /** Doldurulmuş pikseller + maskeden alpha yamayı ve maske bitmap'ini kurar. */
    fun buildResult(filledPixels: IntArray, mask: BooleanArray, width: Int, height: Int): Pair<Bitmap, Bitmap> {
        val patchPixels = IntArray(width * height)
        val maskPixels = IntArray(width * height)
        for (i in filledPixels.indices) {
            if (mask[i]) {
                patchPixels[i] = filledPixels[i]
                maskPixels[i] = 0xFFFFFFFF.toInt()
            } else {
                patchPixels[i] = 0
                maskPixels[i] = 0xFF000000.toInt()
            }
        }
        val patch = Bitmap.createBitmap(patchPixels, width, height, Bitmap.Config.ARGB_8888)
        val maskBitmap = Bitmap.createBitmap(maskPixels, width, height, Bitmap.Config.ARGB_8888)
        return patch to maskBitmap
    }

    fun offsetRect(box: BubbleBox, cropRect: BubbleBox): BubbleBox = BubbleBox.of(
        box.left + cropRect.left,
        box.top + cropRect.top,
        box.right + cropRect.left,
        box.bottom + cropRect.top,
    )

    internal fun paramsFor(bubble: DetectedBubble, forcedMethod: CleanMethod, cropRect: BubbleBox): InpaintCoreParams {
        val local = BubbleBox(
            bubble.box.left - cropRect.left,
            bubble.box.top - cropRect.top,
            bubble.box.right - cropRect.left,
            bubble.box.bottom - cropRect.top,
        )
        return InpaintCoreParams(
            bubbleRect = local,
            touchesTop = bubble.touchesTop,
            touchesBottom = bubble.touchesBottom,
            fallbackLike = fallbackLike(bubble),
            onnxBubble = onnxBubble(bubble),
            forcedMethod = forcedMethod,
            contourVerified = bubble.hasBubbleRegion,
        )
    }
}

/** Kırpım piksellerinden çekirdek çalıştırır ve [InpaintResult] üretir (OpenCV'siz ortak yol). */
internal fun runInpaintCore(crop: Bitmap, bubble: DetectedBubble, forcedMethod: CleanMethod, cropRect: BubbleBox): Pair<InpaintCoreResult, InpaintResult> {
    val w = crop.width
    val h = crop.height
    val pixels = IntArray(w * h)
    crop.getPixels(pixels, 0, w, 0, 0, w, h)
    val core = InpaintPixelCore.compute(pixels, w, h, CropBitmaps.paramsFor(bubble, forcedMethod, cropRect))
    val filled = pixels.copyOf()
    fillSolid(filled, core.mask, core.dominantBg)
    val (patch, maskBitmap) = CropBitmaps.buildResult(filled, core.mask, w, h)
    val result = InpaintResult(
        patchBitmap = patch,
        maskBitmap = maskBitmap,
        method = CleanMethod.SOLID,
        cropRect = cropRect,
        targetRect = CropBitmaps.offsetRect(core.targetRect, cropRect),
        shape = core.shape,
        carvedCorner = core.carvedCorner,
    )
    return core to result
}

/** Maske piksellerini baskın renkle doldurur (SOLID). */
internal fun fillSolid(patchPixels: IntArray, mask: BooleanArray, dominantBg: Int) {
    for (i in patchPixels.indices) {
        if (mask[i]) {
            patchPixels[i] = dominantBg
        }
    }
}
