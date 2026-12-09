package com.example.panelceviri.di

import android.content.Context
import android.webkit.CookieManager
import androidx.room.Room
import com.example.panelceviri.data.download.ChapterDownloadManager
import com.example.panelceviri.data.download.ImageFetcher
import com.example.panelceviri.data.files.ChapterSaver
import com.example.panelceviri.data.files.ChapterStaging
import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.FolderDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.ReadingProgressDao
import com.example.panelceviri.data.local.StreamProgressDao
import com.example.panelceviri.data.reader.RoomReadingProgressStore
import com.example.panelceviri.data.reader.RoomStreamProgressStore
import com.example.panelceviri.data.repository.LibraryRepositoryImpl
import com.example.panelceviri.data.repository.ReaderRepositoryImpl
import com.example.panelceviri.data.settings.DataStoreReaderSettingsStore
import com.example.panelceviri.data.settings.readerSettingsDataStore
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.reader.ReadingProgressStore
import com.example.panelceviri.domain.reader.StreamProgressStore
import com.example.panelceviri.domain.repository.LibraryRepository
import com.example.panelceviri.domain.repository.ReaderRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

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
        ).addMigrations(
            PanelCeviriDatabase.MIGRATION_1_2,
            PanelCeviriDatabase.MIGRATION_2_3,
            PanelCeviriDatabase.MIGRATION_3_4,
            PanelCeviriDatabase.MIGRATION_4_5,
        ).build()

    @Provides
    fun provideFolderDao(database: PanelCeviriDatabase): FolderDao = database.folderDao()

    @Provides
    fun provideChapterDao(database: PanelCeviriDatabase): ChapterDao = database.chapterDao()

    @Provides
    fun providePageDao(database: PanelCeviriDatabase): PageDao = database.pageDao()

    @Provides
    fun provideReadingProgressDao(database: PanelCeviriDatabase): ReadingProgressDao =
        database.readingProgressDao()

    @Provides
    @Singleton
    fun provideReadingProgressStore(dao: ReadingProgressDao): ReadingProgressStore =
        RoomReadingProgressStore(dao)

    @Provides
    fun provideStreamProgressDao(database: PanelCeviriDatabase): StreamProgressDao =
        database.streamProgressDao()

    @Provides
    @Singleton
    fun provideStreamProgressStore(dao: StreamProgressDao): StreamProgressStore =
        RoomStreamProgressStore(dao)

    @Provides
    @Singleton
    fun provideStreamPageCache(@ApplicationContext context: Context): StreamPageCache =
        StreamPageCache(File(context.cacheDir, StreamPageCache.ROOT_DIRECTORY_NAME))

    @Provides
    @Singleton
    fun provideReaderSettingsStore(@ApplicationContext context: Context): ReaderSettingsStore =
        DataStoreReaderSettingsStore(context.readerSettingsDataStore)

    @Provides
    @Singleton
    fun provideReaderRepository(
        chapterDao: ChapterDao,
        pageDao: PageDao,
    ): ReaderRepository = ReaderRepositoryImpl(
        chapterDao = chapterDao,
        pageDao = pageDao,
    )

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
        pageDao: PageDao,
    ): LibraryRepository = LibraryRepositoryImpl(
        folderDao = folderDao,
        chapterDao = chapterDao,
        fileStore = fileStore,
        pageDao = pageDao,
    )

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideImageFetcher(client: OkHttpClient): ImageFetcher = ImageFetcher(
        client = client,
        cookieProvider = { url -> CookieManager.getInstance().getCookie(url) },
    )

    @Provides
    @Singleton
    fun provideChapterStaging(fileStore: LibraryFileStore): ChapterStaging =
        ChapterStaging(File(fileStore.rootDirectory, ".tmp"))

    @Provides
    @Singleton
    fun provideChapterSaver(
        chapterDao: ChapterDao,
        pageDao: PageDao,
        fileStore: LibraryFileStore,
        staging: ChapterStaging,
    ): ChapterSaver = ChapterSaver(
        chapterDao = chapterDao,
        pageDao = pageDao,
        fileStore = fileStore,
        staging = staging,
    )

    @Provides
    @Singleton
    fun provideChapterDownloadManager(
        repository: LibraryRepository,
        fetcher: ImageFetcher,
        staging: ChapterStaging,
        saver: ChapterSaver,
    ): ChapterDownloadManager = ChapterDownloadManager(
        repository = repository,
        fetcher = fetcher,
        staging = staging,
        saver = saver,
    )
}
