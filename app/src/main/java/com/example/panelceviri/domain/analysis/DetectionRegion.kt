package com.example.panelceviri.domain.analysis

/** Baloncuk dedektörünün sınıf çıktısı (Ascon: 0 bubble, 1 text_bubble, 2 text_free). */
enum class DetectionRegionKind {
    BUBBLE,
    TEXT_BUBBLE,
    TEXT_FREE,
}

/** Sınıflandırılmış dedektör kutusu; saf Kotlin çözücüler ve uzlaştırıcı kullanır. */
data class DetectionRegion(
    val box: BubbleBox,
    val kind: DetectionRegionKind,
    val score: Float,
    /**
     * Sıkı `text_bubble` kutusu bir `bubble` içinde doğrulandı (kapalı baloncuk
     * bilgisi korunur; temizlik/OCR sıkı kutuyla yapılır, dış siyah çerçeveye
     * taşılmaz).
     */
    val enclosedByBubble: Boolean = false,
)
