package com.example.panelceviri.di

import android.content.Context
import androidx.room.Room
import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.FolderDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.repository.LibraryRepositoryImpl
import com.example.panelceviri.domain.repository.LibraryRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): PanelCeviriDatabase =
        Room.databaseBuilder(
            context,
            PanelCeviriDatabase::class.java,
            PanelCeviriDatabase.NAME,
        ).build()

    @Provides
    fun provideFolderDao(database: PanelCeviriDatabase): FolderDao = database.folderDao()

    @Provides
    fun provideChapterDao(database: PanelCeviriDatabase): ChapterDao = database.chapterDao()

    @Provides
    @Singleton
    fun provideLibraryFileStore(@ApplicationContext context: Context): LibraryFileStore =
        LibraryFileStore(File(context.filesDir, "library"))

    @Provides
    @Singleton
    fun provideLibraryRepository(
        folderDao: FolderDao,
        chapterDao: ChapterDao,
        fileStore: LibraryFileStore,
    ): LibraryRepository = LibraryRepositoryImpl(
        folderDao = folderDao,
        chapterDao = chapterDao,
        fileStore = fileStore,
    )
}
