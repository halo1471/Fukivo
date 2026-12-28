package com.fukivo.app.ml.render

import android.graphics.Bitmap
import com.fukivo.app.data.analysis.DetectionSettingsStore
import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.analysis.BubbleType
import com.fukivo.app.domain.analysis.DetectedBubble
import com.fukivo.app.domain.render.BubbleTextStyle
import com.fukivo.app.domain.render.CleanMethod
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo

/**
 * OpenCV tabanlı temizleyici: orijinal sayfa yalnızca okunur; sonuç alpha kanallı
 * yama bitmap'idir. Tüm Mat/geçici Bitmap'ler `try/finally` ile bırakılır,
 * iş `Dispatchers.Default` üzerindedir. OpenCV yoksa TELEA, çekirdek SOLID'e düşer.
 */
@Singleton
class OpenCvInpainter @Inject constructor(
    private val detectionSettings: DetectionSettingsStore,
    private val lamaInpaintEngine: LamaInpaintEngine,
    private val dbNetTextMasker: DbNetTextMasker,
    private val traceScope: com.fukivo.app.data.analysis.TraceScope,
    private val koharuCleanPageCache: com.fukivo.app.data.render.KoharuCleanPageCache,
) : Inpainter {

    /**
     * Küçük LRU InpaintResult önbelleği (maks [INPAINT_CACHE_MAX]): aynı baloncuk
     * yeniden render edilirse pahalı ONNX/OpenCV işi tekrarlanmaz. Girdi anahtarı
     * sayfa yolu + kutu + zorlanan yöntem + dosya değişim zamanıdır. Öğe teslim
     * edilirken önbellekten çıkarılır (bitmap sahipliği çağırana geçer).
     *
     * Tahliye edilen bitmap'ler ASLA `recycle()` edilmez: UI hâlâ çiziyor
     * olabilir ("Canvas: trying to use a recycled bitmap" çökmesi). Bellek GC'ye
     * bırakılır.
     */
    private val inpaintCache = InpaintResultCache(INPAINT_CACHE_MAX)

    private fun cacheKey(pagePath: String, bubble: DetectedBubble, forcedMethod: CleanMethod): String =
        "$pagePath:${bubble.box.left},${bubble.box.top},${bubble.box.right},${bubble.box.bottom}" +
            ":${forcedMethod.name}:${File(pagePath).lastModified()}"

    private fun takeCached(key: String): InpaintResult? = inpaintCache.take(key)

    private fun putCached(key: String, value: InpaintResult) {
        inpaintCache.put(key, value)
    }

    /**
     * Ön-ısıtma: sonucu hesaplayıp önbellekte BIRAKIR (çağırana teslim etmez).
     * Render sırasında `inpaint()` aynı anahtarı önbellekten 0 ms'de döner.
     */
    override suspend fun prewarm(pagePath: String, bubble: DetectedBubble, forcedMethod: CleanMethod) {
        val key = cacheKey(pagePath, bubble, forcedMethod)
        if (inpaintCache.contains(key)) return
        // inpaint() sonucu hesaplayip önbelleğe koyar; dönen referansı yok sayarız.
        inpaint(pagePath, bubble, forcedMethod)
    }

    override suspend fun inpaint(pagePath: String, bubble: DetectedBubble, forcedMethod: CleanMethod): InpaintResult? =
        withContext(Dispatchers.Default) {
            val key = cacheKey(pagePath, bubble, forcedMethod)
            takeCached(key)?.let { return@withContext it }
            runCatching {
                // Koharu köprüsü bu sayfayı zaten temizlediyse pahalı ONNX/OpenCV
                // işi atlanır: temiz PNG'den baloncuk bölgesi kesilir (<10 ms).
                if (forcedMethod == CleanMethod.AUTO) {
                    val cleanFile = koharuCleanPageCache.get(pagePath)
                    if (cleanFile != null) {
                        koharuResult(pagePath, bubble, cleanFile)?.let { result ->
                            putCached(key, result)
                            return@withContext result
                        }
                    }
                }
                val (pageWidth, pageHeight) = CropBitmaps.pageSize(pagePath) ?: return@runCatching null
                val cropRect = InpaintPixelCore.expandCropRect(
                    box = bubble.box,
                    fallbackLike = CropBitmaps.needsWideCropContext(bubble),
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
                        CropBitmaps.paramsFor(bubble, forcedMethod, workRect),
                    )
                    // Mürekkep rengi yalnız harf glif gövdesinden (kutu içi, duvar dışı)
                    // örneklenir; maskeye sızan renkli arka plan çizgileri siyah harfi
                    // yanlış renge boyamaz.
                    val sampledInkColor = BubbleTextStyle.sampleChromaticInkColor(
                        pixels,
                        glyphInkMask(core, w, h),
                        core.dominantBg,
                    )
                    val bubbleType = bubble.effectiveType == BubbleType.BUBBLE
                    val baseMask = if (bubbleType) {
                        clampBubbleMask(core.mask, w, h, core.bubbleRect, core.wallMask)
                    } else {
                        core.mask
                    }
                    val filled: IntArray
                    var resolvedMethod = core.method
                    var usedMask = core.mask
                    val isFreeTextOrSfx = bubble.effectiveType == BubbleType.FREE_TEXT ||
                        bubble.effectiveType == BubbleType.SFX
                    val aiEnabled = runCatching { detectionSettings.aiInpaintEnabledNow() }
                        .getOrDefault(false)
                    // Pil tasarrufu: agir LaMa AI onarimi atlanir (SOLID/TELEA kalir).
                    val performanceMode = runCatching { detectionSettings.performanceModeNow() }
                        .getOrDefault(
                            com.fukivo.app.data.analysis.DetectionSettingsStore
                                .DEFAULT_PERFORMANCE_MODE,
                        )
                    val aiAllowed = performanceMode !=
                        com.fukivo.app.data.analysis.DetectionSettingsStore
                            .PERFORMANCE_BATTERY_SAVER
                    val fullBoxFreeText = shouldMaskFullFreeTextBox(
                        isFreeTextOrSfx = isFreeTextOrSfx,
                        hasBubbleRegion = bubble.hasBubbleRegion,
                        bubbleBox = bubble.box,
                        pageWidth = pageWidth,
                        pageHeight = pageHeight,
                    )
                    val aiEligible = isFreeTextLamaEligible(
                        isFreeTextOrSfx = isFreeTextOrSfx,
                        hasBubbleRegion = bubble.hasBubbleRegion,
                        artworkRatio = core.artworkRatio,
                        nearRatio = core.nearRatio,
                        coreMethod = core.method,
                        enclosedRegion = core.enclosedRegion,
                        fullBoxFreeText = fullBoxFreeText,
                    )
                    // AI maskesi LaMa'ya olduğu kadar LaMa yokken TELEA güvenli maskesine de hizmet eder.
                    val aiMask = if (aiEligible) {
                        buildAiMask(
                            crop = workCrop,
                            pixels = pixels,
                            lamaWillRun = aiAllowed && aiEnabled &&
                                runCatching { lamaInpaintEngine.isAvailable() }.getOrDefault(false),
                            bubble = bubble,
                            core = core,
                            workRect = workRect,
                            pageWidth = pageWidth,
                            pageHeight = pageHeight,
                            width = w,
                            height = h,
                            isFreeTextOrSfx = isFreeTextOrSfx,
                        )?.let { mask ->
                            if (bubbleType) {
                                clampBubbleMask(mask, w, h, core.bubbleRect, core.wallMask)
                            } else {
                                mask
                            }
                        }
                    } else {
                        null
                    }
                    val lamaPixels = if (aiAllowed && aiEnabled && lamaInpaintEngine.isAvailable() && aiEligible) {
                        val mask = aiMask ?: buildAiMask(
                            crop = workCrop,
                            pixels = pixels,
                            lamaWillRun = true,
                            bubble = bubble,
                            core = core,
                            workRect = workRect,
                            pageWidth = pageWidth,
                            pageHeight = pageHeight,
                            width = w,
                            height = h,
                            isFreeTextOrSfx = isFreeTextOrSfx,
                        )
                        lamaInpaintEngine.inpaint(workCrop, mask)?.also { usedMask = mask }
                    } else {
                        null
                    }
                    if (lamaPixels != null) {
                        filled = lamaPixels
                        resolvedMethod = CleanMethod.LAMA
                    } else if ((core.method == CleanMethod.TELEA || aiEligible) && ensureOpenCv()) {
                        val teleaMask = aiMask ?: baseMask
                        val telea = inpaintTelea(workCrop, teleaMask, w, h)
                        if (telea != null) {
                            filled = telea
                            usedMask = teleaMask
                        } else {
                            filled = pixels.copyOf().also { fillSolid(it, teleaMask, core.dominantBg) }
                            resolvedMethod = CleanMethod.SOLID
                        }
                    } else {
                        val solidMask = aiMask ?: baseMask
                        filled = pixels.copyOf().also { fillSolid(it, solidMask, core.dominantBg) }
                        usedMask = solidMask
                        resolvedMethod = CleanMethod.SOLID
                    }
                    CropBitmaps.logMaskDiagnostics(bubble, core, resolvedMethod)
                    // KRİTİK: LaMa geniş maskeyle onardıysa yama o maskeyle kurulmalı;
                    // dar core.mask yamayı şeffaf bırakır.
                    val (patch, maskBitmap) = CropBitmaps.buildResult(filled, usedMask, w, h)
                    traceInpaint(bubble, core, workCrop, workRect, usedMask, resolvedMethod)
                    InpaintResult(
                        patchBitmap = patch,
                        maskBitmap = maskBitmap,
                        method = resolvedMethod,
                        cropRect = workRect,
                        targetRect = resolveInpaintTargetRect(
                            method = resolvedMethod,
                            bubbleBox = bubble.box,
                            coreTargetRect = CropBitmaps.offsetRect(core.targetRect, workRect),
                            isFreeTextOrSfx = isFreeTextOrSfx,
                            hasBubbleRegion = bubble.hasBubbleRegion,
                        ),
                        shape = core.shape,
                        carvedCorner = core.carvedCorner,
                        dominantBg = core.dominantBg,
                        core = core,
                        sampledInkColor = sampledInkColor,
                    )
                } finally {
                    if (workCrop !== crop && !workCrop.isRecycled) workCrop.recycle()
                    if (!crop.isRecycled) crop.recycle()
                }
            }.getOrNull()?.also { putCached(key, it) }
        }

    /**
     * Koharu köprüsünün temizlediği sayfadan baloncuk bölgesini kesip hazır yama
     * üretir. Baskın zemin üretim çekirdeğiyle hesaplanır (metin rengi/stil
     * analizi bunu kullanır). Okunamazsa null döner ve yerel hat devam eder.
     */
    private fun koharuResult(
        pagePath: String,
        bubble: DetectedBubble,
        cleanFile: File,
    ): InpaintResult? = runCatching {
        val (pageWidth, pageHeight) = CropBitmaps.pageSize(pagePath) ?: return null
        // +24 px güvenli pay: kutu dışına taşan harf kuyrukları/parlamalar da
        // Koharu'nun temiz arka planıyla örtülür; targetRect yine baloncuk kutusudur.
        val cropRect = CropBitmaps.koharuCleanCropRect(bubble.box, pageWidth, pageHeight)
        val cleanCrop = CropBitmaps.decodeCrop(cleanFile.absolutePath, cropRect) ?: return null
        try {
            val w = cleanCrop.width
            val h = cleanCrop.height
            val pixels = IntArray(w * h)
            cleanCrop.getPixels(pixels, 0, w, 0, 0, w, h)
            // Baskın zemin yalnız baloncuk kutusu bölgesinden (paylı kenar çizimi
            // karışmadan) üretim çekirdeğiyle hesaplanır.
            val core = InpaintPixelCore.compute(
                pixels, w, h,
                CropBitmaps.paramsFor(bubble, CleanMethod.AUTO, cropRect),
            )
            // Tüm kırpım (pay dahil) opak: Koharu zaten bu bölgeyi temizledi.
            val mask = BooleanArray(w * h) { true }
            val (patch, maskBitmap) = CropBitmaps.buildResult(pixels, mask, w, h)
            InpaintResult(
                patchBitmap = patch,
                maskBitmap = maskBitmap,
                method = CleanMethod.LAMA,
                cropRect = cropRect,
                targetRect = bubble.box,
                shape = core.shape,
                carvedCorner = false,
                dominantBg = core.dominantBg,
                core = core,
            )
        } finally {
            if (!cleanCrop.isRecycled) cleanCrop.recycle()
        }
    }.getOrNull()

    /**
     * A2.5: detaylı sayfada inpaint kaynağı, nihai maske ve resolveMethod
     * sayaçları trace'e yazılır (yalnız gözlem; davranışa etkisi yok).
     */
    private fun traceInpaint(
        bubble: DetectedBubble,
        core: InpaintCoreResult,
        workCrop: Bitmap,
        workRect: BubbleBox,
        finalMask: BooleanArray,
        resolvedMethod: CleanMethod,
    ) {
        val session = traceScope.current ?: return
        if (!session.enabled) return
        val pageNumber = bubble.pageIndex + 1
        if (!session.isDetailed(pageNumber)) return
        val traceId = "p$pageNumber-" + bubble.id.take(10)
        session.saveBitmap(pageNumber, traceId, "inpaint_src", workCrop, force = true)
        val width = workCrop.width
        val height = workCrop.height
        val maskPixels = IntArray(width * height) { index ->
            if (finalMask[index]) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }
        val maskBitmap = Bitmap.createBitmap(maskPixels, width, height, Bitmap.Config.ARGB_8888)
        try {
            session.saveBitmap(pageNumber, traceId, "inpaint_final_mask", maskBitmap, force = true)
        } finally {
            maskBitmap.recycle()
        }
        session.event(
            pageNumber,
            "inpaint_resolve",
            traceId = traceId,
            fields = mapOf(
                "near" to core.nearCount,
                "mid" to core.midCount,
                "flatness" to core.flatness,
                "ringFlatness" to core.ringFlatness,
                "nearRatio" to core.nearRatio,
                "artworkRatio" to core.artworkRatio,
                "coreMethod" to core.method.name,
                "resolvedMethod" to resolvedMethod.name,
                "bubbleBox" to bubble.box,
                "cropRect" to workRect,
                "bubbleRect" to core.bubbleRect,
                "targetRect" to core.targetRect,
                "coreMaskCount" to core.maskCount,
                "finalMaskCount" to finalMask.count { it },
                "wallCount" to core.wallCount,
            ),
        )
    }

    /**
     * LaMa maskesi: mümkünse DBNet harf bölgesi (baloncuk dikdörtgeni + pay ile
     * kesilir), boşsa çekirdek maskesi; FREE_TEXT/SFX'te kapalı bölge yoksa
     * DBNet ile çekirdek maskesi birleştirilir. ~4 px genişletilir ama duvar korunur.
     * Küçük FREE_TEXT/SFX kutusunda (sayfa alanının %40 altı) duvar korunmaz ve
     * tüm padli kutu maskelenir (global kural).
     */
    private suspend fun buildAiMask(
        crop: Bitmap,
        pixels: IntArray,
        lamaWillRun: Boolean,
        bubble: DetectedBubble,
        core: InpaintCoreResult,
        workRect: BubbleBox,
        pageWidth: Int,
        pageHeight: Int,
        width: Int,
        height: Int,
        isFreeTextOrSfx: Boolean,
    ): BooleanArray {
        val dbMask = runCatching {
            dbNetTextMasker.letterMask(crop, lowContrast = isFreeTextOrSfx)
        }.getOrNull()
        val restricted = if (dbMask != null && dbMask.any { it }) {
            dbNetTextMasker.restrictToBubble(dbMask, width, height, core.bubbleRect)
        } else {
            null
        }
        val hasRestricted = restricted != null && restricted.any { it }
        // Serbest metin/SFX kutusunda korunacak baloncuk siyah çerçevesi yoktur:
        // DBNet satırları çekirdek maskesiyle birleştirilir, duvar maskesi geçirilmez.
        val base = when {
            hasRestricted -> BooleanArray(width * height) { restricted!![it] || core.mask[it] }
            else -> core.mask.copyOf()
        }
        val fullBoxFreeText = shouldMaskFullFreeTextBox(
            isFreeTextOrSfx = isFreeTextOrSfx,
            hasBubbleRegion = bubble.hasBubbleRegion,
            bubbleBox = bubble.box,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
        )
        val finalized = finalizeAiMask(
            base = base,
            width = width,
            height = height,
            bubbleBox = bubble.box,
            coreMaskCount = core.maskCount,
            coreWallMask = core.wallMask,
            coreBubbleRect = core.bubbleRect,
            coreIsBubbleType = core.isBubbleType,
            coreEnclosedRegion = core.enclosedRegion,
            coreArtworkRatio = core.artworkRatio,
            hasRestrictedMask = hasRestricted,
            isFreeTextOrSfx = isFreeTextOrSfx,
            hasBubbleRegion = bubble.hasBubbleRegion,
            workRect = workRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
        )
        val applyHaloAbsorb = shouldAbsorbWhiteHalo(
            lamaWillRun = lamaWillRun,
            enclosedRegion = core.enclosedRegion,
            artworkRatio = core.artworkRatio,
        )
        val limitBox = paddedBubbleBoxInCrop(
            bubbleBox = bubble.box,
            workRect = workRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            cropWidth = width,
            cropHeight = height,
            padPx = 8,
        )
        return finalizeAiMaskWithHalo(
            finalizedMask = finalized,
            pixels = pixels,
            wall = if (fullBoxFreeText) null else core.wallMask,
            width = width,
            height = height,
            limitBox = limitBox,
            fullBoxFreeText = fullBoxFreeText,
            shouldAbsorbHalo = applyHaloAbsorb,
        )
    }

    private fun inpaintTelea(crop: Bitmap, mask: BooleanArray, width: Int, height: Int): IntArray? {
        var rgba: Mat? = null
        var src: Mat? = null
        var maskMat: Mat? = null
        var dst: Mat? = null
        var outRgba: Mat? = null
        return try {
            rgba = Mat(height, width, CvType.CV_8UC4)
            Utils.bitmapToMat(crop, rgba)
            // OpenCV inpaint yalnız 1 veya 3 kanal kabul eder; 4 kanal cv::Exception üretir.
            src = Mat(height, width, CvType.CV_8UC3)
            Imgproc.cvtColor(rgba, src, Imgproc.COLOR_RGBA2RGB)
            maskMat = Mat(height, width, CvType.CV_8UC1)
            val maskBytes = ByteArray(width * height) { i -> if (mask[i]) 255.toByte() else 0 }
            maskMat.put(0, 0, maskBytes)
            dst = Mat()
            Photo.inpaint(src, maskMat, dst, TELEA_RADIUS, Photo.INPAINT_TELEA)
            outRgba = Mat(height, width, CvType.CV_8UC4)
            Imgproc.cvtColor(dst, outRgba, Imgproc.COLOR_RGB2RGBA)
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(outRgba, out)
                val pixels = IntArray(width * height)
                out.getPixels(pixels, 0, width, 0, 0, width, height)
                pixels
            } finally {
                if (!out.isRecycled) out.recycle()
            }
        } catch (throwable: Throwable) {
            android.util.Log.w("OpenCvInpainter", "TELEA inpaint başarısız", throwable)
            null
        } finally {
            rgba?.release()
            src?.release()
            maskMat?.release()
            dst?.release()
            outRgba?.release()
        }
    }

    private companion object {
        const val TELEA_RADIUS = 3.0

        /** Bellek güvenliği: en fazla bu kadar InpaintResult önbellekte tutulur. */
        const val INPAINT_CACHE_MAX = 8

        @Volatile
        private var openCvReady: Boolean? = null

        fun ensureOpenCv(): Boolean {
            openCvReady?.let { return it }
            // OpenCV 4.9+: initDebug() kaldırıldı, initLocal() gerekir (geriye dönük emniyetli).
            val ready = runCatching {
                OpenCVLoader.initLocal() || OpenCVLoader.initDebug()
            }.getOrDefault(false)
            openCvReady = ready
            return ready
        }
    }
}

