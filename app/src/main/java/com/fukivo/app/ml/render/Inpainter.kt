package com.fukivo.app.ml.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.analysis.BubbleType
import com.fukivo.app.domain.analysis.DetectedBubble
import com.fukivo.app.domain.analysis.DetectionSource
import com.fukivo.app.domain.render.BubbleShapeKind
import com.fukivo.app.domain.render.BubbleTextStyle
import com.fukivo.app.domain.render.CleanMethod

/** Temizleme sonucu: alpha kanallı yama + maske + sayfa koordinatlarında dikdörtgenler. */
data class InpaintResult(
    val patchBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val method: CleanMethod,
    val cropRect: BubbleBox,
    val targetRect: BubbleBox,
    val shape: BubbleShapeKind,
    val carvedCorner: Boolean,
    /** Çekirdeğin gerçek baskın zemin rengi (metin rengi buradan çözülür). */
    val dominantBg: Int = 0xFFFFFFFF.toInt(),
    /** Teşhis: çekirdeğin tüm iç karar bayrakları (davranışa etkisi yok). */
    val core: InpaintCoreResult? = null,
    /** Orijinal harf maskesinden örneklenen doygun mürekkep rengi; nötr yazıda null. */
    val sampledInkColor: Int? = null,
)

interface Inpainter {
    suspend fun inpaint(pagePath: String, bubble: DetectedBubble, forcedMethod: CleanMethod): InpaintResult?

    /**
     * Opsiyonel ön-ısıtma: sonucu önbelleğe hazırlar, çağırana bitmap vermez.
     * Varsayılan hiçbir şey yapmaz (önbelleği olmayan uygulamalar için).
     */
    suspend fun prewarm(pagePath: String, bubble: DetectedBubble, forcedMethod: CleanMethod) {}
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

    /** Sıkı metin kutuları (FALLBACK/STITCH/RESCUE ve ONNX_TEXT) kapalı baloncuk konturunu görebilmek için geniş kırpım ister. */
    fun needsWideCropContext(bubble: DetectedBubble): Boolean =
        fallbackLike(bubble) ||
            bubble.detectionSource == DetectionSource.ONNX_TEXT ||
            bubble.detectionSource == DetectionSource.ONNX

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

    /**
     * Koharu temiz sayfa kırpımı: baloncuk kutusu + [KOHARU_CLEAN_PAD_PX] güvenli
     * pay, sayfa sınırlarına kenetli. Harf kuyrukları (>, !, kırmızı parlama)
     * kutunun dışına taşsa da temiz arka planla örtülür.
     */
    fun koharuCleanCropRect(box: BubbleBox, pageWidth: Int, pageHeight: Int): BubbleBox =
        BubbleBox.of(
            box.left - KOHARU_CLEAN_PAD_PX,
            box.top - KOHARU_CLEAN_PAD_PX,
            box.right + KOHARU_CLEAN_PAD_PX,
            box.bottom + KOHARU_CLEAN_PAD_PX,
        ).clampTo(pageWidth.coerceAtLeast(1), pageHeight.coerceAtLeast(1))

    const val KOHARU_CLEAN_PAD_PX = 24

    internal fun paramsFor(bubble: DetectedBubble, forcedMethod: CleanMethod, cropRect: BubbleBox): InpaintCoreParams {
        val base = BubbleBox(
            bubble.box.left - cropRect.left,
            bubble.box.top - cropRect.top,
            bubble.box.right - cropRect.left,
            bubble.box.bottom - cropRect.top,
        )
        // FALLBACK sıkı kutularında 1-2 px taşan harf uçları da dikdörtgen
        // içinde kalsın (aksi halde "dışarısı duvar" sayılıyor). Kırpıma kenetlenir.
        val local = if (fallbackLike(bubble)) {
            BubbleBox(
                (base.left - FALLBACK_RECT_PAD_PX).coerceAtLeast(0),
                (base.top - FALLBACK_RECT_PAD_PX).coerceAtLeast(0),
                (base.right + FALLBACK_RECT_PAD_PX).coerceAtMost(cropRect.width),
                (base.bottom + FALLBACK_RECT_PAD_PX).coerceAtMost(cropRect.height),
            )
        } else {
            base
        }
        return InpaintCoreParams(
            bubbleRect = local,
            touchesTop = bubble.touchesTop,
            touchesBottom = bubble.touchesBottom,
            fallbackLike = fallbackLike(bubble),
            onnxBubble = onnxBubble(bubble),
            forcedMethod = forcedMethod,
            // ONNX_TEXT sıkı metin kutusudur: kutunun kendisi doğrulanmış çerçeve
            // değildir; duvar koruması dış çerçeveye göre değil harfe göre çalışır.
            contourVerified = bubble.hasBubbleRegion &&
                bubble.detectionSource != DetectionSource.ONNX_TEXT,
            angleDeg = bubble.maxLineAngleDeg,
            isBubbleType = bubble.effectiveType == BubbleType.BUBBLE,
        )
    }

