package com.example.panelceviri.data.archive

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.StitchPart
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.render.CleanMethod
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ArchiveBoxDto(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun toDomain(): BubbleBox = BubbleBox.of(left, top, right, bottom)

    companion object {
        fun from(box: BubbleBox): ArchiveBoxDto = ArchiveBoxDto(
            left = box.left,
            top = box.top,
            right = box.right,
            bottom = box.bottom,
        )
    }
}

@Serializable
data class ArchivePageMetaDto(
    val file: String,
    val index: Int,
    val width: Int = 0,
    val height: Int = 0,
    val sha256: String = "",
)

@Serializable
data class ArchiveChapterMetaDto(
    val title: String,
    val status: String,
    val pageCount: Int = 0,
)

@Serializable
data class ArchiveMetaDto(
    val schemaVersion: Int = 1,
    val format: String = "panelceviri-ptz",
    val chapter: ArchiveChapterMetaDto,
    val pages: List<ArchivePageMetaDto> = emptyList(),
)

@Serializable
data class ArchiveBubbleDto(
    val id: String,
    val page: String,
    val pageIndex: Int,
    val box: ArchiveBoxDto,
    val type: String = BubbleType.BUBBLE.name,
    val manualType: String? = null,
    val detectionSource: String = DetectionSource.FALLBACK.name,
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
    val manualFontSizeSp: Float? = null,
    val manualCleanMethod: String? = null,
)

@Serializable
data class ArchiveStitchPartDto(
    val bubbleId: String,
    val page: String,
    val pageIndex: Int,
    val box: ArchiveBoxDto,
)

@Serializable
data class ArchiveStitchDto(
    val groupId: String,
    val parts: List<ArchiveStitchPartDto> = emptyList(),
    val combinedOcrText: String? = null,
    val ocrRawText: String? = null,
    val isApproved: Boolean = false,
    val isManual: Boolean = false,
    val translatedText: String? = null,
    val isTranslationManual: Boolean = false,
)

@Serializable
data class ArchiveTranslationsDto(
    val schemaVersion: Int = 1,
    @SerialName("detected_bubbles")
    val bubbles: List<ArchiveBubbleDto> = emptyList(),
    @SerialName("stitched_bubbles")
    val stitches: List<ArchiveStitchDto> = emptyList(),
    val approvedPages: List<String> = emptyList(),
)

/** `stitched_bubbles.partsJson` ile uyumlu kalıcı parça biçimi. */
@Serializable
data class ArchiveStitchPartEntityDto(
    val bubbleId: String,
    val pageIndex: Int,
    val pagePath: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

object ArchiveJsonCodec {

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encodeMeta(meta: ArchiveMetaDto): ByteArray =
        json.encodeToString(meta).toByteArray(Charsets.UTF_8)

    fun encodeTranslations(translations: ArchiveTranslationsDto): ByteArray =
        json.encodeToString(translations).toByteArray(Charsets.UTF_8)

    fun decodeMeta(bytes: ByteArray): ArchiveMetaDto = try {
        json.decodeFromString<ArchiveMetaDto>(bytes.toString(Charsets.UTF_8))
    } catch (throwable: Throwable) {
        throw ArchiveFormatException("meta.json okunamadı: ${throwable.message}")
    }

    fun decodeTranslations(bytes: ByteArray): ArchiveTranslationsDto = try {
        json.decodeFromString<ArchiveTranslationsDto>(bytes.toString(Charsets.UTF_8))
    } catch (throwable: Throwable) {
        throw ArchiveFormatException("translations.json okunamadı: ${throwable.message}")
    }

    fun encodeStitchParts(parts: List<ArchiveStitchPartEntityDto>): String =
        json.encodeToString(parts)

    fun decodeStitchParts(raw: String?): List<ArchiveStitchPartEntityDto> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ArchiveStitchPartEntityDto>>(raw) }
            .getOrDefault(emptyList())
    }

    fun bubbleToDto(bubble: DetectedBubble, pageFile: String): ArchiveBubbleDto = ArchiveBubbleDto(
        id = bubble.id,
        page = pageFile,
        pageIndex = bubble.pageIndex,
        box = ArchiveBoxDto.from(bubble.box),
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

    fun dtoToBubble(dto: ArchiveBubbleDto, pagePath: String): DetectedBubble = DetectedBubble(
        id = dto.id,
        chapterId = null,
        pagePath = pagePath,
        pageIndex = dto.pageIndex,
        box = dto.box.toDomain(),
        type = BubbleType.fromStorage(dto.type),
        manualType = dto.manualType?.let { BubbleType.fromStorage(it) },
        detectionSource = DetectionSource.fromStorage(dto.detectionSource),
        score = dto.score,
        ocrText = dto.ocrText,
        ocrRawText = dto.ocrRawText,
        ocrConfidence = dto.ocrConfidence,
        lowConfidence = dto.lowConfidence,
        readingOrder = dto.readingOrder,
        touchesTop = dto.touchesTop,
        touchesBottom = dto.touchesBottom,
        touchesInternalEdge = dto.touchesInternalEdge,
        hasBubbleRegion = dto.hasBubbleRegion,
        isIgnored = dto.isIgnored,
        isManual = dto.isManual,
        translateOverride = dto.translateOverride,
        translatedText = dto.translatedText,
        isTranslationManual = dto.isTranslationManual,
        manualFontSizeSp = dto.manualFontSizeSp,
        manualCleanMethod = dto.manualCleanMethod?.let { CleanMethod.fromStorage(it) },
    )

    fun stitchToDto(stitch: StitchedBubble, pageFiles: Map<String, String>): ArchiveStitchDto =
        ArchiveStitchDto(
            groupId = stitch.groupId,
            parts = stitch.parts.mapNotNull { part ->
                val pageFile = pageFiles[part.pagePath] ?: return@mapNotNull null
                ArchiveStitchPartDto(
                    bubbleId = part.bubbleId,
                    page = pageFile,
                    pageIndex = part.pageIndex,
                    box = ArchiveBoxDto.from(part.box),
                )
            },
            combinedOcrText = stitch.combinedOcrText,
            ocrRawText = stitch.ocrRawText,
            isApproved = stitch.isApproved,
            isManual = stitch.isManual,
            translatedText = stitch.translatedText,
            isTranslationManual = stitch.isTranslationManual,
        )

    fun dtoToStitch(
        dto: ArchiveStitchDto,
        pagePaths: Map<String, String>,
        bubbleIds: Map<String, String>,
    ): StitchedBubble? {
        val parts = dto.parts.mapNotNull { part ->
            val pagePath = pagePaths[part.page] ?: return@mapNotNull null
            val bubbleId = bubbleIds[part.bubbleId] ?: part.bubbleId
            StitchPart(
                bubbleId = bubbleId,
                pageIndex = part.pageIndex,
                pagePath = pagePath,
                box = part.box.toDomain(),
            )
        }
        if (parts.isEmpty()) return null
        return StitchedBubble(
            groupId = dto.groupId,
            chapterId = null,
            parts = parts,
            combinedOcrText = dto.combinedOcrText,
            ocrRawText = dto.ocrRawText,
            isApproved = dto.isApproved,
            isManual = dto.isManual,
            translatedText = dto.translatedText,
            isTranslationManual = dto.isTranslationManual,
        )
    }
}