internal const val AI_MASK_MIN_AREA_RATIO = 0.05f
internal const val AI_MASK_FALLBACK_PAD_PX = 4
internal const val FREE_TEXT_LAMA_MIN_ARTWORK_RATIO = 0.12f
internal const val FREE_TEXT_LAMA_MAX_NEAR_RATIO = 0.80f
internal const val FREE_TEXT_FULL_BOX_MAX_AREA_PERCENT = 40L

/**
 * Açık çizim üstü kutularında %15 artwork oranı tek-renk nearRatio kapısını
 * aşarak BUBBLE dahil LaMa adayına girer. FREE_TEXT/SFX için mevcut ek
 * artwork/near/method kapıları korunur.
 */
internal fun isFreeTextLamaEligible(
    isFreeTextOrSfx: Boolean,
    @Suppress("UNUSED_PARAMETER") hasBubbleRegion: Boolean,
    artworkRatio: Float,
    nearRatio: Float,
    coreMethod: CleanMethod,
    enclosedRegion: Boolean = false,
    fullBoxFreeText: Boolean = false,
): Boolean = fullBoxFreeText || (!enclosedRegion &&
    artworkRatio >= InpaintPixelCore.OPEN_ARTWORK_LAMA_MIN_RATIO) ||
    (isFreeTextOrSfx &&
        (artworkRatio >= FREE_TEXT_LAMA_MIN_ARTWORK_RATIO ||
            nearRatio < FREE_TEXT_LAMA_MAX_NEAR_RATIO ||
            coreMethod == CleanMethod.TELEA))