    const val FALLBACK_RECT_PAD_PX = 4
    const val PAGE_EDGE_PAD_PX = 18

    private const val TAG = "Inpainter"

    /**
     * Yama tanı günlüğü: seçilen yöntem (SOLID/TELEA) ve maske sayaçları.
     * Maske boşsa W (uyarı), doluysa D seviyesinde tek satır; metin/veri yok.
     */
    fun logMaskDiagnostics(
        bubble: DetectedBubble,
        core: InpaintCoreResult,
        method: CleanMethod = core.method,
    ) {
        val line =
            "method=%s maskCount=%d dominantBg=%08X enclosed=%s floodActive=%s glyphCount=%d wallCount=%d " +
                "effectiveEnclosed=%s leaked=%s ignoreRectExt=%s frameLike=%s bubbleRect=%s box=%s"
                .format(
                    method,
                    core.maskCount,
                    core.dominantBg,
                    core.enclosedRegion,
                    core.floodActive,
                    core.glyphCount,
                    core.wallCount,
                    core.effectiveEnclosed,
                    core.leakedIntoRect,
                    core.ignoreRectExterior,
                    core.frameLike,
                    core.bubbleRect,
                    bubble.box,
                )
        if (core.maskCount == 0) Log.w(TAG, line) else Log.d(TAG, line)
    }

