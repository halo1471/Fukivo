package com.example.panelceviri.data.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** FAZ D: Google Drive içe/dışa aktarım yardımcısı (Seçenek 1, SAF/Intent). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DriveTransferHelperTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `extractUris tek data uri verir`() {
        val uri = Uri.parse("content://com.google.android.apps.docs.storage/document/1")
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply { data = uri }
        assertEquals(listOf(uri), DriveTransferHelper.extractUris(intent))
    }

    @Test
    fun `extractUris clipData coklu uri listesini verir`() {
        val first = Uri.parse("content://drive/1")
        val second = Uri.parse("content://drive/2")
        val intent = Intent(Intent.ACTION_GET_CONTENT)
        val clip = android.content.ClipData(
            "files",
            arrayOf("application/octet-stream"),
            android.content.ClipData.Item(first),
        )
        clip.addItem(android.content.ClipData.Item(second))
        intent.clipData = clip
        assertEquals(listOf(first, second), DriveTransferHelper.extractUris(intent))
    }

    @Test
    fun `extractUris null intentte bos liste verir`() {
        assertTrue(DriveTransferHelper.extractUris(null).isEmpty())
    }

    @Test
    fun `drive yokken ice aktarma intenti standart belge secicisine duser`() {
        // Robolectric ortaminda Drive paketi kurulu degil.
        assertFalse(DriveTransferHelper.isDriveInstalled(context))
        val intent = DriveTransferHelper.buildDriveImportIntent(
            context,
            mimeType = "*/*",
            allowMultiple = true,
        )
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertEquals("*/*", intent.type)
        assertEquals(true, intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun `gecici disa aktarim dosyasi olusturulur ve eski dosyalar temizlenir`() {
        val exportDir = File(context.cacheDir, DriveTransferHelper.EXPORT_DIR_NAME)
        exportDir.mkdirs()
        val stale = File(exportDir, "eski.cbz").apply { writeText("x") }
        stale.setLastModified(System.currentTimeMillis() - DriveTransferHelper.EXPORT_TTL_MS - 5_000)
        val fresh = File(exportDir, "yeni.cbz").apply { writeText("y") }

        val prepared = DriveTransferHelper.prepareExportCacheFile(context, "bölüm adı 1.cbz")
        assertFalse("eski dosya temizlenmeli", stale.exists())
        assertTrue("taze dosya korunmalı", fresh.exists())
        assertTrue(prepared.parentFile?.name == DriveTransferHelper.EXPORT_DIR_NAME)
        assertFalse("güvenli olmayan karakter kalmamalı: ${prepared.name}", prepared.name.contains(' '))
        prepared.writeText("veri")
        assertTrue(prepared.isFile)
    }
}
