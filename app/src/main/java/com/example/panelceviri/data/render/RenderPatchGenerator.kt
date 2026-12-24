package com.example.panelceviri.data.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.panelceviri.data.analysis.TraceScope
import com.example.panelceviri.data.analysis.TraceSession
import com.example.panelceviri.data.local.DetectedBubbleDao
import com.example.panelceviri.data.local.RenderPatchDao
import com.example.panelceviri.data.local.entity.RenderPatchEntity
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod
import com.example.panelceviri.domain.render.RenderEligibility
import com.example.panelceviri.domain.render.RenderPatch
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.ml.render.CropBitmaps
import com.example.panelceviri.ml.render.InpaintPixelCore
import com.example.panelceviri.ml.render.Inpainter
import com.example.panelceviri.ml.typeset.TypesetInput
import com.example.panelceviri.ml.typeset.TypesetLayoutEngine
import com.example.panelceviri.ml.typeset.TypesetResult
import com.example.panelceviri.ml.typeset.Typesetter
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Üretilmiş yama + önizleme bitmap'leri (bitmap'lerin sahibi çağırandır). */
data class GeneratedPatch(
    val patch: RenderPatch,
    val patchBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val typeset: TypesetResult?,
    val cropRect: com.example.panelceviri.domain.analysis.BubbleBox,
    /** Baskın zemine göre çözülmüş metin rengi (overlay 2. geçişi de kullanır, #53). */
    val textColor: Int = com.example.panelceviri.domain.render.BubbleTextStyle.BLACK,
    /** Dış kontur rengi; koyu yazıya beyaz, açık yazıya siyah (#56 Paket 3). */
    val strokeColor: Int? = null,
)

/**
 * Temizleme + yerleştirme + önbellek + DB kaydını tek noktada toplar.
 * Ağ çağrısı yapmaz; ağır işler inpainter/typesetter içinde Default/IO üzerindedir.
 */
