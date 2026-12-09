package com.example.panelceviri.data.download

import com.example.panelceviri.data.local.entity.DownloadQueueEntity
import com.example.panelceviri.domain.capture.CaptureImage
import com.example.panelceviri.domain.capture.CaptureImageType
import com.example.panelceviri.domain.download.DownloadQueueItem
import com.example.panelceviri.domain.download.DownloadQueueKind
import com.example.panelceviri.domain.download.DownloadQueueStatus
import com.example.panelceviri.domain.download.PageFailure
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val queueJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
internal data class CaptureImageDto(
    val url: String,
    val type: String,
    val width: Int,
    val height: Int,
    val index: Int,
    val noReferrer: Boolean = false,
    val failed: Boolean = false,
)

@Serializable
internal data class PageFailureDto(
    val index: Int,
    val reason: String,
)

internal fun encodeCaptureImages(images: List<CaptureImage>): String =
    queueJson.encodeToString(
        images.map { image ->
            CaptureImageDto(
                url = image.url,
                type = image.type.wireValue,
                width = image.width,
                height = image.height,
                index = image.index,
                noReferrer = image.noReferrer,
                failed = image.failed,
            )
        },
    )

internal fun decodeCaptureImages(raw: String?): List<CaptureImage> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        queueJson.decodeFromString<List<CaptureImageDto>>(raw).map { dto ->
            CaptureImage(
                url = dto.url,
                type = CaptureImageType.fromWire(dto.type),
                width = dto.width,
                height = dto.height,
                index = dto.index,
                noReferrer = dto.noReferrer,
                failed = dto.failed,
            )
        }
    }.getOrDefault(emptyList())
}

internal fun encodeFailures(failures: List<PageFailure>): String =
    queueJson.encodeToString(failures.map { PageFailureDto(index = it.index, reason = it.reason) })

internal fun decodeFailures(raw: String?): List<PageFailure> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        queueJson.decodeFromString<List<PageFailureDto>>(raw).map { dto ->
            PageFailure(index = dto.index, reason = dto.reason)
        }
    }.getOrDefault(emptyList())
}

internal fun DownloadQueueEntity.toDomain(
    speedBytesPerSecond: Long = 0L,
    waitingForWifi: Boolean = false,
): DownloadQueueItem = DownloadQueueItem(
    id = id,
    kind = kind.toKind(),
    status = status.toStatus(),
    queueOrder = queueOrder,
    folderId = folderId,
    chapterName = chapterName,
    pageUrl = pageUrl,
    pageTitle = pageTitle,
    userAgent = userAgent,
    sourceId = sourceId,
    sourceRuntimeId = sourceRuntimeId,
    mangaUrl = mangaUrl,
    chapterUrl = chapterUrl,
    chapterRelativeUrl = chapterRelativeUrl,
    chapterMemo = chapterMemo,
    captureImagesJson = captureImagesJson,
    downloadedPages = downloadedPages,
    totalPages = totalPages,
    failures = decodeFailures(failedPagesJson),
    errorMessage = errorMessage,
    createdAt = createdAt,
    updatedAt = updatedAt,
    speedBytesPerSecond = speedBytesPerSecond,
    waitingForWifi = waitingForWifi,
)

private fun String.toKind(): DownloadQueueKind =
    runCatching { DownloadQueueKind.valueOf(this) }.getOrDefault(DownloadQueueKind.CAPTURE)

private fun String.toStatus(): DownloadQueueStatus =
    runCatching { DownloadQueueStatus.valueOf(this) }.getOrDefault(DownloadQueueStatus.PENDING)