/**
 * Baloncuk kutusunu sayfa sinirlarina kenetleyip +[padPx] ile genisletir ve
 * calisma kirpimi (crop) koordinatlarina cevirir. Saf; JVM'de test edilir.
 */
internal fun paddedBubbleBoxInCrop(
    bubbleBox: BubbleBox,
    workRect: BubbleBox,
    pageWidth: Int,
    pageHeight: Int,
    cropWidth: Int,
    cropHeight: Int,
    padPx: Int = AI_MASK_FALLBACK_PAD_PX,
): BubbleBox {
    if (cropWidth <= 0 || cropHeight <= 0) return BubbleBox(0, 0, 0, 0)
    val maxPageW = pageWidth.coerceAtLeast(1)
    val maxPageH = pageHeight.coerceAtLeast(1)
    val pageLeft = (bubbleBox.left - padPx).coerceIn(0, maxPageW)
    val pageTop = (bubbleBox.top - padPx).coerceIn(0, maxPageH)
    val pageRight = (bubbleBox.right + padPx).coerceIn(0, maxPageW)
    val pageBottom = (bubbleBox.bottom + padPx).coerceIn(0, maxPageH)
    val left = (pageLeft - workRect.left).coerceIn(0, cropWidth)
    val top = (pageTop - workRect.top).coerceIn(0, cropHeight)
    val right = (pageRight - workRect.left).coerceIn(0, cropWidth)
    val bottom = (pageBottom - workRect.top).coerceIn(0, cropHeight)
    return if (right > left && bottom > top) BubbleBox(left, top, right, bottom) else BubbleBox(0, 0, 0, 0)
}

