package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Kaynakta takip edilen seri. `(sourceId, mangaUrl)` ikilisi benzersizdir;
 * `sourceId` uzanti paket adidir, `sourceRuntimeId` ise `Source.id` degeridir.
 */
@Entity(
    tableName = "library_manga",
    indices = [
        Index(value = ["sourceId", "mangaUrl"], unique = true),
        Index("sourceRuntimeId"),
        Index("lastCheckedAt"),
    ],
)
data class LibraryMangaEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val sourceId: String,
    val sourceRuntimeId: Long,
    val mangaUrl: String,
    val relativeUrl: String,
    val title: String,
    val coverUrl: String? = null,
    val author: String? = null,
    val description: String? = null,
    val status: Int = 0,
    /** JSON dizi metni; UI tarafinda cozulur. */
    val genresJson: String = "[]",
    val addedAt: Long,
    val lastUpdatedAt: Long,
    val lastCheckedAt: Long? = null,
    val updateFailCount: Int = 0,
    val sourceMissing: Boolean = false,
)