@Singleton
class RenderPatchGenerator @Inject constructor(
    private val inpainter: Inpainter,
    private val typesetter: Typesetter,
    private val cacheManager: RenderPatchCacheManager,
    private val patchDao: RenderPatchDao,
    private val bubbleDao: DetectedBubbleDao,
    private val traceScope: TraceScope,
) {

    suspend fun generate(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        textOverride: String? = null,
    ): GeneratedPatch? = generateInternal(
        bubble = bubble,
        settings = settings,
        textOverride = textOverride,
        persistBubblePatch = true,
        stitchGroupId = null,
        typesetWidthOverride = null,
        fixedFontSizePx = null,
    )

    private suspend fun generateInternal(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        textOverride: String?,
        persistBubblePatch: Boolean,
        stitchGroupId: String?,
        typesetWidthOverride: Int? = null,
        fixedFontSizePx: Float? = null,
    ): GeneratedPatch? {
        val trace = traceScope.current ?: TraceSession.NOOP
        val pageNumber = bubble.pageIndex + 1
        val traceId = if (trace.enabled) "p$pageNumber-" + bubble.id.take(10) else ""
        fun traceEvent(type: String, fields: Map<String, Any?>) {
            if (trace.enabled) trace.event(pageNumber, type, traceId = traceId, fields = fields)
        }
        val ineligibleReason = RenderEligibility.ineligibilityReason(
            bubble,
            settings.translateSfx,
            settings.replaceSfx,
            settings.translateFreeText,
        )
        traceEvent(
            "render_eligibility",
            mapOf(
                "bubbleId" to bubble.id,
                "box" to bubble.box,
                "effectiveType" to bubble.effectiveType.name,
                "storedType" to bubble.type.name,
                "isIgnored" to bubble.isIgnored,
                "translateSfx" to settings.translateSfx,
                "replaceSfx" to settings.replaceSfx,
                "translateFreeText" to settings.translateFreeText,
                "eligible" to (ineligibleReason == null),
                "reason" to ineligibleReason,
                "manualCleanMethod" to bubble.manualCleanMethod?.name,
            ),
        )
        if (!RenderEligibility.isEligible(
                bubble,
                settings.translateSfx,
                settings.replaceSfx,
                settings.translateFreeText,
            )
        ) {
            return null
        }
        val text = textOverride ?: RenderEligibility.displayText(bubble)
        traceEvent(
            "render_display_text",
            mapOf(
                "textOverride" to textOverride,
                "translateOverride" to bubble.translateOverride,
                "translatedText" to bubble.translatedText,
                "ocrText" to bubble.ocrText,
                "ocrRawText" to bubble.ocrRawText,
                "displayText" to text,
                "hasDisplayText" to RenderEligibility.hasDisplayText(bubble),
                "isTranslationManual" to bubble.isTranslationManual,
            ),
        )
        val patchKey = if (stitchGroupId != null) {
            RenderPatch.stitchKey(stitchGroupId, bubble.pageIndex)
        } else {
            RenderPatch.bubbleKey(bubble.id)
        }
        // Hash'i güncel disk yaması varsa inpaint atlanır (kaydırma akıcılığı).
        tryDiskPatch(bubble, settings, text, patchKey)?.let {
            traceEvent("render_disk_cache_hit", mapOf("patchKey" to patchKey, "inputHash" to it.patch.inputHash))
            return it
        }
        val forced = bubble.manualCleanMethod ?: CleanMethod.AUTO
        val inpaintStartedAt = System.currentTimeMillis()
        val inpainted = inpainter.inpaint(bubble.pagePath, bubble, forced) ?: run {
            traceEvent("render_inpaint_failed", mapOf("forcedMethod" to forced.name))
            return null
        }
        val inpaintDurationMs = System.currentTimeMillis() - inpaintStartedAt
        val core = inpainted.core
        traceEvent(
            "inpaint_core_flags",
            mapOf(
                "durationMs" to inpaintDurationMs,
                "method" to inpainted.method.name,
                "dominantBg" to String.format(java.util.Locale.US, "%08X", inpainted.dominantBg),
                "cropRect" to inpainted.cropRect,
                "targetRect" to inpainted.targetRect,
                "shape" to inpainted.shape.name,
                "carvedCorner" to inpainted.carvedCorner,
                "enclosedRegion" to core?.enclosedRegion,
                "effectiveEnclosed" to core?.effectiveEnclosed,
                "floodActive" to core?.floodActive,
                "leakedIntoRect" to core?.leakedIntoRect,
                "ignoreRectExterior" to core?.ignoreRectExterior,
                "frameLike" to core?.frameLike,
                "bubbleRect" to core?.bubbleRect,
                "glyphCount" to core?.glyphCount,
                "wallCount" to core?.wallCount,
                "maskCount" to core?.maskCount,
            ),
        )
        if (trace.enabled) {
            trace.saveBitmap(pageNumber, traceId, "patch", inpainted.patchBitmap)
            trace.saveBitmap(pageNumber, traceId, "clean_mask", inpainted.maskBitmap)
            val wall = core?.wallMask
            if (wall != null) {
                val w = inpainted.patchBitmap.width
                val h = inpainted.patchBitmap.height
                if (wall.size == w * h) {
                    val wallBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        val pixels = IntArray(w * h) { index ->
                            if (wall[index]) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                        }
                        wallBitmap.setPixels(pixels, 0, w, 0, 0, w, h)
                        trace.saveBitmap(pageNumber, traceId, "wall_mask", wallBitmap)
                    } finally {
                        wallBitmap.recycle()
                    }
                }
            }
        }
        val typeset = if (!text.isNullOrBlank()) {
            val pageScale = pageScaleFor(bubble.pagePath)
            val activeCustomFontPath = settings.customFontPath
                .takeIf { settings.overlayFont == com.example.panelceviri.domain.translation.TranslationFont.CUSTOM }
            val input = TypesetInput(
                text = text,
                box = widenForStitch(inpainted.targetRect, typesetWidthOverride),
                shape = inpainted.shape,
                manualFontSizeSp = fixedFontSizePx ?: bubble.manualFontSizeSp?.times(pageScale),
                allowShrinkBelowManual = fixedFontSizePx != null,
                font = settings.overlayFont,
                minFontSizeSp = settings.overlayMinFontSize * pageScale,
                maxFontSizeSp = effectiveMaxSp(settings, bubble, pageScale),
                applyEllipseShrink = applyEllipseShrinkFor(bubble),
                customFontPath = activeCustomFontPath,
                pageScale = pageScale,
            )
            val initial = typesetter.layout(input)
            maybeExpandTinyFreeTextLayout(
                bubble = bubble,
                input = input,
                initial = initial,
                cropRect = inpainted.cropRect,
                allowAutoGrow = fixedFontSizePx == null && bubble.manualFontSizeSp == null,
            )
        } else {
            null
        }
        val hash = RenderPatchCacheManager.inputHash(
            pagePath = bubble.pagePath,
            pageIndex = bubble.pageIndex,
            left = bubble.box.left,
            top = bubble.box.top,
            right = bubble.box.right,
            bottom = bubble.box.bottom,
            text = text.orEmpty(),
            cleanMethod = inpainted.method.name,
            manualFontSizeSp = bubble.manualFontSizeSp,
            fontName = settings.overlayFont.name,
            minFontSizeSp = settings.overlayMinFontSize,
            maxFontSizeSp = settings.overlayMaxFontSize,
            fontIdentity = customFontIdentity(settings),
        )
        val file = cacheManager.putBitmap(hash, inpainted.patchBitmap)
        val patch = RenderPatch(
            patchKey = patchKey,
            chapterId = bubble.chapterId,
            pagePath = bubble.pagePath,
            pageIndex = bubble.pageIndex,
            box = bubble.box,
            innerBox = typeset?.innerBox ?: inpainted.targetRect,
            patchFilePath = file.absolutePath,
            inputHash = hash,
            fontSizeSp = typeset?.fontSizeSp ?: bubble.manualFontSizeSp ?: 0f,
            isOverflow = typeset?.isOverflow ?: false,
            cleanMethod = inpainted.method,
            updatedAt = System.currentTimeMillis(),
        )
        if (persistBubblePatch || stitchGroupId != null) {
            patchDao.upsert(RenderPatchEntity.fromDomain(patch))
        }
        // Metin rengi şeffaf yama kenarından değil gerçek dominantBg'den çözülür.
        // Dokulu zemin (TELEA/LaMa) yazıyı yutabildiği için dış kontur zorlanır.
        val isTextured = inpainted.method == com.example.panelceviri.domain.render.CleanMethod.LAMA ||
            inpainted.method == com.example.panelceviri.domain.render.CleanMethod.TELEA
        val (textColor, strokeColor) =
            com.example.panelceviri.domain.render.BubbleTextStyle.analyze(
                inpainted.dominantBg,
                texturedBackground = isTextured,
                sampledInkColor = inpainted.sampledInkColor,
            )
        cacheManager.putTextStyle(hash, textColor, strokeColor)
        typeset?.let { t ->
            traceEvent(
                "render_typeset",
                mapOf(
                    "fontSizeSp" to t.fontSizeSp,
                    "lines" to t.lines,
                    "innerBox" to t.innerBox,
                    "clipRect" to t.clipRect,
                    "isOverflow" to t.isOverflow,
                    "lineSpacing" to t.lineSpacing,
                    "usedWordBreak" to t.usedWordBreak,
                    "textColor" to textColor,
                    "strokeColor" to strokeColor,
                ),
            )
        }
        return GeneratedPatch(
            patch = patch,
            patchBitmap = inpainted.patchBitmap,
            maskBitmap = inpainted.maskBitmap,
            typeset = typeset,
            cropRect = inpainted.cropRect,
            textColor = textColor,
            strokeColor = strokeColor,
        )
    }

    /** Sayfa genişliğinden punto ölçeği (bounds-only okuma; bulunamazsa 1080 varsayımı). */
    private fun pageScaleFor(pagePath: String): Float {
        val pageWidthPx = runCatching { CropBitmaps.pageSize(pagePath)?.first }.getOrNull() ?: 1080
        return TypesetLayoutEngine.pageScaleFor(pageWidthPx)
    }

    private suspend fun maybeExpandTinyFreeTextLayout(
        bubble: DetectedBubble,
        input: TypesetInput,
        initial: TypesetResult,
        cropRect: BubbleBox,
        allowAutoGrow: Boolean,
    ): TypesetResult {
        if (!needsTinyFreeTextExpansion(bubble, input, initial)) return initial
        val (pageWidth, pageHeight) = CropBitmaps.pageSize(bubble.pagePath) ?: return initial
        val neighbors = try {
            bubbleDao.getByPage(bubble.pagePath)
                .asSequence()
                .filterNot { it.id == bubble.id }
                .map { BubbleBox(it.left, it.top, it.right, it.bottom) }
                .filter { it.intersectionWith(bubble.box) == null }
                .toList()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
        return typesetWithTinyFreeTextExpansion(
            typesetter = typesetter,
            bubble = bubble,
            input = input,
            initial = initial,
            cropRect = cropRect,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            neighborBoxes = neighbors,
            allowAutoGrow = allowAutoGrow,
        )
    }

    /**
     * Otomatik tavan punto (sayfa-px): ayar üst sınırının ölçeklenmişi,
     * orijinal satır yüksekliğinin ~1.35 katı ve sayfa genişliğinin %4,5'i
     * sert tavanından küçük olanı; büyük baloncukta kısa metin dev pankarta
     * şişmez. Tavan 360px'de ~16,2sp'ye kilitlenir.
     */
    private fun effectiveMaxSp(
        settings: TranslationSettings,
        bubble: DetectedBubble,
        pageScale: Float,
    ): Float {
        val scaledMin = settings.overlayMinFontSize * pageScale
        val scaledMax = settings.overlayMaxFontSize * pageScale
        val pageWidthPx = runCatching { CropBitmaps.pageSize(bubble.pagePath)?.first }
            .getOrNull() ?: 1080
        val hardCeiling = pageWidthPx * TypesetLayoutEngine.HARD_CEILING_RATIO
        if (bubble.maxLineHeightPx <= 0) {
            return minOf(scaledMax, hardCeiling).coerceAtLeast(scaledMin)
        }
        val cap = maxOf(18f * pageScale, bubble.maxLineHeightPx * 1.65f)
        return minOf(scaledMax, cap, hardCeiling).coerceAtLeast(scaledMin)
    }

    /** Özel font dosyası kimliği: inputHash'e girer, dosya değişirse yama yenilenir. */
    private fun customFontIdentity(settings: TranslationSettings): String {
        if (settings.overlayFont != com.example.panelceviri.domain.translation.TranslationFont.CUSTOM) return ""
        val path = settings.customFontPath?.trim()?.takeIf { it.isNotEmpty() } ?: return ""
        val file = File(path)
        return if (file.canRead()) {
            "custom:${file.name}:${file.length()}:${file.lastModified()}"
        } else {
            "custom:missing"
        }
    }

    /** Sıkı FALLBACK kutusunda ikinci elips daraltması yok (#53). */
    internal fun applyEllipseShrinkFor(bubble: DetectedBubble): Boolean =
        bubble.detectionSource != DetectionSource.ONNX_TEXT &&
            !(CropBitmaps.fallbackLike(bubble) && !bubble.hasBubbleRegion)

    /** Dikiş parçasında dar kutuyu ortak genişliğe ortalayarak genişletir. */
    private fun widenForStitch(
        rect: com.example.panelceviri.domain.analysis.BubbleBox,
        widthOverride: Int?,
    ): com.example.panelceviri.domain.analysis.BubbleBox {
        if (widthOverride == null || widthOverride <= rect.width) return rect
        val centerX = rect.centerX
        return com.example.panelceviri.domain.analysis.BubbleBox.of(
            (centerX - widthOverride / 2f).toInt(),
            rect.top,
            (centerX + widthOverride / 2f).toInt(),
            rect.bottom,
        )
    }

    /** Temizlenmiş yama bitmap'inin kenar halkasından metin/stroke renklerini çözer. */
    private fun textStyleOf(bitmap: Bitmap, texturedBackground: Boolean = false): Pair<Int, Int?> {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return com.example.panelceviri.domain.render.BubbleTextStyle.BLACK to
                com.example.panelceviri.domain.render.BubbleTextStyle.WHITE
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val bg = com.example.panelceviri.domain.render.BubbleTextStyle.dominantBorderColor(pixels, width, height)
        return com.example.panelceviri.domain.render.BubbleTextStyle.analyze(
            bg,
            texturedBackground = texturedBackground,
        )
    }

    /**
     * DB'deki yama satırı güncel girdilerle aynı hash'i üretiyorsa ve WebP
     * dosyası varsa inpaint çalıştırmadan diskten döndürür. Typeset yalnızca
     * ölçümle (ucuz) yeniden hesaplanır; punto kayıtlı boyuta sabitlenir.
     */
    private suspend fun tryDiskPatch(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        text: String?,
        patchKey: String,
    ): GeneratedPatch? {
        val existing = runCatching { patchDao.getByKey(patchKey) }.getOrNull()
            ?.toDomain() ?: return null
        // Hash değeri (sp) ile typeset değeri (sayfa-px) ayrı taşınır:
        // bubble.manualFontSizeSp kullanıcı sp'sidir (ölçeklenir),
        // existing.fontSizeSp zaten sayfa-px olarak kayıtlıdır (ölçeklenmez).
        val pageScale = pageScaleFor(bubble.pagePath)
        data class ManualCandidate(val hashValue: Float?, val typesetValue: Float?)
        val manualCandidates = mutableListOf<ManualCandidate>()
        bubble.manualFontSizeSp?.let { manualCandidates += ManualCandidate(it, it * pageScale) }
        existing.fontSizeSp.takeIf { it > 0f }?.let {
            manualCandidates += ManualCandidate(it, it)
        }
        manualCandidates += ManualCandidate(null, null)
        val distinctCandidates = manualCandidates.distinctBy { it.hashValue }
        val matchedIndex = distinctCandidates.indexOfFirst { candidate ->
            RenderPatchCacheManager.inputHash(
                pagePath = bubble.pagePath,
                pageIndex = bubble.pageIndex,
                left = bubble.box.left,
                top = bubble.box.top,
                right = bubble.box.right,
                bottom = bubble.box.bottom,
                text = text.orEmpty(),
                cleanMethod = existing.cleanMethod.name,
                manualFontSizeSp = candidate.hashValue,
                fontName = settings.overlayFont.name,
                minFontSizeSp = settings.overlayMinFontSize,
                maxFontSizeSp = settings.overlayMaxFontSize,
                fontIdentity = customFontIdentity(settings),
            ) == existing.inputHash
        }
        if (matchedIndex < 0) return null
        val matchedTypeset = distinctCandidates[matchedIndex].typesetValue

        val file = File(existing.patchFilePath)
        if (!file.exists()) return null
        val bitmap = decodePatchBitmap(file.absolutePath) ?: return null
        val (pageWidth, pageHeight) = CropBitmaps.pageSize(bubble.pagePath)
            ?: run {
                bitmap.recycle()
                return null
            }
        val expectedCropRect = expectedCropRect(bubble, pageWidth, pageHeight)
        if (bitmap.width != expectedCropRect.width || bitmap.height != expectedCropRect.height) {
            bitmap.recycle()
            return null
        }
        val shape = inferShape(bubble)
        val applyEllipseShrink = applyEllipseShrinkFor(bubble)
        var expandedFromDisk = false
        val typeset = if (!text.isNullOrBlank()) {
            val activeCustomFontPath = settings.customFontPath
                .takeIf { settings.overlayFont == com.example.panelceviri.domain.translation.TranslationFont.CUSTOM }
            val input = TypesetInput(
                text = text,
                box = inverseInnerBox(existing.innerBox, shape, applyEllipseShrink),
                shape = shape,
                manualFontSizeSp = matchedTypeset ?: existing.fontSizeSp.takeIf { it > 0f },
                font = settings.overlayFont,
                minFontSizeSp = settings.overlayMinFontSize * pageScale,
                maxFontSizeSp = effectiveMaxSp(settings, bubble, pageScale),
                applyEllipseShrink = applyEllipseShrink,
                customFontPath = activeCustomFontPath,
                pageScale = pageScale,
            )
            val initial = typesetter.layout(input)
            maybeExpandTinyFreeTextLayout(
                bubble = bubble,
                input = input,
                initial = initial,
                cropRect = expectedCropRect,
                allowAutoGrow = matchedTypeset == null && bubble.manualFontSizeSp == null,
            ).also { expandedFromDisk = it !== initial }
        } else {
            null
        }
        val patch = if (typeset != null && expandedFromDisk) {
            existing.copy(
                innerBox = typeset.innerBox,
                fontSizeSp = typeset.fontSizeSp,
                isOverflow = typeset.isOverflow,
            ).also { patchDao.upsert(RenderPatchEntity.fromDomain(it)) }
        } else {
            existing
        }
        val (textColor, strokeColor) = cacheManager.readTextStyle(existing.inputHash)
            ?: textStyleOf(
                bitmap,
                existing.cleanMethod == CleanMethod.LAMA || existing.cleanMethod == CleanMethod.TELEA,
            )
        return GeneratedPatch(
            patch = patch,
            patchBitmap = bitmap,
            maskBitmap = deriveMaskBitmap(bitmap),
            typeset = typeset,
            cropRect = expectedCropRect,
            textColor = textColor,
            strokeColor = strokeColor,
        )
    }

    private fun expectedCropRect(
        bubble: DetectedBubble,
        pageWidth: Int,
        pageHeight: Int,
    ): com.example.panelceviri.domain.analysis.BubbleBox {
        val expanded = InpaintPixelCore.expandCropRect(
            box = bubble.box,
            fallbackLike = CropBitmaps.needsWideCropContext(bubble),
            pageWidth = pageWidth,
            pageHeight = pageHeight,
        )
        val padTop = if (expanded.top <= 0) CropBitmaps.PAGE_EDGE_PAD_PX else 0
        val padBottom = if (expanded.bottom >= pageHeight) CropBitmaps.PAGE_EDGE_PAD_PX else 0
        return com.example.panelceviri.domain.analysis.BubbleBox.of(
            expanded.left,
            expanded.top - padTop,
            expanded.right,
            expanded.bottom + padBottom,
        )
    }

    internal fun inferShape(bubble: DetectedBubble): BubbleShapeKind = when {
        // ONNX_TEXT zaten sıkı metin kutusu: elips daraltması ikinci kez uygulanmaz.
        bubble.detectionSource == DetectionSource.ONNX_TEXT -> BubbleShapeKind.RECTANGLE
        CropBitmaps.onnxBubble(bubble) -> BubbleShapeKind.OVAL_BUBBLE
        bubble.hasBubbleRegion -> BubbleShapeKind.ELLIPSE
        else -> BubbleShapeKind.RECTANGLE
    }

    /** Kayıtlı iç kutudan yaklaşık dış kutuyu geri kurar (typeset tekrarı için). */
    private fun inverseInnerBox(
        inner: com.example.panelceviri.domain.analysis.BubbleBox,
        shape: BubbleShapeKind,
        applyEllipseShrink: Boolean = true,
    ): com.example.panelceviri.domain.analysis.BubbleBox {
        val useEllipse = applyEllipseShrink && shape != BubbleShapeKind.RECTANGLE
        val widthFactor = if (useEllipse) {
            com.example.panelceviri.ml.typeset.TypesetLayoutEngine.ELLIPSE_WIDTH_FACTOR
        } else {
            1f - 2f * com.example.panelceviri.ml.typeset.TypesetLayoutEngine.INNER_MARGIN_FRACTION
        }
        val heightFactor = if (useEllipse) {
            com.example.panelceviri.ml.typeset.TypesetLayoutEngine.ELLIPSE_HEIGHT_FACTOR
        } else {
            1f - 2f * com.example.panelceviri.ml.typeset.TypesetLayoutEngine.INNER_MARGIN_FRACTION
        }
        val outerWidth = inner.width / widthFactor
        val outerHeight = inner.height / heightFactor
        val centerX = (inner.left + inner.right) / 2f
        val centerY = (inner.top + inner.bottom) / 2f
        return com.example.panelceviri.domain.analysis.BubbleBox.of(
            (centerX - outerWidth / 2f).toInt(),
            (centerY - outerHeight / 2f).toInt(),
            (centerX + outerWidth / 2f).toInt(),
            (centerY + outerHeight / 2f).toInt(),
        )
    }

    /** Yama alpha'sından maske bitmap'i türetir (opaque alan = maske). */
    private fun deriveMaskBitmap(patchBitmap: Bitmap): Bitmap {
        val width = patchBitmap.width
        val height = patchBitmap.height
        val pixels = IntArray(width * height)
        patchBitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val maskPixels = IntArray(pixels.size) { index ->
            if (((pixels[index] ushr 24) and 0xFF) == 0xFF) 0xFFFFFFFF.toInt() else 0
        }
        return Bitmap.createBitmap(maskPixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /**
     * Birleşik grubun bir parçası için yama üretir. [partText] o parçaya düşen
     * metindir; tüm gruba aynı metin verilmez. Yalnız `stitch:` anahtarı yazılır.
     */
    suspend fun generateForStitchPart(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        partText: String,
        groupId: String,
        typesetWidthOverride: Int? = null,
        fixedFontSizePx: Float? = null,
    ): GeneratedPatch? = generateInternal(
        bubble = bubble,
        settings = settings,
        textOverride = partText,
        persistBubblePatch = false,
        stitchGroupId = groupId,
        typesetWidthOverride = typesetWidthOverride,
        fixedFontSizePx = fixedFontSizePx,
    )

    /**
     * LLM ağ yanıtı beklenirken çağrılır: pahalı inpaint işini önden ısıtır
     * (Inpainter önbelleği varsa render sırasında anında döner). Hata yutulur;
     * iptal (CancellationException) yutulmaz.
     */
    suspend fun prewarm(bubble: DetectedBubble, settings: TranslationSettings) {
        val forced = bubble.manualCleanMethod ?: CleanMethod.AUTO
        inpainter.prewarm(bubble.pagePath, bubble, forced)
    }

    /**
     * Birleşik grubun tüm parçalarını **ortak punto** ile üretir (10-c).
     *
     * İlk geçiş her parça için doğal puntoyu öğrenir, ikinci geçiş en küçük
     * puntoyu tüm parçalara zorlar; böylece iki sayfaya yayılan tek çeviri aynı
     * görsel ölçekte çizilir. Dönen yamaların bitmap sahibi çağırandır.
     */
    suspend fun generateForStitchParts(
        parts: List<DetectedBubble>,
        texts: List<String>,
        settings: TranslationSettings,
        groupId: String,
    ): List<GeneratedPatch> {
        if (parts.isEmpty()) return emptyList()
        val forcedSize = parts.mapNotNull { it.manualFontSizeSp }.minOrNull()
        val normalized = parts.map { it.copy(isIgnored = false) }
        val usable = normalized.mapIndexedNotNull { index, part ->
            val text = texts.getOrElse(index) { "" }
            if (text.isBlank()) null else part to text
        }
        if (usable.isEmpty()) return emptyList()

        val firstPass = usable.mapNotNull { (part, text) ->
            runCatching {
                generateForStitchPart(part.copy(manualFontSizeSp = forcedSize), settings, text, groupId)
            }.getOrNull()
        }
        val sizes = firstPass.mapNotNull { it.typeset?.fontSizeSp?.takeIf { size -> size > 0f } }
        val common = sizes.minOrNull() ?: forcedSize
        // Dar 1 kelimelik parçanın typeset genişliği birleşik ortak genişliğe tamamlanır.
        val commonWidth = usable.maxOfOrNull { it.first.box.width }
        if (common == null && commonWidth == null) return firstPass

        return usable.mapNotNull { (part, text) ->
            runCatching {
                // common zaten sayfa-px'tir; manualFontSizeSp olarak tekrar
                // vermek pageScale ile İKİNCİ kez çarpıp dev puntaya yol açıyordu.
                // fixedFontSizePx doğrudan geçer (çarpma yok).
                generateForStitchPart(
                    bubble = part,
                    settings = settings,
                    partText = text,
                    groupId = groupId,
                    typesetWidthOverride = commonWidth,
                    fixedFontSizePx = common,
                )
            }.getOrNull()
        }
    }

    suspend fun decodePatchBitmap(filePath: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(filePath) }.getOrNull()
    }

    suspend fun patchesForPage(pagePath: String): List<RenderPatch> =
        patchDao.getByPage(pagePath).map { it.toDomain() }
}

/** Expands box around its center while staying inside crop/page bounds and clear of neighbors. */
internal fun expandTinyFreeTextBox(
    box: BubbleBox,
    cropRect: BubbleBox,
    pageWidth: Int,
    pageHeight: Int,
    neighborBoxes: List<BubbleBox>,
    scaleFactor: Float = 1.30f,
): BubbleBox {
    if (pageWidth <= 0 || pageHeight <= 0) return box
    val pageBounds = BubbleBox(0, 0, pageWidth, pageHeight)
    val bounds = cropRect.intersectionWith(pageBounds) ?: return box.clampTo(pageWidth, pageHeight)
    val original = box.intersectionWith(bounds) ?: return box.clampTo(pageWidth, pageHeight)
    if (original.width <= 0 || original.height <= 0 ||
        !scaleFactor.isFinite() || scaleFactor <= 1f
    ) {
        return original
    }

    val width = (original.width * scaleFactor).roundToInt().coerceIn(original.width, bounds.width)
    val height = (original.height * scaleFactor).roundToInt().coerceIn(original.height, bounds.height)
    var left = (original.centerX - width / 2f).roundToInt()
        .coerceIn(bounds.left, bounds.right - width)
    var top = (original.centerY - height / 2f).roundToInt()
        .coerceIn(bounds.top, bounds.bottom - height)
    var right = left + width
    var bottom = top + height

    for (neighbor in neighborBoxes) {
        if (neighbor == box || neighbor.intersectionWith(box) != null) continue
        when {
            neighbor.right <= box.left -> left = max(left, min(box.left, neighbor.right + FREE_TEXT_NEIGHBOR_GAP_PX))
            neighbor.left >= box.right -> right = min(right, max(box.right, neighbor.left - FREE_TEXT_NEIGHBOR_GAP_PX))
        }
        when {
            neighbor.bottom <= box.top -> top = max(top, min(box.top, neighbor.bottom + FREE_TEXT_NEIGHBOR_GAP_PX))
            neighbor.top >= box.bottom -> bottom = min(bottom, max(box.bottom, neighbor.top - FREE_TEXT_NEIGHBOR_GAP_PX))
        }
    }

    return BubbleBox(left, top, right.coerceAtLeast(left), bottom.coerceAtLeast(top))
}

internal fun needsTinyFreeTextExpansion(
    bubble: DetectedBubble,
    input: TypesetInput,
    result: TypesetResult,
): Boolean = bubble.effectiveType == BubbleType.FREE_TEXT &&
    !bubble.hasBubbleRegion &&
    (result.fontSizeSp < 9.5f * input.pageScale || result.isOverflow)

internal suspend fun typesetWithTinyFreeTextExpansion(
    typesetter: Typesetter,
    bubble: DetectedBubble,
    input: TypesetInput,
    initial: TypesetResult,
    cropRect: BubbleBox,
    pageWidth: Int,
    pageHeight: Int,
    neighborBoxes: List<BubbleBox>,
    allowAutoGrow: Boolean,
): TypesetResult {
    if (!needsTinyFreeTextExpansion(bubble, input, initial)) return initial
    val expandedBox = expandTinyFreeTextBox(
        box = input.box,
        cropRect = cropRect,
        pageWidth = pageWidth,
        pageHeight = pageHeight,
        neighborBoxes = neighborBoxes,
    )
    if (expandedBox == input.box) return initial
    val expanded = typesetter.layout(
        input.copy(
            box = expandedBox,
            manualFontSizeSp = if (allowAutoGrow) null else input.manualFontSizeSp,
        ),
    )
    return if (expanded.fontSizeSp > initial.fontSizeSp * 1.05f && !expanded.isOverflow) {
        expanded
    } else {
        initial
    }
}

private const val FREE_TEXT_NEIGHBOR_GAP_PX = 6
