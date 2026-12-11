package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectionSource

/** SFX sınıflandırma kanıtı. */
data class SfxEvidence(
    val text: String?,
    val detectionSource: DetectionSource,
    val bubbleRegionPresent: Boolean,
    val maxLineAngleDeg: Float,
    val maxLineHeightPx: Int,
    val pageWidth: Int,
)

/**
 * SFX (ses efekti) sınıflandırıcı.
 *
 * Yalnızca ONNX bölgesi doğrulanamayan (`bubbleRegion == null`) ve
 * MLKIT_RESCUE kutularında çalışır: ML Kit satır açısı `> 6°` veya dev punto
 * (`>= 0.045 * pageWidth`) SFX sayılır. [isDisqualifiedFromSfx] koşulları
 * asla SFX olamaz.
 */
object SfxClassifier {

    const val ANGLE_THRESHOLD_DEG = 6f
    const val HUGE_FONT_RATIO = 0.045f

    private val DISQUALIFYING_PUNCTUATION = setOf('.', ',', ';', ':', '?')

    fun isDisqualifiedFromSfx(text: String?): Boolean {
        val clean = text?.trim().orEmpty()
        if (clean.isEmpty()) return false
        if (clean.length > 18) return true
        if (clean.split(Regex("\\s+")).count { it.isNotBlank() } >= 3) return true
        return clean.any { it in DISQUALIFYING_PUNCTUATION }
    }

    fun isSfx(evidence: SfxEvidence): Boolean {
        if (isDisqualifiedFromSfx(evidence.text)) return false
        val eligible = !evidence.bubbleRegionPresent ||
            evidence.detectionSource == DetectionSource.MLKIT_RESCUE
        if (!eligible) return false
        if (evidence.maxLineAngleDeg > ANGLE_THRESHOLD_DEG) return true
        return evidence.pageWidth > 0 &&
            evidence.maxLineHeightPx >= HUGE_FONT_RATIO * evidence.pageWidth
    }

    /** SFX ise SFX, değilse mevcut türü döner. */
    fun classify(current: BubbleType, evidence: SfxEvidence): BubbleType =
        if (isSfx(evidence)) BubbleType.SFX else current
}
