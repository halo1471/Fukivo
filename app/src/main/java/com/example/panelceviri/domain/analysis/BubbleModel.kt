package com.example.panelceviri.domain.analysis

import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

/** OCR kaynak dili. AUTO, Latin baskınken düşük güvenli CJK'ya kaymaz. */
enum class SourceLang { KOREAN, JAPANESE, CHINESE, LATIN, AUTO }

/** Baloncuk türü. */
enum class BubbleType {
    BUBBLE, FREE_TEXT, SFX;

    companion object {
        fun fromStorage(value: String?): BubbleType = entries.firstOrNull { it.name == value } ?: BUBBLE
    }
}

/** Kutunun nasıl üretildiği. */
enum class DetectionSource {
    ONNX,
    /** ONNX sınıf-1 (text_bubble): sıkı metin kutusu; çerçeve değil. */
    ONNX_TEXT,
    MLKIT_RESCUE,
    MANUAL,
    STITCH,
    FALLBACK;

    companion object {
        fun fromStorage(value: String?): DetectionSource =
            entries.firstOrNull { it.name == value } ?: FALLBACK
    }
}

/** Sayfa içi piksel koordinatlarında dikdörtgen kutu. */
data class BubbleBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    init {
        require(right >= left && bottom >= top) { "Geçersiz kutu: $this" }
    }

    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Long get() = width.toLong() * height.toLong()
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun intersectionWith(other: BubbleBox): BubbleBox? {
        val l = max(left, other.left)
        val t = max(top, other.top)
        val r = min(right, other.right)
        val b = min(bottom, other.bottom)
        return if (r > l && b > t) BubbleBox(l, t, r, b) else null
    }

    fun intersectionAreaWith(other: BubbleBox): Long =
        intersectionWith(other)?.area ?: 0L

    /** Kesişimin daha küçük kutuya oranı (iç içe/kapsama ölçümü). */
    fun intersectionOverSmallerArea(other: BubbleBox): Float {
        val minArea = min(area, other.area)
        if (minArea <= 0L) return 0f
        return intersectionAreaWith(other).toFloat() / minArea.toFloat()
    }

    /** Bu kutunun ne kadarının [other] ile kaplandığı (0..1). */
    fun coverageBy(other: BubbleBox): Float =
        if (area <= 0L) 0f else intersectionAreaWith(other).toFloat() / area.toFloat()

    fun iouWith(other: BubbleBox): Float {
        val union = area + other.area - intersectionAreaWith(other)
        if (union <= 0L) return 0f
        return intersectionAreaWith(other).toFloat() / union.toFloat()
    }

    fun unionWith(other: BubbleBox): BubbleBox = BubbleBox(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom),
    )

    fun clampTo(pageWidth: Int, pageHeight: Int): BubbleBox = BubbleBox(
        left = left.coerceIn(0, pageWidth),
        top = top.coerceIn(0, pageHeight),
        right = right.coerceIn(0, pageWidth),
        bottom = bottom.coerceIn(0, pageHeight),
    )

    fun expanded(horizontalPx: Int, verticalPx: Int): BubbleBox = BubbleBox(
        left = left - horizontalPx,
        top = top - verticalPx,
        right = right + horizontalPx,
        bottom = bottom + verticalPx,
    )

    /** Yatay kesişim genişliği. */
    fun horizontalOverlapWith(other: BubbleBox): Int =
        min(right, other.right) - max(left, other.left)

    companion object {
        fun of(left: Int, top: Int, right: Int, bottom: Int): BubbleBox = BubbleBox(
            left = min(left, right),
            top = min(top, bottom),
            right = max(left, right),
            bottom = max(top, bottom),
        )
    }
}

/** Tespit edilmiş tek baloncuk (sayfa koordinatında). [bubbleRegionPoints] yalnız çalışma anında tutulur. */
data class DetectedBubble(
    val id: String,
    val chapterId: Long?,
    val pagePath: String,
    val pageIndex: Int,
    val box: BubbleBox,
    val type: BubbleType,
    val manualType: BubbleType? = null,
    val detectionSource: DetectionSource,
    val score: Float = 0f,
    val ocrText: String? = null,
    val ocrRawText: String? = null,
    val ocrConfidence: Float? = null,
    val lowConfidence: Boolean = false,
    val readingOrder: Int = 0,
    val touchesTop: Boolean = false,
    val touchesBottom: Boolean = false,
    val touchesInternalEdge: Boolean = false,
    val hasBubbleRegion: Boolean = false,
    val isIgnored: Boolean = false,
    val isManual: Boolean = false,
    val translateOverride: String? = null,
    val translatedText: String? = null,
    val isTranslationManual: Boolean = false,
    /** Düzenleyici manuel punto zorlaması (sp); null = otomatik. */
    val manualFontSizeSp: Float? = null,
    /** Düzenleyici temizleme yöntemi zorlaması (AUTO/SOLID/TELEA); null = AUTO. */
    val manualCleanMethod: com.example.panelceviri.domain.render.CleanMethod? = null,
    val bubbleRegionPoints: List<Pair<Int, Int>>? = null,
    /** Çalışma anı açısı/satır yüksekliği (kalıcı değil; DB dönüşünde 0). */
    val maxLineAngleDeg: Float = 0f,
    val maxLineHeightPx: Int = 0,
) {
    val effectiveType: BubbleType get() = manualType ?: type

    fun withBox(newBox: BubbleBox): DetectedBubble = copy(box = newBox)
}

/** Birleştirilmiş (stitched) baloncuğun tek parçası. */
data class StitchPart(
    val bubbleId: String,
    val pageIndex: Int,
    val pagePath: String,
    val box: BubbleBox,
)

/** İki ardışık sayfa arasında birleştirilmiş baloncuk grubu. */
data class StitchedBubble(
    val groupId: String,
    val chapterId: Long?,
    val parts: List<StitchPart>,
    val combinedOcrText: String? = null,
    val ocrRawText: String? = null,
    val isApproved: Boolean = false,
    val isManual: Boolean = false,
    /** Birleşik grubun tek çevirisi (paylaşılan metin); parçalara bölünerek çizilir. */
    val translatedText: String? = null,
    /** Elle düzenlenmiş çeviri; otomatik çeviri tarafından asla ezilmez. */
    val isTranslationManual: Boolean = false,
)

/** Sayfa onay durumu (APPROVED akışı). */
data class PageReviewStatus(
    val pagePath: String,
    val chapterId: Long?,
    val isApproved: Boolean,
    val updatedAt: Long,
)

/** Analiz ilerlemesi. [stage] kullanıcıya gösterilen aşama adıdır. */
data class AnalysisProgress(
    val chapterId: Long,
    val stage: String,
    val percent: Int,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
)

/** Tek sayfa analiz sonucu (okuyucu debug katmanı için). */
data class PageAnalysisResult(
    val chapterId: Long?,
    val pagePath: String,
    val pageIndex: Int,
    val detectorName: String,
    val durationMs: Long,
    val bubbles: List<DetectedBubble>,
    val sliceCount: Int = 1,
    /** Çalışma anı tanı özeti (ADB'siz cihazda hata/sayı görünürlüğü için; kalıcı değil). */
    val diagnosticSummary: String = "",
)

/** Kararlı benzersiz baloncuk kimliği: sayfa yolu + yaklaşık kutu konumu. */
object BubbleId {
    fun stableId(pagePath: String, box: BubbleBox): String {
        val raw = "$pagePath|${box.left / 8}|${box.top / 8}|${box.right / 8}|${box.bottom / 8}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.substring(0, 24)
    }
}
