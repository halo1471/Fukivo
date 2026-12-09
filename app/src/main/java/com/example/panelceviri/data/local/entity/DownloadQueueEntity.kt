package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Kalıcı indirme kuyruğu satırı.
 *
 * `kind`/`status` enum adları metin olarak saklanır. Hedef klasör silinirse
 * satır CASCADE ile silinir; çalışan oturum bu kayboluşu iptal olarak görür.
 */
@Entity(
    tableName = "download_queue_items",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["status", "queueOrder"]),
        Index("folderId"),
    ],
)
data class DownloadQueueEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val kind: String,
    val status: String,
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
    val failedPagesJson: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
