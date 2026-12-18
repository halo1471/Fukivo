package com.example.panelceviri.data.files

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Google Drive içe/dışa aktarım yardımcısı (Seçenek 1: SAF/Intent, ek kütüphane yok).
 *
 * Dışa aktarım: dosya `cacheDir/drive_export/` altına yazılır, `FileProvider` ile
 * `content://` URI'ye çevrilir ve `ACTION_SEND` ile Drive'a (kuruluysa doğrudan
 * pakete) gönderilir; Drive yoksa paylaşım seçicisine düşer.
 *
 * İçe aktarım: `ACTION_GET_CONTENT` Drive paketine hedeflenir; çözülemezse
 * standart `ACTION_OPEN_DOCUMENT` seçicisine düşer. Seçilen `content://`
 * URI'leri mevcut SAF akışlarına (ArchiveImporter / SettingsBackupManager)
 * olduğu gibi verilir.
 */
object DriveTransferHelper {

    const val DRIVE_PACKAGE = "com.google.android.apps.docs"
    const val EXPORT_DIR_NAME = "drive_export"
    const val EXPORT_TTL_MS = 24L * 60L * 60L * 1000L

    fun isDriveInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(DRIVE_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /** Drive seçicisi; çözülemezse standart belge seçici (asla çökmez). */
    fun buildDriveImportIntent(
        context: Context,
        mimeType: String,
        allowMultiple: Boolean,
    ): Intent {
        val driveIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage(DRIVE_PACKAGE)
        }
        val resolvable = runCatching {
            context.packageManager.resolveActivity(driveIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
        }.getOrDefault(false)
        if (resolvable) return driveIntent
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Tek `data` URI'si veya çoklu `clipData` URI listesini temizce çıkarır. */
    fun extractUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val clip = intent.clipData
        if (clip != null) {
            return (0 until clip.itemCount).mapNotNull { index -> clip.getItemAt(index).uri }
        }
        return listOfNotNull(intent.data)
    }

    /** Drive'a gönderme intent'i; Drive yoksa paylaşım seçicisi. */
    fun buildDriveExportIntent(
        context: Context,
        file: File,
        mimeType: String,
        title: String,
    ): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val driveIntent = Intent(send).setPackage(DRIVE_PACKAGE)
        val driveResolvable = runCatching {
            context.packageManager.resolveActivity(driveIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
        }.getOrDefault(false)
        return if (driveResolvable) driveIntent else Intent.createChooser(send, title)
    }

    /** `drive_export/` altında güvenli adlı boş hedef dosya; 24 saatten eski dosyalar silinir. */
    fun prepareExportCacheFile(context: Context, fileName: String): File {
        val dir = File(context.cacheDir, EXPORT_DIR_NAME)
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw java.io.IOException("Drive geçici klasörü oluşturulamadı")
        }
        cleanupOldExports(context)
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "panelceviri-export.bin" }
        val file = File(dir, safeName)
        if (file.exists()) file.delete()
        return file
    }

    /** 24 saatten eski geçici dışa aktarım dosyalarını temizler. */
    fun cleanupOldExports(context: Context) {
        val dir = File(context.cacheDir, EXPORT_DIR_NAME)
        val cutoff = System.currentTimeMillis() - EXPORT_TTL_MS
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) file.delete()
        }
    }
}