/**
 * FREE_TEXT/SFX kutusunun alanı sayfa alanının %40'ından küçükse (hasBubbleRegion
 * cihazda true gelse bile tip ayrımı esastır) tam padli kutu maskesi uygulanır.
 * Saf; JVM'de test edilir.
 */
internal fun shouldMaskFullFreeTextBox(
    isFreeTextOrSfx: Boolean,
    @Suppress("UNUSED_PARAMETER") hasBubbleRegion: Boolean,
    bubbleBox: BubbleBox,
    pageWidth: Int,
    pageHeight: Int,
): Boolean {
    if (!isFreeTextOrSfx) return false
    val pageArea = pageWidth.toLong() * pageHeight.toLong()
    if (pageArea <= 0L) return false
    val boxWidth = (bubbleBox.right - bubbleBox.left).coerceAtLeast(0).toLong()
    val boxHeight = (bubbleBox.bottom - bubbleBox.top).coerceAtLeast(0).toLong()
    return boxWidth * boxHeight * 100L < pageArea * FREE_TEXT_FULL_BOX_MAX_AREA_PERCENT
}

/**
 * [mask] ile [box] dikdörtgeninin birleşimini döndürür; kutu dışındaki mevcut
 * maskeyi korur. Saf; JVM'de test edilir.
 */
