package com.example.panelceviri.data.updates

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.panelceviri.MainActivity
import com.example.panelceviri.data.download.ChapterDownloadManager
import com.example.panelceviri.data.download.ChapterDownloadService
import com.example.panelceviri.data.download.ForegroundTracker
import com.example.panelceviri.data.settings.LibrarySettingsStore
import com.example.panelceviri.extension.ExtensionManager
import com.example.panelceviri.extension.HostEnvironment
import com.example.panelceviri.domain.repository.LibraryRepository
import com.example.panelceviri.ui.mangadetail.ChapterUi
import com.example.panelceviri.ui.mangadetail.LoadedChapter
import com.example.panelceviri.ui.mangadetail.MangaDownloadPlanner
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Kurulu uzanti listesinden guncelleme kaynagi cozer. */
@Singleton
class ExtensionLibraryUpdateGateway @Inject constructor(
    private val manager: ExtensionManager,
) : LibraryUpdateGateway {

    override fun isSourceAvailable(sourceId: String, sourceRuntimeId: Long): Boolean =
        findSource(sourceId, sourceRuntimeId) != null

    override suspend fun fetch(series: LibrarySeriesRef): List<UpdateChapter> {
        val source = findSource(series.sourceId, series.sourceRuntimeId)
            ?: throw IllegalStateException("Kaynak eklentisi bulunamadı")
        val http = source as? HttpSource ?: throw IllegalStateException("Kaynak desteklenmiyor")
        return withContext(Dispatchers.IO) {
            val seed = SManga.create().apply {
                url = series.relativeUrl
                title = series.title
                thumbnail_url = series.coverUrl
            }
            val update = source.getMangaUpdate(
                manga = seed,
                chapters = emptyList(),
                fetchDetails = false,
                fetchChapters = true,
            )
            update.chapters.map { chapter -> chapter.toUpdateChapter(http) }
        }
    }

    private fun findSource(sourceId: String, sourceRuntimeId: Long): Source? =
        manager.extensions.value
            .firstOrNull { it.pkgName == sourceId }
            ?.sources
            ?.firstOrNull { it.id == sourceRuntimeId }
}

internal fun SChapter.toUpdateChapter(http: HttpSource): UpdateChapter {
    val relativeUrl = runCatching { url }.getOrDefault("")
    val absoluteUrl = runCatching { http.getChapterUrl(this) }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: relativeUrl
    return UpdateChapter(
        chapterUrl = absoluteUrl,
        relativeUrl = relativeUrl,
        name = runCatching { name }.getOrDefault("").ifBlank { "Bölüm" },
        chapterNumber = runCatching { chapter_number }.getOrDefault(-1f),
        dateUpload = runCatching { date_upload }.getOrDefault(0L),
        scanlator = runCatching { scanlator }.getOrNull()?.takeIf { it.isNotBlank() },
        chapterMemo = runCatching { memo.toString() }.getOrNull(),
    )
}

internal fun memoObject(raw: String?): JsonObject = runCatching {
    Json.parseToJsonElement(raw.orEmpty()) as? JsonObject
}.getOrNull() ?: JsonObject(emptyMap())

internal fun UpdateChapter.toSChapter(): SChapter = SChapter.create().apply {
    url = this@toSChapter.relativeUrl
    name = this@toSChapter.name
    chapter_number = this@toSChapter.chapterNumber
    date_upload = this@toSChapter.dateUpload
    scanlator = this@toSChapter.scanlator
    memo = memoObject(this@toSChapter.chapterMemo)
}

/** Guncelleme bildirimi; izin yoksa sessizce atlar. */
@Singleton
class LibraryUpdateNotifierImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : LibraryUpdateNotifier {

    override fun notify(seriesTitle: String, newChapterCount: Int) {
        if (newChapterCount <= 0) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
        }
        runCatching {
            val appContext = context.applicationContext
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    manager.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            "Kütüphane güncellemeleri",
                            NotificationManager.IMPORTANCE_DEFAULT,
                        ),
                    )
                }
            }
            val intent = Intent(appContext, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_LIBRARY_UPDATES, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pending = PendingIntent.getActivity(
                appContext,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Seri: $newChapterCount yeni bölüm")
                .setContentText(seriesTitle)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            (appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIFICATION_ID, notification)
        }.onFailure {
            // Android 13+ izin reddi veya bildirim hatasi guncellemeyi durdurmaz.
        }
    }

    private companion object {
        const val CHANNEL_ID = "library_updates"
        const val NOTIFICATION_ID = 4302
    }
}

/**
 * Guncelleme sirasinda bulunan yeni bolumleri indirir. Foreground service
 * yalnizca uygulama on plandayken baslatilir; arka planda asla FGS acilmaz.
 */
@Singleton
class ChapterLibraryAutoDownloader @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val downloadManager: ChapterDownloadManager,
    private val manager: ExtensionManager,
    @ApplicationContext private val context: Context,
) : LibraryAutoDownloader {

    override suspend fun download(series: LibrarySeriesRef, chapters: List<UpdateChapter>) {
        if (!ForegroundTracker.isInForeground) return
        if (chapters.isEmpty()) return

        val source = resolveSource(series) ?: return
        val folder = libraryRepository.ensureRootFolder(
            series.title.trim().ifBlank { "Seri" },
        )
        val manga = SManga.create().apply {
            url = series.relativeUrl
            title = series.title
            thumbnail_url = series.coverUrl
        }
        val loaded = chapters.map { chapter ->
            val original = chapter.toSChapter()
            val absolute = chapter.chapterUrl
            LoadedChapter(
                ui = ChapterUi(
                    relativeUrl = chapter.relativeUrl,
                    absoluteUrl = absolute,
                    name = chapter.name,
                    dateUpload = chapter.dateUpload,
                    scanlator = chapter.scanlator,
                    chapterNumber = chapter.chapterNumber,
                ),
                chapter = original,
            )
        }
        val plan = MangaDownloadPlanner.plan(
            source = source,
            manga = manga,
            chapters = loaded,
            folderId = folder.id,
            sourceId = series.sourceId,
            userAgent = HostEnvironment.webViewUserAgent,
        )
        if (plan.isEmpty()) return
        ChapterDownloadService.start(context)
        plan.forEach { planned ->
            runCatching { downloadManager.enqueueAwaiting(planned.request, planned.pageSource) }
        }
    }

    private fun resolveSource(series: LibrarySeriesRef): HttpSource? =
        manager.extensions.value
            .firstOrNull { it.pkgName == series.sourceId }
            ?.sources
            ?.firstOrNull { it.id == series.sourceRuntimeId } as? HttpSource
}

/**
 * Motoru kuran tek nokta; isci ve elle calistirma ayni yolu kullanir.
 */
@Singleton
class LibraryUpdateRunner @Inject constructor(
    private val store: RoomLibraryUpdateStore,
    private val gateway: ExtensionLibraryUpdateGateway,
    private val notifier: LibraryUpdateNotifierImpl,
    private val autoDownloader: ChapterLibraryAutoDownloader,
    private val settings: LibrarySettingsStore,
) {

    /** Ayarlardaki otomatik indirme tercihini uygular (varsayilan kapali). */
    suspend fun run(): LibraryUpdateResult {
        val autoDownloadEnabled = settings.autoDownload.first()
        return LibraryUpdateEngine(
            store = store,
            gateway = gateway,
            notifier = notifier,
            autoDownloader = autoDownloader,
            isForeground = { ForegroundTracker.isInForeground },
        ).run(autoDownloadEnabled = autoDownloadEnabled)
    }
}
