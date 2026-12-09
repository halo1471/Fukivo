package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** Seri-kategori iliskisi. Kategori silinince yalnizca bu satir silinir. */
@Entity(
    tableName = "library_manga_categories",
    primaryKeys = ["mangaId", "categoryId"],
    foreignKeys = [
        ForeignKey(
            entity = LibraryMangaEntity::class,
            parentColumns = ["id"],
            childColumns = ["mangaId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = LibraryCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("mangaId"), Index("categoryId")],
)
data class LibraryMangaCategoryEntity(
    val mangaId: Long,
    val categoryId: Long,
)