    /**
     * Kırpım sayfa üstüne/altına değiyorsa o yöne padding ekler; kesik harfler
     * kırpım sınırına değmeden çekirdeğe girer (flood tohumu olmazlar).
     * Padding rengi, bitişik iç bandın medyan rengidir. Padding yoksa kırpım
     * aynen (aynı instance) döner; aksi halde yeni bitmap çağıranın sahipliğindedir.
     */
    fun padPageEdgeCrop(
        crop: Bitmap,
        cropRect: BubbleBox,
        pageHeight: Int,
        padPx: Int = PAGE_EDGE_PAD_PX,
    ): Pair<Bitmap, BubbleBox> {
        val padTop = if (cropRect.top <= 0) padPx else 0
        val padBottom = if (cropRect.bottom >= pageHeight) padPx else 0
        if (padTop == 0 && padBottom == 0) return crop to cropRect
        val out = Bitmap.createBitmap(
            crop.width,
            crop.height + padTop + padBottom,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(out)
        canvas.drawColor(medianBandColor(crop, top = padTop > 0))
        if (padTop > 0 && padBottom > 0) {
            val paint = Paint().apply { color = medianBandColor(crop, top = false) }
            canvas.drawRect(
                0f,
                (padTop + crop.height).toFloat(),
                crop.width.toFloat(),
                out.height.toFloat(),
                paint,
            )
        }
        canvas.drawBitmap(crop, 0f, padTop.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        val paddedRect = BubbleBox.of(
            cropRect.left,
            cropRect.top - padTop,
            cropRect.right,
            cropRect.bottom + padBottom,
        )
        return out to paddedRect
    }

    /** Bitişik iç bandın (ilk/son 8 satır) kanal bazlı medyan rengi. */
    private fun medianBandColor(crop: Bitmap, top: Boolean): Int {
        val bandHeight = minOf(8, crop.height).coerceAtLeast(1)
        val y0 = if (top) 0 else crop.height - bandHeight
        val pixels = IntArray(crop.width * bandHeight)
        crop.getPixels(pixels, 0, crop.width, 0, y0, crop.width, bandHeight)
        fun median(shift: Int): Int {
            val values = pixels.map { (it shr shift) and 0xFF }.sorted()
            return if (values.isEmpty()) 255 else values[values.size / 2]
        }
        return (0xFF shl 24) or (median(16) shl 16) or (median(8) shl 8) or median(0)
    }
}

/**
 * BUBBLE maskesini baloncuk kutusu + [marginPx] ve duvar dışına taşmayacak
 * şekilde sınırlar: açık/taşan baloncukta düz beyaz dolgu saça/çizime akmaz.
 */
internal fun clampBubbleMask(
    mask: BooleanArray,
    width: Int,
    height: Int,
    bubbleRect: BubbleBox,
    wall: BooleanArray?,
    marginPx: Int = 4,
): BooleanArray {
    if (width <= 0 || height <= 0 || mask.size != width * height) return mask
    val safeWall = wall?.takeIf { it.size == mask.size }
    val left = (bubbleRect.left - marginPx).coerceIn(0, width)
    val top = (bubbleRect.top - marginPx).coerceIn(0, height)
    val right = (bubbleRect.right + marginPx).coerceIn(left, width)
    val bottom = (bubbleRect.bottom + marginPx).coerceIn(top, height)
    val out = BooleanArray(mask.size)
    for (y in top until bottom) {
        val row = y * width
        for (x in left until right) {
            val i = row + x
            if (mask[i] && safeWall?.get(i) != true) out[i] = true
        }
    }
    return out
}

/**
 * Mürekkep rengi örneklemesi için yalnız harf glif gövdelerini (`letterGlyph`),
 * baloncuk kutusu içi ve duvar olmayan pikselleri seçer. Dilatasyonla maskeye
 * sızan renkli arka plan çizgileri örneklemeye girmez.
 */
internal fun glyphInkMask(core: InpaintCoreResult, width: Int, height: Int): BooleanArray {
    val n = width * height
    val glyph = core.letterGlyph?.takeIf { it.size == n } ?: return BooleanArray(n)
    val wall = core.wallMask?.takeIf { it.size == n }
    val rect = core.bubbleRect
    val left = rect.left.coerceIn(0, width)
    val top = rect.top.coerceIn(0, height)
    val right = rect.right.coerceIn(left, width)
    val bottom = rect.bottom.coerceIn(top, height)
    val out = BooleanArray(n)
    for (y in top until bottom) {
        val row = y * width
        for (x in left until right) {
            val i = row + x
            if (glyph[i] && wall?.get(i) != true) out[i] = true
        }
    }
    return out
}

/** Kırpım piksellerinden çekirdek çalıştırır ve [InpaintResult] üretir (OpenCV'siz ortak yol). */
internal fun runInpaintCore(crop: Bitmap, bubble: DetectedBubble, forcedMethod: CleanMethod, cropRect: BubbleBox): Pair<InpaintCoreResult, InpaintResult> {
    val w = crop.width
    val h = crop.height
    val pixels = IntArray(w * h)
    crop.getPixels(pixels, 0, w, 0, 0, w, h)
    val core = InpaintPixelCore.compute(pixels, w, h, CropBitmaps.paramsFor(bubble, forcedMethod, cropRect))
    CropBitmaps.logMaskDiagnostics(bubble, core, CleanMethod.SOLID)
    val finalMask = if (bubble.effectiveType == BubbleType.BUBBLE) {
        clampBubbleMask(core.mask, w, h, core.bubbleRect, core.wallMask)
    } else {
        core.mask
    }
    val sampledInkColor = BubbleTextStyle.sampleChromaticInkColor(
        pixels,
        glyphInkMask(core, w, h),
        core.dominantBg,
    )
    val filled = pixels.copyOf()
    fillSolid(filled, finalMask, core.dominantBg)
    val (patch, maskBitmap) = CropBitmaps.buildResult(filled, finalMask, w, h)
    val result = InpaintResult(
        patchBitmap = patch,
        maskBitmap = maskBitmap,
        method = CleanMethod.SOLID,
        cropRect = cropRect,
        targetRect = CropBitmaps.offsetRect(core.targetRect, cropRect),
        shape = core.shape,
        carvedCorner = core.carvedCorner,
        dominantBg = core.dominantBg,
        core = core,
        sampledInkColor = sampledInkColor,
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
