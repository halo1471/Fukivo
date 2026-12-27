package com.fukivo.app.di

import android.content.Context
import android.webkit.CookieManager
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fukivo.app.data.download.AndroidWifiAvailability
import com.fukivo.app.data.download.ChapterDownloadManager
import com.fukivo.app.data.download.DownloadCoordinator
import com.fukivo.app.data.download.DownloadSourceResolver
import com.fukivo.app.data.download.ExtensionManagerDownloadSourceResolver
import com.fukivo.app.data.download.ImageFetcher
import com.fukivo.app.data.download.WifiAvailability
import com.fukivo.app.data.files.ChapterSaver
import com.fukivo.app.data.files.ChapterStaging
import com.fukivo.app.data.files.LibraryFileStore
import com.fukivo.app.data.files.StreamPageCache
import com.fukivo.app.data.files.WebtoonRestitcher
import com.fukivo.app.data.local.ChapterDao
import com.fukivo.app.data.local.DetectedBubbleDao
import com.fukivo.app.data.local.DownloadQueueDao
import com.fukivo.app.data.local.FolderDao
import com.fukivo.app.data.local.LibraryCategoryDao
import com.fukivo.app.data.local.LibraryMangaDao
import com.fukivo.app.data.local.PageDao
import com.fukivo.app.data.local.PageReviewDao
import com.fukivo.app.data.db.FukivoDatabase
import com.fukivo.app.data.local.ReadingHistoryDao
import com.fukivo.app.data.local.ReadingProgressDao
import com.fukivo.app.data.local.RenderPatchDao
import com.fukivo.app.data.render.RenderPatchCacheManager
import com.fukivo.app.data.local.SourceChapterDao
import com.fukivo.app.data.local.StreamProgressDao
import com.fukivo.app.data.local.StitchedBubbleDao
import com.fukivo.app.data.local.TranslationCacheDao
import com.fukivo.app.data.reader.RoomReadingProgressStore
import com.fukivo.app.data.reader.RoomStreamProgressStore
import com.fukivo.app.data.repository.LibraryRepositoryImpl
import com.fukivo.app.data.repository.ReaderRepositoryImpl
import com.fukivo.app.data.repository.ReadingHistoryRepositoryImpl
import com.fukivo.app.data.repository.TrackedLibraryRepositoryImpl
import com.fukivo.app.data.settings.DataStoreReaderSettingsStore
import com.fukivo.app.data.settings.NavigationSettingsStore
import com.fukivo.app.data.settings.ThemePreferencesStore
import com.fukivo.app.data.settings.navigationSettingsDataStore
import com.fukivo.app.data.settings.themePreferencesDataStore
import com.fukivo.app.data.settings.readerSettingsDataStore
import com.fukivo.app.data.translation.AndroidKeystoreSecretCipher
import com.fukivo.app.data.translation.PrivateNetworkCleartextInterceptor
import com.fukivo.app.data.translation.SecretCipher
import com.fukivo.app.data.translation.TranslationContextStore
import com.fukivo.app.data.translation.TranslationGlossaryStore
import com.fukivo.app.data.translation.TranslationProfileStore
import com.fukivo.app.data.translation.TranslationSettingsStore
import com.fukivo.app.data.translation.translationContextDataStore
import com.fukivo.app.data.translation.translationGlossaryDataStore
import com.fukivo.app.data.translation.translationProfilesDataStore
import com.fukivo.app.data.translation.translationSettingsDataStore
import com.fukivo.app.data.updates.RoomLibraryUpdateStore
import com.fukivo.app.domain.reader.ReaderSettingsStore
import com.fukivo.app.domain.reader.ReadingProgressStore
import com.fukivo.app.domain.reader.StreamProgressStore
import com.fukivo.app.domain.repository.LibraryRepository
import com.fukivo.app.domain.repository.ReaderRepository
import com.fukivo.app.domain.repository.ReadingHistoryRepository
import com.fukivo.app.domain.repository.TrackedLibraryRepository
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
    fun provideDatabase(@ApplicationContext context: Context): FukivoDatabase =
        Room.databaseBuilder(
            context,
            FukivoDatabase::class.java,
            FukivoDatabase.NAME,
        ).addMigrations(
            FukivoDatabase.MIGRATION_1_2,
            FukivoDatabase.MIGRATION_2_3,
            FukivoDatabase.MIGRATION_3_4,
            FukivoDatabase.MIGRATION_4_5,
            FukivoDatabase.MIGRATION_5_6,
            FukivoDatabase.MIGRATION_6_7,
            FukivoDatabase.MIGRATION_7_8,
            FukivoDatabase.MIGRATION_8_9,
            FukivoDatabase.MIGRATION_9_10,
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
                    "VALUES ('${FukivoDatabase.DEFAULT_CATEGORY_NAME}', 0, 1)",
            )
        }
    }

    @Provides
    fun provideFolderDao(database: FukivoDatabase): FolderDao = database.folderDao()

    @Provides
    fun provideChapterDao(database: FukivoDatabase): ChapterDao = database.chapterDao()

    @Provides
    fun providePageDao(database: FukivoDatabase): PageDao = database.pageDao()

    @Provides
    fun provideReadingProgressDao(database: FukivoDatabase): ReadingProgressDao =
        database.readingProgressDao()

    @Provides
    @Singleton
    fun provideReadingProgressStore(dao: ReadingProgressDao): ReadingProgressStore =
        RoomReadingProgressStore(dao)

    @Provides
    fun provideStreamProgressDao(database: FukivoDatabase): StreamProgressDao =
        database.streamProgressDao()

    @Provides
    @Singleton
    fun provideStreamProgressStore(dao: StreamProgressDao): StreamProgressStore =
        RoomStreamProgressStore(dao)

    @Provides
    fun provideLibraryMangaDao(database: FukivoDatabase): LibraryMangaDao =
        database.libraryMangaDao()

    @Provides
    fun provideLibraryCategoryDao(database: FukivoDatabase): LibraryCategoryDao =
        database.libraryCategoryDao()

    @Provides
    fun provideSourceChapterDao(database: FukivoDatabase): SourceChapterDao =
        database.sourceChapterDao()

    @Provides
    fun provideReadingHistoryDao(database: FukivoDatabase): ReadingHistoryDao =
        database.readingHistoryDao()

    @Provides
    fun provideDownloadQueueDao(database: FukivoDatabase): DownloadQueueDao =
        database.downloadQueueDao()

    @Provides
    fun provideChapterAnalysisEngine(
        repository: com.fukivo.app.data.analysis.ChapterAnalysisRepository,
    ): com.fukivo.app.data.analysis.ChapterAnalysisEngine = repository

    @Provides
    fun provideDetectedBubbleDao(database: FukivoDatabase): DetectedBubbleDao =
        database.detectedBubbleDao()

    @Provides
    fun provideStitchedBubbleDao(database: FukivoDatabase): StitchedBubbleDao =
        database.stitchedBubbleDao()

    @Provides
    fun providePageReviewDao(database: FukivoDatabase): PageReviewDao =
        database.pageReviewDao()

    @Provides
    fun provideRenderPatchDao(database: FukivoDatabase): RenderPatchDao =
        database.renderPatchDao()

    @Provides
    fun provideTranslationCacheDao(database: FukivoDatabase): TranslationCacheDao =
        database.translationCacheDao()

    @Provides
    @Singleton
    fun provideRenderPatchCacheManager(@ApplicationContext context: Context): RenderPatchCacheManager =
        RenderPatchCacheManager(File(context.cacheDir, RenderPatchCacheManager.DIR_NAME))

    @Provides
    @Singleton
    fun provideInpainter(impl: com.fukivo.app.ml.render.OpenCvInpainter): com.fukivo.app.ml.render.Inpainter = impl

    @Provides
    @Singleton
    fun provideOcrEngine(
        impl: com.fukivo.app.ml.ocr.DelegatingOcrEngine,
    ): com.fukivo.app.ml.ocr.OcrEngine = impl

    @Provides
    @Singleton
    fun provideTypesetter(impl: com.fukivo.app.ml.typeset.AndroidTypesetter): com.fukivo.app.ml.typeset.Typesetter = impl

    @Provides
    @Singleton
    fun provideTrackedLibraryRepository(
        database: FukivoDatabase,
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
        restitcher: WebtoonRestitcher,
    ): ChapterSaver = ChapterSaver(
        chapterDao = chapterDao,
        pageDao = pageDao,
        fileStore = fileStore,
        staging = staging,
        restitcher = restitcher,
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
    fun provideMlKitLanguageManager(): com.fukivo.app.ml.translation.MlKitLanguageManager =
        com.fukivo.app.ml.translation.MlKitLanguageManager()

    @Provides
    @Singleton
    fun provideTranslationCacheStore(
        impl: com.fukivo.app.data.translation.RoomTranslationCacheStore,
    ): com.fukivo.app.data.translation.TranslationCacheStore = impl

    @Provides
    @Singleton
    fun providePageTranslationSource(
        impl: com.fukivo.app.data.translation.RoomPageTranslationSource,
    ): com.fukivo.app.data.translation.PageTranslationSource = impl

    @Provides
    @Singleton
    fun provideTranslatorResolver(
        impl: com.fukivo.app.data.translation.ProfileTranslatorResolver,
    ): com.fukivo.app.data.translation.TranslatorResolver = impl

    @Provides
    @Singleton
    fun provideTranslationRenderer(
        impl: com.fukivo.app.data.translation.PatchTranslationRenderer,
    ): com.fukivo.app.data.translation.TranslationRenderer = impl

    @Provides
    @Singleton
    fun provideChapterTranslationRunner(
        impl: com.fukivo.app.data.analysis.DefaultChapterTranslationRunner,
    ): com.fukivo.app.data.analysis.ChapterTranslationRunner = impl
}
