package com.example.panelceviri.data.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.panelceviri.data.local.RenderPatchDao
import com.example.panelceviri.data.local.entity.RenderPatchEntity
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.render.CleanMethod
import com.example.panelceviri.domain.render.RenderEligibility
import com.example.panelceviri.domain.render.RenderPatch
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.ml.render.Inpainter
import com.example.panelceviri.ml.typeset.TypesetInput
import com.example.panelceviri.ml.typeset.TypesetResult
import com.example.panelceviri.ml.typeset.Typesetter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Üretilmiş yama + önizleme bitmap'leri (bitmap'lerin sahibi çağırandır). */
data class GeneratedPatch(
    val patch: RenderPatch,
    val patchBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val typeset: TypesetResult?,
    val cropRect: com.example.panelceviri.domain.analysis.BubbleBox,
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
    )

    private suspend fun generateInternal(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        textOverride: String?,
        persistBubblePatch: Boolean,
        stitchGroupId: String?,
    ): GeneratedPatch? {
        if (!RenderEligibility.isEligible(bubble, settings.translateSfx, settings.replaceSfx)) {
            return null
        }
        val forced = bubble.manualCleanMethod ?: CleanMethod.AUTO
        val inpainted = inpainter.inpaint(bubble.pagePath, bubble, forced) ?: return null
        val text = textOverride ?: RenderEligibility.displayText(bubble)
        val typeset = if (!text.isNullOrBlank()) {
            typesetter.layout(
                TypesetInput(
                    text = text,
                    box = inpainted.targetRect,
                    shape = inpainted.shape,
                    manualFontSizeSp = bubble.manualFontSizeSp,
                    font = settings.overlayFont,
                    minFontSizeSp = settings.overlayMinFontSize,
                    maxFontSizeSp = settings.overlayMaxFontSize,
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
        )
        val file = cacheManager.putBitmap(hash, inpainted.patchBitmap)
        val patchKey = if (stitchGroupId != null) {
            RenderPatch.stitchKey(stitchGroupId, bubble.pageIndex)
        } else {
            RenderPatch.bubbleKey(bubble.id)
        }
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
        return GeneratedPatch(
            patch = patch,
            patchBitmap = inpainted.patchBitmap,
            maskBitmap = inpainted.maskBitmap,
            typeset = typeset,
            cropRect = inpainted.cropRect,
        )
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
    ): GeneratedPatch? = generateInternal(
        bubble = bubble,
        settings = settings,
        textOverride = partText,
        persistBubblePatch = false,
        stitchGroupId = groupId,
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
        if (common == null || sizes.all { it == common }) return firstPass

        return usable.mapNotNull { (part, text) ->
            runCatching {
                generateForStitchPart(part.copy(manualFontSizeSp = common), settings, text, groupId)
            }.getOrNull()
        }
    }

    suspend fun decodePatchBitmap(filePath: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(filePath) }.getOrNull()
    }

    suspend fun patchesForPage(pagePath: String): List<RenderPatch> =
        patchDao.getByPage(pagePath).map { it.toDomain() }
}