internal fun unionMaskWithBox(
    mask: BooleanArray,
    width: Int,
    height: Int,
    box: BubbleBox,
): BooleanArray {
    if (width <= 0 || height <= 0 || mask.size != width * height) return mask
    val out = mask.copyOf()
    val left = box.left.coerceIn(0, width)
    val top = box.top.coerceIn(0, height)
    val right = box.right.coerceIn(left, width)
    val bottom = box.bottom.coerceIn(top, height)
    for (y in top until bottom) {
        val row = y * width
        for (x in left until right) out[row + x] = true
    }
    return out
}

/**
 * LaMa sonrası hedef dikdörtgeni belirler. FREE_TEXT/SFX kutusunda tam kutu
 * temizlendiyse veya çekirdek hedefi kutunun %75'inden küçük ezildiyse şişirilmiş
 * [coreTargetRect] yerine [bubbleBox] kullanılır. Saf; JVM'de test edilir.
 */
internal fun resolveInpaintTargetRect(
    method: CleanMethod,
    bubbleBox: BubbleBox,
    coreTargetRect: BubbleBox,
    isFreeTextOrSfx: Boolean,
    hasBubbleRegion: Boolean,
): BubbleBox {
    if (method != CleanMethod.LAMA) return coreTargetRect
    if (bubbleBox.width <= 0 || bubbleBox.height <= 0) return coreTargetRect
    val fullBoxFreeText = isFreeTextOrSfx && !hasBubbleRegion
    val squeezed = coreTargetRect.width < bubbleBox.width * 0.75f ||
        coreTargetRect.height < bubbleBox.height * 0.75f
    return if (fullBoxFreeText || squeezed) bubbleBox else coreTargetRect
}

