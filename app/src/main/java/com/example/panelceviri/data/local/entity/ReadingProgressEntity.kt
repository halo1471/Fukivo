package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Bölüm başına son okunan sayfa index'i. */
@Entity(tableName = "reading_progress", primaryKeys = ["chapterId"])
data class ReadingProgressEntity(
    val chapterId: Long,
    val lastIndex: Int,
)
