package com.example.panelceviri.di

import android.content.Context
import android.webkit.CookieManager
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.panelceviri.data.download.AndroidWifiAvailability
import com.example.panelceviri.data.download.ChapterDownloadManager
import com.example.panelceviri.data.download.DownloadCoordinator
import com.example.panelceviri.data.download.DownloadSourceResolver
import com.example.panelceviri.data.download.ExtensionManagerDownloadSourceResolver
import com.example.panelceviri.data.download.ImageFetcher
import com.example.panelceviri.data.download.WifiAvailability
import com.example.panelceviri.data.files.ChapterSaver
import com.example.panelceviri.data.files.ChapterStaging
import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.DetectedBubbleDao
import com.example.panelceviri.data.local.DownloadQueueDao
import com.example.panelceviri.data.local.FolderDao
import com.example.panelceviri.data.local.LibraryCategoryDao
import com.example.panelceviri.data.local.LibraryMangaDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.PageReviewDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.ReadingHistoryDao
import com.example.panelceviri.data.local.ReadingProgressDao
import com.example.panelceviri.data.local.RenderPatchDao
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.local.SourceChapterDao
import com.example.panelceviri.data.local.StreamProgressDao
import com.example.panelceviri.data.local.StitchedBubbleDao
import com.example.panelceviri.data.local.TranslationCacheDao
import com.example.panelceviri.data.reader.RoomReadingProgressStore
import com.example.panelceviri.data.reader.RoomStreamProgressStore
import com.example.panelceviri.data.repository.LibraryRepositoryImpl
import com.example.panelceviri.data.repository.ReaderRepositoryImpl
import com.example.panelceviri.data.repository.ReadingHistoryRepositoryImpl
import com.example.panelceviri.data.repository.TrackedLibraryRepositoryImpl
import com.example.panelceviri.data.settings.DataStoreReaderSettingsStore
import com.example.panelceviri.data.settings.NavigationSettingsStore
import com.example.panelceviri.data.settings.ThemePreferencesStore
import com.example.panelceviri.data.settings.navigationSettingsDataStore
import com.example.panelceviri.data.settings.themePreferencesDataStore
import com.example.panelceviri.data.settings.readerSettingsDataStore
import com.example.panelceviri.data.translation.AndroidKeystoreSecretCipher
import com.example.panelceviri.data.translation.PrivateNetworkCleartextInterceptor
import com.example.panelceviri.data.translation.SecretCipher
import com.example.panelceviri.data.translation.TranslationContextStore
import com.example.panelceviri.data.translation.TranslationGlossaryStore
import com.example.panelceviri.data.translation.TranslationProfileStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.translation.translationContextDataStore
import com.example.panelceviri.data.translation.translationGlossaryDataStore
import com.example.panelceviri.data.translation.translationProfilesDataStore
import com.example.panelceviri.data.translation.translationSettingsDataStore
import com.example.panelceviri.data.updates.RoomLibraryUpdateStore
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.reader.ReadingProgressStore
import com.example.panelceviri.domain.reader.StreamProgressStore
import com.example.panelceviri.domain.repository.LibraryRepository
import com.example.panelceviri.domain.repository.ReaderRepository
import com.example.panelceviri.domain.repository.ReadingHistoryRepository
import com.example.panelceviri.domain.repository.TrackedLibraryRepository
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
            PanelCeviriDatabase.MIGRATION_5_6,
            PanelCeviriDatabase.MIGRATION_6_7,
            PanelCeviriDatabase.MIGRATION_7_8,
            PanelCeviriDatabase.MIGRATION_8_9,
            PanelCeviriDatabase.MIGRATION_9_10,
        ).addCallback(defaultCategoryCallback).build()

    /**
     * Temiz kurulumda `"Varsayılan"` kategorisi. Migration yolu ayni kaydi
     * `MIGRATION_5_6` icinde `INSERT OR IGNORE` ile olusturur.
     */
    private val defaultCategoryCallback = object : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            db.execSQL(
                "INSERT OR IGNORE INTO `library_categories` (`name`, `sortOrder`, `isDefault`) " +
                    "VALUES ('${PanelCeviriDatabase.DEFAULT_CATEGORY_NAME}', 0, 1)",
            )
        }
    }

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
    fun provideLibraryMangaDao(database: PanelCeviriDatabase): LibraryMangaDao =
        database.libraryMangaDao()

    @Provides
    fun provideLibraryCategoryDao(database: PanelCeviriDatabase): LibraryCategoryDao =
        database.libraryCategoryDao()

    @Provides
    fun provideSourceChapterDao(database: PanelCeviriDatabase): SourceChapterDao =
        database.sourceChapterDao()

    @Provides
    fun provideReadingHistoryDao(database: PanelCeviriDatabase): ReadingHistoryDao =
        database.readingHistoryDao()

    @Provides
    fun provideDownloadQueueDao(database: PanelCeviriDatabase): DownloadQueueDao =
        database.downloadQueueDao()

    @Provides
    fun provideChapterAnalysisEngine(
        repository: com.example.panelceviri.data.analysis.ChapterAnalysisRepository,
    ): com.example.panelceviri.data.analysis.ChapterAnalysisEngine = repository

    @Provides
    fun provideDetectedBubbleDao(database: PanelCeviriDatabase): DetectedBubbleDao =
        database.detectedBubbleDao()

    @Provides
    fun provideStitchedBubbleDao(database: PanelCeviriDatabase): StitchedBubbleDao =
        database.stitchedBubbleDao()

    @Provides
    fun providePageReviewDao(database: PanelCeviriDatabase): PageReviewDao =
        database.pageReviewDao()

    @Provides
    fun provideRenderPatchDao(database: PanelCeviriDatabase): RenderPatchDao =
        database.renderPatchDao()

    @Provides
    fun provideTranslationCacheDao(database: PanelCeviriDatabase): TranslationCacheDao =
        database.translationCacheDao()

    @Provides
    @Singleton
    fun provideRenderPatchCacheManager(@ApplicationContext context: Context): RenderPatchCacheManager =
        RenderPatchCacheManager(File(context.cacheDir, RenderPatchCacheManager.DIR_NAME))

    @Provides
    @Singleton
    fun provideInpainter(impl: com.example.panelceviri.ml.render.OpenCvInpainter): com.example.panelceviri.ml.render.Inpainter = impl

    @Provides
    @Singleton
    fun provideTypesetter(impl: com.example.panelceviri.ml.typeset.AndroidTypesetter): com.example.panelceviri.ml.typeset.Typesetter = impl

    @Provides
    @Singleton
    fun provideTrackedLibraryRepository(
        database: PanelCeviriDatabase,
        mangaDao: LibraryMangaDao,
        categoryDao: LibraryCategoryDao,
        sourceChapterDao: SourceChapterDao,
        readingHistoryDao: ReadingHistoryDao,
    ): TrackedLibraryRepository = TrackedLibraryRepositoryImpl(
        database = database,
        mangaDao = mangaDao,
        categoryDao = categoryDao,
        chapterDao = sourceChapterDao,
        historyDao = readingHistoryDao,
    )

    @Provides
    @Singleton
    fun provideReadingHistoryRepository(
        dao: ReadingHistoryDao,
    ): ReadingHistoryRepository = ReadingHistoryRepositoryImpl(dao)

    @Provides
    @Singleton
    fun provideRoomLibraryUpdateStore(
        mangaDao: LibraryMangaDao,
        chapterDao: SourceChapterDao,
    ): RoomLibraryUpdateStore = RoomLibraryUpdateStore(mangaDao, chapterDao)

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
        coordinator: DownloadCoordinator,
    ): ChapterDownloadManager = ChapterDownloadManager(coordinator)

    @Provides
    @Singleton
    fun provideWifiAvailability(impl: AndroidWifiAvailability): WifiAvailability = impl

    @Provides
    @Singleton
    fun provideDownloadSourceResolver(
        impl: ExtensionManagerDownloadSourceResolver,
    ): DownloadSourceResolver = impl

    @Provides
    @Singleton
    fun provideNavigationSettingsStore(
        @ApplicationContext context: Context,
    ): NavigationSettingsStore = NavigationSettingsStore(context.navigationSettingsDataStore)

    @Provides
    @Singleton
    fun provideThemePreferencesStore(
        @ApplicationContext context: Context,
    ): ThemePreferencesStore = ThemePreferencesStore(context.themePreferencesDataStore)

    @Provides
    @Singleton
    @TranslationHttpClient
    fun provideTranslationHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(PrivateNetworkCleartextInterceptor())
        .build()

    @Provides
    @Singleton
    fun provideSecretCipher(): SecretCipher = AndroidKeystoreSecretCipher()

    @Provides
    @Singleton
    fun provideTranslationProfileStore(
        @ApplicationContext context: Context,
        cipher: SecretCipher,
    ): TranslationProfileStore = TranslationProfileStore(
        dataStore = context.translationProfilesDataStore,
        cipher = cipher,
    )

    @Provides
    @Singleton
    fun provideTranslationSettingsStore(
        @ApplicationContext context: Context,
    ): TranslationSettingsStore = TranslationSettingsStore(context.translationSettingsDataStore)

    @Provides
    @Singleton
    fun provideTranslationGlossaryStore(
        @ApplicationContext context: Context,
    ): TranslationGlossaryStore = TranslationGlossaryStore(context.translationGlossaryDataStore)

    @Provides
    @Singleton
    fun provideTranslationContextStore(
        @ApplicationContext context: Context,
    ): TranslationContextStore = TranslationContextStore(context.translationContextDataStore)

    @Provides
    @Singleton
    fun provideMlKitLanguageManager(): com.example.panelceviri.ml.translation.MlKitLanguageManager =
        com.example.panelceviri.ml.translation.MlKitLanguageManager()

    @Provides
    @Singleton
    fun provideTranslationCacheStore(
        impl: com.example.panelceviri.data.translation.RoomTranslationCacheStore,
    ): com.example.panelceviri.data.translation.TranslationCacheStore = impl

    @Provides
    @Singleton
    fun providePageTranslationSource(
        impl: com.example.panelceviri.data.translation.RoomPageTranslationSource,
    ): com.example.panelceviri.data.translation.PageTranslationSource = impl

    @Provides
    @Singleton
    fun provideTranslatorResolver(
        impl: com.example.panelceviri.data.translation.ProfileTranslatorResolver,
    ): com.example.panelceviri.data.translation.TranslatorResolver = impl

    @Provides
    @Singleton
    fun provideTranslationRenderer(
        impl: com.example.panelceviri.data.translation.PatchTranslationRenderer,
    ): com.example.panelceviri.data.translation.TranslationRenderer = impl

    @Provides
    @Singleton
    fun provideDetectionFingerprintProvider(
        impl: com.example.panelceviri.data.analysis.DataDetectionFingerprintProvider,
    ): com.example.panelceviri.domain.analysis.DetectionFingerprintProvider = impl

    @Provides
    @Singleton
    fun provideModelSessionReleaser(
        impl: com.example.panelceviri.ml.detection.DetectionModelSessions,
    ): com.example.panelceviri.domain.detection.ModelSessionReleaser = impl

    @Provides
    @Singleton
    fun provideChapterTranslationRunner(
        impl: com.example.panelceviri.data.analysis.DefaultChapterTranslationRunner,
    ): com.example.panelceviri.data.analysis.ChapterTranslationRunner = impl
}
