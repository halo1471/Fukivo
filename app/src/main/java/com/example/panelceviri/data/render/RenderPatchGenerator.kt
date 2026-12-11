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
        )
        val file = cacheManager.putBitmap(hash, inpainted.patchBitmap)
        val patch = RenderPatch(
            patchKey = RenderPatch.bubbleKey(bubble.id),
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
        patchDao.upsert(RenderPatchEntity.fromDomain(patch))
        return GeneratedPatch(
            patch = patch,
            patchBitmap = inpainted.patchBitmap,
            maskBitmap = inpainted.maskBitmap,
            typeset = typeset,
            cropRect = inpainted.cropRect,
        )
    }

    suspend fun generateForStitchPart(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        combinedText: String,
        groupId: String,
    ): GeneratedPatch? {
        val generated = generate(bubble, settings, textOverride = combinedText) ?: return null
        val stitchPatch = generated.patch.copy(
            patchKey = RenderPatch.stitchKey(groupId, bubble.pageIndex),
        )
        patchDao.upsert(RenderPatchEntity.fromDomain(stitchPatch))
        return generated.copy(patch = stitchPatch)
    }

    suspend fun decodePatchBitmap(filePath: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(filePath) }.getOrNull()
    }

    suspend fun patchesForPage(pagePath: String): List<RenderPatch> =
        patchDao.getByPage(pagePath).map { it.toDomain() }
}
