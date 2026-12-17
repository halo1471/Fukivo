package com.example.panelceviri.domain.render

import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble

/**
 * Kutunun temizleme/yerleştirme hattına girip girmeyeceğini belirler (saf).
 *
 * SFX koruması (Değişmez Kural): SFX çevirisi kapalıyken SFX kutuları hiç girmez;
 * "SFX'i sil ve yerine yaz (deneysel)" kapalıyken de SFX için inpaint yapılmaz.
 */
object RenderEligibility {

    /** Gösterilecek metin: manuel düzeltme > çeviri > OCR. */
    fun displayText(bubble: DetectedBubble): String? =
        bubble.translateOverride ?: bubble.translatedText ?: bubble.ocrText

    fun isEligible(
        bubble: DetectedBubble,
        translateSfx: Boolean,
        replaceSfx: Boolean,
        translateFreeText: Boolean = false,
    ): Boolean = ineligibilityReason(bubble, translateSfx, replaceSfx, translateFreeText) == null

    /**
     * [isEligible] ile aynı kararın ret nedeni (teşhis için; davranışı değiştirmez).
     * null = uygun.
     */
    fun ineligibilityReason(
        bubble: DetectedBubble,
        translateSfx: Boolean,
        replaceSfx: Boolean,
        translateFreeText: Boolean = false,
    ): String? {
        if (bubble.isIgnored) return "ignored"
        if (bubble.effectiveType == BubbleType.SFX && !(translateSfx && replaceSfx)) {
            return "sfx_disabled"
        }
        // Baloncuk dışı serbest yazı: varsayılan kapalı.
        if (bubble.effectiveType == BubbleType.FREE_TEXT && !translateFreeText) {
            return "free_text_disabled"
        }
        return null
    }

    /** Metin içermeyen kutu da temizlenebilir; yerleştirme metni yoksa yalnızca temizleme yapılır. */
    fun hasDisplayText(bubble: DetectedBubble): Boolean =
        !displayText(bubble).isNullOrBlank()
}
