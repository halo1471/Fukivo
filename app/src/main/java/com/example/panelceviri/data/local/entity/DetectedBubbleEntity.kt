package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.CleanMethod

/**
 * Tespit edilmiş tek baloncuk. Kaynak sayfa görseli asla değiştirilmez;
 * bu tablo ve çeviri alanları tamamen ayrı katman verisidir.
 */
@Entity(
    tableName = "detected_bubbles",
    foreignKeys = [
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("chapterId"),
        Index(value = ["pagePath", "readingOrder"]),
    ],
)
data class DetectedBubbleEntity(
    @PrimaryKey
    val id: String,
    val chapterId: Long?,
    val pagePath: String,
    val pageIndex: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val type: String,
    val manualType: String?,
    val detectionSource: String,
    val score: Float,
    val ocrText: String?,
    val ocrRawText: String?,
    val ocrConfidence: Float?,
    val lowConfidence: Boolean,
    val readingOrder: Int,
    val touchesTop: Boolean,
    val touchesBottom: Boolean,
    val touchesInternalEdge: Boolean,
    val hasBubbleRegion: Boolean,
    val isIgnored: Boolean,
    val isManual: Boolean,
    val translateOverride: String?,
    val translatedText: String?,
    val isTranslationManual: Boolean,
    /** v9: düzenleyici manuel punto zorlaması (sp), null = otomatik. */
    val manualFontSizeSp: Float? = null,
    /** v9: düzenleyici temizleme yöntemi zorlaması (AUTO/SOLID/TELEA). */
    val manualCleanMethod: String? = null,
) {
    fun toDomain(): DetectedBubble = DetectedBubble(
        id = id,
        chapterId = chapterId,
        pagePath = pagePath,
        pageIndex = pageIndex,
        box = BubbleBox(left, top, right, bottom),
        type = BubbleType.fromStorage(type),
        manualType = manualType?.let { BubbleType.fromStorage(it) },
        detectionSource = DetectionSource.fromStorage(detectionSource),
        score = score,
        ocrText = ocrText,
        ocrRawText = ocrRawText,
        ocrConfidence = ocrConfidence,
        lowConfidence = lowConfidence,
        readingOrder = readingOrder,
        touchesTop = touchesTop,
        touchesBottom = touchesBottom,
        touchesInternalEdge = touchesInternalEdge,
        hasBubbleRegion = hasBubbleRegion,
        isIgnored = isIgnored,
        isManual = isManual,
        translateOverride = translateOverride,
        translatedText = translatedText,
        isTranslationManual = isTranslationManual,
        manualFontSizeSp = manualFontSizeSp,
        manualCleanMethod = manualCleanMethod?.let { CleanMethod.fromStorage(it) },
    )

    companion object {
        fun fromDomain(bubble: DetectedBubble): DetectedBubbleEntity = DetectedBubbleEntity(
            id = bubble.id,
            chapterId = bubble.chapterId,
            pagePath = bubble.pagePath,
            pageIndex = bubble.pageIndex,
            left = bubble.box.left,
            top = bubble.box.top,
            right = bubble.box.right,
            bottom = bubble.box.bottom,
            type = bubble.type.name,
            manualType = bubble.manualType?.name,
            detectionSource = bubble.detectionSource.name,
            score = bubble.score,
            ocrText = bubble.ocrText,
            ocrRawText = bubble.ocrRawText,
            ocrConfidence = bubble.ocrConfidence,
            lowConfidence = bubble.lowConfidence,
            readingOrder = bubble.readingOrder,
            touchesTop = bubble.touchesTop,
            touchesBottom = bubble.touchesBottom,
            touchesInternalEdge = bubble.touchesInternalEdge,
            hasBubbleRegion = bubble.hasBubbleRegion,
            isIgnored = bubble.isIgnored,
            isManual = bubble.isManual,
            translateOverride = bubble.translateOverride,
            translatedText = bubble.translatedText,
            isTranslationManual = bubble.isTranslationManual,
            manualFontSizeSp = bubble.manualFontSizeSp,
            manualCleanMethod = bubble.manualCleanMethod?.name,
        )
    }
}
