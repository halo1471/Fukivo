package com.example.panelceviri.domain.download

/** Kalıcı indirme kuyruğu öğe türü. */
enum class DownloadQueueKind {
    CAPTURE,
    EXTENSION,
    STREAM_CACHED,
}

/** Kalıcı indirme kuyruğu durumu. */
enum class DownloadQueueStatus {
    PENDING,
    DOWNLOADING,
    PAUSED,
    PARTIAL,
    FAILED,
    COMPLETED,
}

/** Kuyrukta saklanan bölüm indirme öğesi. Hız ve Wi-Fi bekleme UI'da türetilir. */
data class DownloadQueueItem(
    val id: Long = 0L,
    val kind: DownloadQueueKind,
    val status: DownloadQueueStatus,
    val queueOrder: Long,
    val folderId: Long,
    val chapterName: String,
    val pageUrl: String,
    val pageTitle: String,
    val userAgent: String,
    val sourceId: String? = null,
    val sourceRuntimeId: Long? = null,
    val mangaUrl: String? = null,
    val chapterUrl: String? = null,
    val chapterRelativeUrl: String? = null,
    val chapterMemo: String? = null,
    val captureImagesJson: String? = null,
    val downloadedPages: Int = 0,
    val totalPages: Int = 0,
    val failures: List<PageFailure> = emptyList(),
    val errorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** Bellekte tutulur; kalıcı değildir. */
    val speedBytesPerSecond: Long = 0L,
    /** `Yalnızca Wi-Fi` aktif ve Wi-Fi yokken true olur; kalıcı durum PENDING kalır. */
    val waitingForWifi: Boolean = false,
) {
    val isActive: Boolean get() = status == DownloadQueueStatus.DOWNLOADING
    val progressPercent: Int
        get() = if (totalPages <= 0) {
            0
        } else {
            ((downloadedPages + failures.size) * 100 / totalPages).coerceIn(0, 100)
        }
}

/** Saf sıralama: öğeyi hedef indexe taşır, diğerlerinin sırası korunur. */
fun moveDownloadQueueItem(
    items: List<DownloadQueueItem>,
    itemId: Long,
    targetIndex: Int,
): List<DownloadQueueItem> {
    if (items.isEmpty()) return items
    val fromIndex = items.indexOfFirst { it.id == itemId }
    if (fromIndex < 0) return items
    val target = targetIndex.coerceIn(0, items.lastIndex)
    if (fromIndex == target) return items
    val mutable = items.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(target, moved)
    return mutable.toList()
}

/** Ortalama hız (bayt/sn); süre sıfıra karşı korumalı. */
fun downloadBytesPerSecond(bytesDownloaded: Long, elapsedMillis: Long): Long {
    if (bytesDownloaded <= 0L) return 0L
    val elapsed = elapsedMillis.coerceAtLeast(1L)
    return bytesDownloaded * 1_000L / elapsed
}

/** Hızı insan-okur biçime çevirir: `850 KB/s`, `1.4 MB/s`; sıfırsa `—`. */
fun formatDownloadSpeed(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0L) return "—"
    return if (bytesPerSecond >= 1024L * 1024L) {
        val value = bytesPerSecond / (1024.0 * 1024.0)
        if (value >= 10.0) "${value.toInt()} MB/s"
        else "%.1f MB/s".format(java.util.Locale.US, value)
    } else if (bytesPerSecond >= 1024L) {
        val value = bytesPerSecond / 1024.0
        if (value >= 10.0) "${value.toInt()} KB/s"
        else "%.1f KB/s".format(java.util.Locale.US, value)
    } else {
        "$bytesPerSecond B/s"
    }
}
