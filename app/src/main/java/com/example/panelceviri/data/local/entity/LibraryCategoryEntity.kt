package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Kullanici kategorisi. `"Varsayılan"` her zaman vardir ve silinemez. */
@Entity(
    tableName = "library_categories",
    indices = [Index(value = ["name"], unique = true)],
)
data class LibraryCategoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    val isDefault: Boolean = false,
)
