package com.example.panelceviri.data.translation

import com.example.panelceviri.data.render.GeneratedPatch
import com.example.panelceviri.data.render.RenderPatchGenerator
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.translation.TranslationSettings
import javax.inject.Inject
import javax.inject.Singleton

/** Üretilen yama özeti (bitmap sahibi çağıranda kalır). */
data class RenderedPatch(
    val patchKey: String,
    val pagePath: String,
    val pageIndex: Int,
    val fontSizeSp: Float,
)

/**
 * Yerel render adımı. Ağ çağrısı yapmaz; yalnızca temizleme + yerleştirme.
 * Testlerde sayaçlı sahte uygulama verilebilir.
 */
interface TranslationRenderer {
    suspend fun renderBubble(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        textOverride: String? = null,
    ): RenderedPatch?

    /**
     * Birleşik grubun tüm parçalarını ortak punto ile üretir. [texts] parça
     * başına metin; boş metinli parça için yama üretilmez.
     */
    suspend fun renderStitchParts(
        parts: List<DetectedBubble>,
        texts: List<String>,
        settings: TranslationSettings,
        groupId: String,
    ): List<RenderedPatch>

    /** Opsiyonel ön-ısıtma: LLM beklenirken inpaint'i önden çalıştırır. */
    suspend fun prewarm(bubble: DetectedBubble, settings: TranslationSettings) {}
}

@Singleton
class PatchTranslationRenderer @Inject constructor(
    private val generator: RenderPatchGenerator,
) : TranslationRenderer {

    override suspend fun renderBubble(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        textOverride: String?,
    ): RenderedPatch? {
        val generated = generator.generate(bubble, settings, textOverride) ?: return null
        return generated.toRendered()
    }

    override suspend fun renderStitchParts(
        parts: List<DetectedBubble>,
        texts: List<String>,
        settings: TranslationSettings,
        groupId: String,
    ): List<RenderedPatch> = generator
        .generateForStitchParts(parts, texts, settings, groupId)
        .map { it.toRendered() }

    override suspend fun prewarm(bubble: DetectedBubble, settings: TranslationSettings) {
        generator.prewarm(bubble, settings)
    }

    private fun GeneratedPatch.toRendered(): RenderedPatch = RenderedPatch(
        patchKey = patch.patchKey,
        pagePath = patch.pagePath,
        pageIndex = patch.pageIndex,
        fontSizeSp = typeset?.fontSizeSp ?: patch.fontSizeSp,
    )
}
