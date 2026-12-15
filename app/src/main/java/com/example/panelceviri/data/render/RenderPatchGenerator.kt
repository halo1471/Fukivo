package com.example.panelceviri.data.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.panelceviri.data.local.RenderPatchDao
import com.example.panelceviri.data.local.entity.RenderPatchEntity
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionFingerprintProvider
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
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "RenderPatchGen"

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
    private val detectionSettingsStore: com.example.panelceviri.data.analysis.DetectionSettingsStore,
    private val fingerprintProvider: DetectionFingerprintProvider = DetectionFingerprintProvider.None,
) {

    suspend fun generate(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        textOverride: String? = null,
        siblingBoxes: List<com.example.panelceviri.domain.analysis.BubbleBox> = emptyList(),
    ): GeneratedPatch? = generateInternal(
        bubble = bubble,
        settings = settings,
        textOverride = textOverride,
        persistBubblePatch = true,
        stitchGroupId = null,
        siblingBoxes = siblingBoxes,
    )

    private suspend fun generateInternal(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        textOverride: String?,
        persistBubblePatch: Boolean,
        stitchGroupId: String?,
        typesetWidthOverride: Int? = null,
        siblingBoxes: List<com.example.panelceviri.domain.analysis.BubbleBox> = emptyList(),
        fixedFontSizePx: Float? = null,
    ): GeneratedPatch? {
        // text_free kesin kapısı (Tur 1): kapalı anahtarda FREE_TEXT +
        // bölge kanıtsız kutu temizleme hattına girmez.
        val includeTextFree = runCatching { detectionSettingsStore.includeTextFreeNow() }
            .getOrDefault(true)
        if (!RenderEligibility.isEligible(
                bubble,
                settings.translateSfx,
                settings.replaceSfx,
                includeTextFree,
            )
        ) {
            return null
        }
        val text = textOverride ?: RenderEligibility.displayText(bubble)
        val patchKey = if (stitchGroupId != null) {
            RenderPatch.stitchKey(stitchGroupId, bubble.pageIndex)
        } else {
            RenderPatch.bubbleKey(bubble.id)
        }
        val detectionFingerprint = runCatching { fingerprintProvider.current() }.getOrDefault("")
        // Hash'i güncel disk yaması varsa inpaint atlanır (kaydırma akıcılığı).
        tryDiskPatch(bubble, settings, text, patchKey, detectionFingerprint)?.let { return it }
        val forced = bubble.manualCleanMethod ?: CleanMethod.AUTO
        val inpainted = inpainter.inpaint(bubble.pagePath, bubble, forced, siblingBoxes) ?: return null
        if (!hasAnyMaskPixel(inpainted.maskBitmap)) {
            android.util.Log.w(
                TAG,
                "mask=0 yama: id=${bubble.id} box=${bubble.box} " +
                    "kaynak=${bubble.detectionSource} bölge=${bubble.hasBubbleRegion}",
            )
        }
        val pageWidth = pageWidthFor(bubble.pagePath)
        val pageScale = TypesetLayoutEngine.pageScaleFor(pageWidth)
        val typeset = if (!text.isNullOrBlank()) {
            typesetter.layout(
                TypesetInput(
                    text = text,
                    box = widenForStitch(inpainted.targetRect, typesetWidthOverride),
                    shape = inpainted.shape,
                    manualFontSizeSp = fixedFontSizePx ?: bubble.manualFontSizeSp?.times(pageScale),
                    font = settings.overlayFont,
                    minFontSizeSp = settings.overlayMinFontSize * pageScale,
                    maxFontSizeSp = autoMaxSp(settings, bubble, pageWidth, pageScale),
                    applyEllipseShrink = applyEllipseShrinkFor(bubble),
                    customFontPath = settings.customFontPath,
                    pageScale = pageScale,
                ),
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
            detectionFingerprint = detectionFingerprint,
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
        val (textColor, strokeColor) =
            com.example.panelceviri.domain.render.BubbleTextStyle.analyze(inpainted.dominantBg)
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

    /** Sayfa genişliğini (bounds-only okuma; bulunamazsa 1080 varsayımı) döndürür. */
    private fun pageWidthFor(pagePath: String): Int =
        runCatching { CropBitmaps.pageSize(pagePath)?.first }.getOrNull() ?: 1080

    /**
     * Otomatik tavan punto (sayfa-px). Aşama 13'te bant [TypesetLayoutEngine.autoMaxSp]
     * içine taşındı: sert tavan sayfa genişliğinin %4.5'i, yumuşak taban %2.6'sı.
     */
    private fun autoMaxSp(
        settings: TranslationSettings,
        bubble: DetectedBubble,
        pageWidthPx: Int,
        pageScale: Float,
    ): Float = TypesetLayoutEngine.autoMaxSp(
        pageWidthPx = pageWidthPx,
        pageScale = pageScale,
        overlayMinSp = settings.overlayMinFontSize,
        overlayMaxSp = settings.overlayMaxFontSize,
        maxLineHeightPx = bubble.maxLineHeightPx,
    )

    /** Özel font dosyası kimliği: inputHash'e girer, dosya değişirse yama yenilenir. */
    private fun customFontIdentity(settings: TranslationSettings): String {
        val path = settings.customFontPath?.trim()?.takeIf { it.isNotEmpty() } ?: return ""
        val file = File(path)
        return if (file.canRead()) {
            "custom:${file.name}:${file.length()}:${file.lastModified()}"
        } else {
            "custom:missing"
        }
    }

    /** Sıkı FALLBACK kutusunda ikinci elips daraltması yok (#53). */
    private fun applyEllipseShrinkFor(bubble: DetectedBubble): Boolean =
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
    private fun textStyleOf(bitmap: Bitmap): Pair<Int, Int?> {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return com.example.panelceviri.domain.render.BubbleTextStyle.BLACK to
                com.example.panelceviri.domain.render.BubbleTextStyle.WHITE
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val bg = com.example.panelceviri.domain.render.BubbleTextStyle.dominantBorderColor(pixels, width, height)
        return com.example.panelceviri.domain.render.BubbleTextStyle.analyze(bg)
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
        detectionFingerprint: String,
    ): GeneratedPatch? {
        val existing = runCatching { patchDao.getByKey(patchKey) }.getOrNull()
            ?.toDomain() ?: return null
        // Hash değeri (sp) ile typeset değeri (sayfa-px) ayrı taşınır:
        // bubble.manualFontSizeSp kullanıcı sp'sidir (ölçeklenir),
        // existing.fontSizeSp zaten sayfa-px olarak kayıtlıdır (ölçeklenmez).
        val pageWidth = pageWidthFor(bubble.pagePath)
        val pageScale = TypesetLayoutEngine.pageScaleFor(pageWidth)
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
                detectionFingerprint = detectionFingerprint,
            ) == existing.inputHash
        }
        if (matchedIndex < 0) return null
        val matchedTypeset = distinctCandidates[matchedIndex].typesetValue

        val file = File(existing.patchFilePath)
        if (!file.exists()) return null
        val bitmap = decodePatchBitmap(file.absolutePath) ?: return null
        val (sizeWidth, sizeHeight) = CropBitmaps.pageSize(bubble.pagePath)
            ?: run {
                bitmap.recycle()
                return null
            }
        val expectedCropRect = expectedCropRect(bubble, sizeWidth, sizeHeight)
        if (bitmap.width != expectedCropRect.width || bitmap.height != expectedCropRect.height) {
            bitmap.recycle()
            return null
        }
        val shape = inferShape(bubble)
        val applyEllipseShrink = applyEllipseShrinkFor(bubble)
        val typeset = if (!text.isNullOrBlank()) {
            typesetter.layout(
                TypesetInput(
                    text = text,
                    box = inverseInnerBox(existing.innerBox, shape, applyEllipseShrink),
                    shape = shape,
                    manualFontSizeSp = matchedTypeset ?: existing.fontSizeSp.takeIf { it > 0f },
                    font = settings.overlayFont,
                    minFontSizeSp = settings.overlayMinFontSize * pageScale,
                    maxFontSizeSp = autoMaxSp(settings, bubble, pageWidth, pageScale),
                    applyEllipseShrink = applyEllipseShrink,
                    customFontPath = settings.customFontPath,
                    pageScale = pageScale,
                ),
            )
        } else {
            null
        }
        val (textColor, strokeColor) = textStyleOf(bitmap)
        return GeneratedPatch(
            patch = existing,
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
            fallbackLike = CropBitmaps.fallbackLike(bubble),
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

    private fun inferShape(bubble: DetectedBubble): BubbleShapeKind = when {
        CropBitmaps.onnxBubble(bubble) -> {
            // Üstü/altı kesik (sayfa kenarına değen) ve bölge kanıtı olmayan
            // ONNX kutuda elips maske dejenere olup mask=0 üretebiliyordu;
            // bu durumda dikdörtgen maske yolu (glif bileşenleri) kullanılır.
            // InpaintPixelCore (clean=v24) dokunulmaz; seçim yalnız buradadır.
            val touchesPageEdge = bubble.touchesTop || bubble.touchesBottom
            if (bubble.hasBubbleRegion || !touchesPageEdge) {
                BubbleShapeKind.OVAL_BUBBLE
            } else {
                BubbleShapeKind.RECTANGLE
            }
        }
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

    /** Maske bitmap'inde hiç silinecek piksel var mı? (mask=0 tanısı için.) */
    private fun hasAnyMaskPixel(maskBitmap: Bitmap): Boolean {
        val width = maskBitmap.width
        val height = maskBitmap.height
        if (width <= 0 || height <= 0) return false
        val pixels = IntArray(width * height)
        maskBitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.any { pixel -> ((pixel ushr 24) and 0xFF) != 0 }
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
        siblingBoxes: List<com.example.panelceviri.domain.analysis.BubbleBox> = emptyList(),
        fixedFontSizePx: Float? = null,
    ): GeneratedPatch? = generateInternal(
        bubble = bubble,
        settings = settings,
        textOverride = partText,
        persistBubblePatch = false,
        stitchGroupId = groupId,
        typesetWidthOverride = typesetWidthOverride,
        siblingBoxes = siblingBoxes,
        fixedFontSizePx = fixedFontSizePx,
    )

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
                    part,
                    settings,
                    text,
                    groupId,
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