/** Açık artwork'te LaMa çalışıyorsa halo emilir; kapalı alan ve düşük oran SOLID kalır. */
internal fun shouldAbsorbWhiteHalo(
    lamaWillRun: Boolean,
    enclosedRegion: Boolean,
    artworkRatio: Float,
): Boolean = lamaWillRun && !enclosedRegion &&
    artworkRatio >= InpaintPixelCore.OPEN_ARTWORK_LAMA_MIN_RATIO

/** Full-box FREE_TEXT mask bypasses halo/wall processing and stays LaMa's exact mask. */
internal fun finalizeAiMaskWithHalo(
    finalizedMask: BooleanArray,
    pixels: IntArray,
    wall: BooleanArray?,
    width: Int,
    height: Int,
    limitBox: BubbleBox,
    fullBoxFreeText: Boolean,
    shouldAbsorbHalo: Boolean,
): BooleanArray {
    if (fullBoxFreeText) return finalizedMask
    if (!shouldAbsorbHalo) return finalizedMask
    return absorbWhiteHaloIntoMask(
        pixels = pixels,
        mask = finalizedMask,
        wall = wall,
        width = width,
        height = height,
        limitBox = limitBox,
        maxSteps = 10,
    )
}

/** Absorbs bright neutral halo inside [limitBox] up to [maxSteps] px deep, then dilates 3 px while preserving [wall]. */
internal fun absorbWhiteHaloIntoMask(
    pixels: IntArray,
    mask: BooleanArray,
    wall: BooleanArray?,
    width: Int,
    height: Int,
    limitBox: BubbleBox,
    maxSteps: Int = 10,
): BooleanArray {
    if (width <= 0 || height <= 0 || mask.size != width * height) return mask
    val safeWall = wall?.takeIf { it.size == mask.size }
    val out = BooleanArray(mask.size) { mask[it] && safeWall?.get(it) != true }
    if (pixels.size != mask.size) return out
    val left = limitBox.left.coerceIn(0, width)
    val top = limitBox.top.coerceIn(0, height)
    val right = limitBox.right.coerceIn(left, width)
    val bottom = limitBox.bottom.coerceIn(top, height)
    if (right <= left || bottom <= top) {
        return LamaInpaintEngine.dilateMaskKeepWall(out, safeWall, width, height, radius = 3)
    }
    val steps = maxSteps.coerceIn(0, 10)
    var frontier = mutableListOf<Int>()
    for (i in out.indices) if (out[i]) frontier.add(i)
    var step = 0
    while (step < steps && frontier.isNotEmpty()) {
        val next = mutableListOf<Int>()
        for (index in frontier) {
            val x = index % width
            val y = index / width
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in left until right || ny !in top until bottom) continue
                    val neighbor = ny * width + nx
                    if (out[neighbor] || safeWall?.get(neighbor) == true) continue
                    if (!isWhiteHaloPixel(pixels[neighbor])) continue
                    out[neighbor] = true
                    next.add(neighbor)
                }
            }
        }
        frontier = next
        step++
    }
    return LamaInpaintEngine.dilateMaskKeepWall(out, safeWall, width, height, radius = 3)
}

