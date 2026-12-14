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
    /**
     * Görüntüden geniş pencerede doğrulanan kapalı baloncuk zemini. Kutuyu
     * kapsayan kapalı kontur bulunduysa metin konuşma baloncuğu içindedir;
     * kaynak ne olursa olsun SFX sayılmaz (varsayılan: doğrulama yok).
     */
    val enclosedByBubble: Boolean = false,
)

/**
 * SFX (ses efekti) sınıflandırıcı.
 *
 * Metin elemesini geçen ve kutusu kapalı bir baloncuk zeminiyle çevrili
 * olmayan kutularda iki ucuz tetik aranır: ML Kit satır açısı `> 6°` veya
 * dev punto (`>= 0.045 * pageWidth`). Doğrulanmış bölge (ONNX ya da geniş
 * pencere) varsa kutu diyalog kabul edilir; [isDisqualifiedFromSfx]
 * koşulları asla SFX olamaz.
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

    /** Bölge doğrulaması yapılmadan önceki saf SFX tetik kontrolü (pahalı doğrulama filtresi). */
    fun wouldBeSfx(
        text: String?,
        maxLineAngleDeg: Float,
        maxLineHeightPx: Int,
        pageWidth: Int,
    ): Boolean {
        if (isDisqualifiedFromSfx(text)) return false
        if (maxLineAngleDeg > ANGLE_THRESHOLD_DEG) return true
        return pageWidth > 0 && maxLineHeightPx >= HUGE_FONT_RATIO * pageWidth
    }

    fun isSfx(evidence: SfxEvidence): Boolean {
        if (evidence.enclosedByBubble) return false
        if (isDisqualifiedFromSfx(evidence.text)) return false
        if (evidence.bubbleRegionPresent) return false
        return wouldBeSfx(
            text = evidence.text,
            maxLineAngleDeg = evidence.maxLineAngleDeg,
            maxLineHeightPx = evidence.maxLineHeightPx,
            pageWidth = evidence.pageWidth,
        )
    }

    /** SFX ise SFX, değilse mevcut türü döner. */
    fun classify(current: BubbleType, evidence: SfxEvidence): BubbleType =
        if (isSfx(evidence)) BubbleType.SFX else current
}
