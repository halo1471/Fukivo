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
    /**
     * Kutu içi zemin parlaklığı ve varyansı (kırpımdan). Düz açık interior
     * gerçek konuşma baloncuğudur; koyu/dokulu interior çizim üstü efekt yazısıdır.
     */
    val interiorLuminance: Float? = null,
    val interiorVariance: Float? = null,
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

    /** Düz açık baloncuk zemini: parlak ve homojen. */
    const val FLAT_LIGHT_LUMINANCE = 190f
    const val FLAT_LIGHT_MAX_VARIANCE = 28f

    /** Çizim zemini sayılan interior için en küçük varyans (dokulu). */
    const val DRAWING_MIN_VARIANCE = 40f

    /** Efekt yazısı sayılan kısa metnin en büyük uzunluğu. */
    const val SHORT_EFFECT_MAX_LENGTH = 6

    private val DISQUALIFYING_PUNCTUATION = setOf('.', ',', ';', ':', '?')

    /** Düz açık interior gerçek baloncuk zeminidir. */
    fun isFlatLightInterior(luminance: Float, variance: Float): Boolean =
        luminance >= FLAT_LIGHT_LUMINANCE && variance <= FLAT_LIGHT_MAX_VARIANCE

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
        if (isDisqualifiedFromSfx(evidence.text)) return false
        val interiorFlatLight = evidence.interiorLuminance?.let { luminance ->
            isFlatLightInterior(luminance, evidence.interiorVariance ?: 0f)
        }
        // Bölge kanıtı yalnız düz açık zemin (gerçek baloncuk) ise SFX'i iptal
        // eder; koyu/dokulu çizim üzerindeki kısa efekt yazısı SFX kalır.
        // Interior bilinmiyorsa eski davranış korunur.
        if ((evidence.enclosedByBubble || evidence.bubbleRegionPresent) &&
            interiorFlatLight != false
        ) {
            return false
        }
        if (wouldBeSfx(
                text = evidence.text,
                maxLineAngleDeg = evidence.maxLineAngleDeg,
                maxLineHeightPx = evidence.maxLineHeightPx,
                pageWidth = evidence.pageWidth,
            )
        ) {
            return true
        }
        return isShortDrawingEffect(evidence, interiorFlatLight)
    }

    /**
     * Kısa, büyük harfli tek kelime efekt yazısı: interior düz açık değil ve
     * dokulu (çizim/nesne üstü). Örn. bardak üstü "TAP".
     */
    private fun isShortDrawingEffect(evidence: SfxEvidence, interiorFlatLight: Boolean?): Boolean {
        if (interiorFlatLight != false) return false
        val variance = evidence.interiorVariance ?: 0f
        if (variance < DRAWING_MIN_VARIANCE) return false
        val text = evidence.text?.trim().orEmpty()
        if (text.isEmpty() || text.length > SHORT_EFFECT_MAX_LENGTH) return false
        if (text.split(Regex("\\s+")).size != 1) return false
        if (text.any { it in DISQUALIFYING_PUNCTUATION }) return false
        return text.all { !it.isLetter() || it.isUpperCase() }
    }

    /** SFX ise SFX, değilse mevcut türü döner. */
    fun classify(current: BubbleType, evidence: SfxEvidence): BubbleType =
        if (isSfx(evidence)) BubbleType.SFX else current
}
