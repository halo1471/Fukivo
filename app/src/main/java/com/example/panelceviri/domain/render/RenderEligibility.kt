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
    ): Boolean {
        if (bubble.isIgnored) return false
        if (bubble.effectiveType == BubbleType.SFX && !(translateSfx && replaceSfx)) {
            return false
        }
        // Baloncuk dışı serbest yazı: varsayılan kapalı. Baloncuk bölgesi
        // doğrulanmışsa (balon içi başlık vb.) yine işlenir.
        if (bubble.effectiveType == BubbleType.FREE_TEXT &&
            !bubble.hasBubbleRegion && !translateFreeText
        ) {
            return false
        }
        return true
    }

    /** Metin içermeyen kutu da temizlenebilir; yerleştirme metni yoksa yalnızca temizleme yapılır. */
    fun hasDisplayText(bubble: DetectedBubble): Boolean =
        !displayText(bubble).isNullOrBlank()
}