private fun isWhiteHaloPixel(pixel: Int): Boolean {
    val r = (pixel shr 16) and 0xFF
    val g = (pixel shr 8) and 0xFF
    val b = pixel and 0xFF
    val luminance = 0.299f * r + 0.587f * g + 0.114f * b
    val chroma = maxOf(r, maxOf(g, b)) - minOf(r, minOf(g, b))
    return luminance >= 215f && chroma <= 28
}

/**
 * `buildAiMask` son kararı: küçük FREE_TEXT/SFX kutusunda duvar korunmaz ve
 * tam padli kutu maskesi DBNet/çekirdek maskesiyle birleştirilir; aksi halde
 * mevcut %5 kapsama yedeği ve dilatasyon uygulanır. Saf; JVM'de test edilir.
 */
internal fun finalizeAiMask(
    base: BooleanArray,
    width: Int,
    height: Int,
    bubbleBox: BubbleBox,
    coreMaskCount: Int,
    coreWallMask: BooleanArray?,
    coreBubbleRect: BubbleBox,
    coreIsBubbleType: Boolean,
    coreEnclosedRegion: Boolean,
    coreArtworkRatio: Float,
    hasRestrictedMask: Boolean,
    isFreeTextOrSfx: Boolean,
    hasBubbleRegion: Boolean,
    workRect: BubbleBox,
    pageWidth: Int,
    pageHeight: Int,
): BooleanArray {
    val fullBoxFreeText = shouldMaskFullFreeTextBox(
        isFreeTextOrSfx = isFreeTextOrSfx,
        hasBubbleRegion = hasBubbleRegion,
        bubbleBox = bubbleBox,
        pageWidth = pageWidth,
        pageHeight = pageHeight,
    )
    // Serbest metin/SFX kutusunda korunacak baloncuk siyah çerçevesi yoktur.
    val freeForm = !coreIsBubbleType && !coreEnclosedRegion
    val wall = when {
        fullBoxFreeText -> null
        freeForm -> null
        coreMaskCount == 0 && hasRestrictedMask -> null
        else -> coreWallMask
    }
    val fallbackBox = paddedBubbleBoxInCrop(
        bubbleBox = bubbleBox,
        workRect = workRect,
        pageWidth = pageWidth,
        pageHeight = pageHeight,
        cropWidth = width,
        cropHeight = height,
        padPx = AI_MASK_FALLBACK_PAD_PX,
    )
    if (fullBoxFreeText) {
        // Duvar yok: tam padli kutu DBNet/çekirdek maskesiyle birleştirilir.
        return unionMaskWithBox(base, width, height, fallbackBox)
    }
    val covered = ensureAiMaskCoverage(
        mask = base,
        width = width,
        height = height,
        coverageBox = coreBubbleRect,
        fallbackBox = fallbackBox,
    )
    if (covered !== base) {
        return LamaInpaintEngine.dilateMaskKeepWall(covered, wall, width, height, radius = 0)
    }
    // Kapalı baloncukta 4 px yeter; çizim üstü serbest metinde kalın beyaz/siyah
    // harf konturları kalmasın diye 7 px genişletilir (global).
    // Çizim üstü (gerçek çizim oranı yüksek) veya kapalı olmayan kutuda kalın
    // beyaz harf konturu tamamen maske içinde kalsın: LaMa beyazı değil dokuyu uzatsın.
    val radius = if (!coreEnclosedRegion || coreArtworkRatio >= 0.20f) 8 else 4
    return LamaInpaintEngine.dilateMaskKeepWall(base, wall, width, height, radius = radius)
}

