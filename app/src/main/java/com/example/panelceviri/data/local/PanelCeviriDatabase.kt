package com.example.panelceviri.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity

@Database(
    entities = [
        FolderEntity::class,
        ChapterEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class PanelCeviriDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao

    abstract fun chapterDao(): ChapterDao

    companion object {
        const val NAME = "panelceviri.db"
    }
}
