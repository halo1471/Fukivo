package com.example.panelceviri.data.local.entity

import androidx.room.Entity

@Entity(
    tableName = "stream_progress",
    primaryKeys = ["sourceId", "chapterUrl"],
)
data class StreamProgressEntity(
    val sourceId: String,
    val chapterUrl: String,
    val mangaUrl: String,
    val lastPageIndex: Int,
    val pageCount: Int,
    val completed: Boolean,
    val updatedAt: Long,
)