/**
 * LaMa maskesi baloncuk kutusu alaninin en az %5'ini kaplamiyorsa (DBNet ve
 * cekirdek maskesi bos/zayif) [fallbackBox] dolu dikdortgen maskesine duser.
 * Aksi halde [mask] aynen doner. Saf; JVM'de test edilir.
 */
internal fun ensureAiMaskCoverage(
    mask: BooleanArray,
    width: Int,
    height: Int,
    coverageBox: BubbleBox,
    fallbackBox: BubbleBox,
    minAreaRatio: Float = AI_MASK_MIN_AREA_RATIO,
): BooleanArray {
    if (width <= 0 || height <= 0 || mask.size != width * height) return mask
    val left = coverageBox.left.coerceIn(0, width)
    val top = coverageBox.top.coerceIn(0, height)
    val right = coverageBox.right.coerceIn(left, width)
    val bottom = coverageBox.bottom.coerceIn(top, height)
    val area = (right - left).toLong() * (bottom - top).toLong()
    var covered = 0
    if (area > 0) {
        for (y in top until bottom) {
            val row = y * width
            for (x in left until right) {
                if (mask[row + x]) covered++
            }
        }
    }
    val ratio = if (area > 0) covered.toFloat() / area.toFloat() else 0f
    if (area > 0 && ratio >= minAreaRatio) return mask

    val fLeft = fallbackBox.left.coerceIn(0, width)
    val fTop = fallbackBox.top.coerceIn(0, height)
    val fRight = fallbackBox.right.coerceIn(fLeft, width)
    val fBottom = fallbackBox.bottom.coerceIn(fTop, height)
    if (fRight <= fLeft || fBottom <= fTop) return mask
    val out = BooleanArray(width * height)
    for (y in fTop until fBottom) {
        val row = y * width
        for (x in fLeft until fRight) out[row + x] = true
    }
    return out
}

/**
 * Sınırlı LRU [InpaintResult] önbelleği.
 *
 * Tahliye yalnız kaydı düşürür; bitmap'leri **recycle etmez**. Aynı örnek
 * çağırana teslim edilmiş olabileceği için sahiplik GC'ye bırakılır.
 */
internal class InpaintResultCache(private val maxSize: Int = 8) {

    private val entries = object : LinkedHashMap<String, InpaintResult>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, InpaintResult>?): Boolean =
            size > maxSize
    }

    fun take(key: String): InpaintResult? = synchronized(entries) { entries.remove(key) }

    fun put(key: String, value: InpaintResult) {
        synchronized(entries) { entries[key] = value }
    }

    fun contains(key: String): Boolean = synchronized(entries) { entries.containsKey(key) }

    fun size(): Int = synchronized(entries) { entries.size }
}

/** OpenCV'siz deterministik temizleyici (testler ve OpenCV yoksa önizleme yedeği). */
@Singleton
class FakeInpainter @Inject constructor() : Inpainter {

    override suspend fun inpaint(pagePath: String, bubble: DetectedBubble, forcedMethod: CleanMethod): InpaintResult? =
        withContext(Dispatchers.Default) {
            runCatching {
                val (pageWidth, pageHeight) = CropBitmaps.pageSize(pagePath) ?: return@runCatching null
                val cropRect = InpaintPixelCore.expandCropRect(
                    box = bubble.box,
                    fallbackLike = CropBitmaps.needsWideCropContext(bubble),
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                )
                val crop = CropBitmaps.decodeCrop(pagePath, cropRect) ?: return@runCatching null
                val (workCrop, workRect) = CropBitmaps.padPageEdgeCrop(crop, cropRect, pageHeight)
                try {
                    runInpaintCore(workCrop, bubble, forcedMethod, workRect).second
                } finally {
                    if (workCrop !== crop && !workCrop.isRecycled) workCrop.recycle()
                    if (!crop.isRecycled) crop.recycle()
                }
            }.getOrNull()
        }
}
