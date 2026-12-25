package com.example.panelceviri.data.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.analysis.DetectionSettingsStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** FAZ C2: SmartStitch gerçek dosya sistemi davranışı (disk varlığı, kayıp yok). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebtoonRestitcherTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun writePage(file: File, width: Int = 200, height: Int = 2000, bubbleAt: Int) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            Canvas(bitmap).apply {
                val paint = Paint().apply { color = Color.BLACK }
                drawRect(20f, bubbleAt.toFloat(), width - 20f, (bubbleAt + 200).toFloat(), paint)
                drawCircle(width / 2f, bubbleAt + 100f, 60f, Paint().apply {
                    color = Color.WHITE
                })
            }
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun restitcher(): WebtoonRestitcher =
        WebtoonRestitcher(DetectionSettingsStore(ApplicationProvider.getApplicationContext<Context>()))

    @Test
    fun `restitchStaged sonrasi tum sayfa dosyalari diskte ve acilabilir`() = runBlocking {
        val dir = temp.newFolder("staged")
        val pages = (1..3).map { index ->
            val file = File(dir, "raw-%04d.png".format(index))
            writePage(file, bubbleAt = 300 * index)
            StagedPage(
                index = index,
                file = file,
                format = ImageFormat.PNG,
                width = 200,
                height = 2000,
                hash = "h$index",
            )
        }
        val result = restitcher().restitchStaged(dir, pages, runId = "beta")
        assertNotNull("webtoon olmalı", result)
        val output = result!!
        assertTrue(output.isNotEmpty())
        for (page in output) {
            assertTrue("dosya var: ${page.file}", page.file.isFile && page.file.length() > 0)
            assertTrue("acilabilir: ${page.file}", BitmapFactory.decodeFile(page.file.absolutePath) != null)
            assertTrue(page.width > 0 && page.height > 0)
            assertTrue(page.hash.length == 64)
            assertTrue("benzersiz ad: ${page.file.name}", page.file.name.startsWith("smart-beta-"))
        }
        assertTrue(
            "eski raw dosyalar temizlenmeli: ${dir.listFiles()?.map { it.name }}",
            pages.none { it.file.exists() },
        )
        assertEquals(output.size, dir.listFiles().orEmpty().count { it.isFile })
    }

    @Test
    fun `restitchDirectory iki kez calissa da dosyalar kaybolmaz`() = runBlocking {
        val dir = temp.newFolder("chapter")
        for (index in 1..3) {
            writePage(File(dir, "raw-%04d.png".format(index)), bubbleAt = 300 * index)
        }
        val r = restitcher()
        val first = r.restitchDirectory(dir, List(3) { 200 to 2000 })
        assertNotNull(first)
        val firstFiles = dir.listFiles().orEmpty().filter { it.isFile }
        assertTrue(firstFiles.isNotEmpty())
        val firstNames = firstFiles.map { it.name }.toSet()
        val second = r.restitchDirectory(dir, List(firstFiles.size) { 200 to 2000 })
        assertNotNull(second)
        val secondFiles = dir.listFiles().orEmpty().filter { it.isFile }
        assertTrue(secondFiles.isNotEmpty())
        assertTrue(
            "ikinci tur yeni ve benzersiz adlar uretmeli",
            secondFiles.map { it.name }.none { it in firstNames },
        )
        for (file in secondFiles) {
            assertTrue("disk dosyası korunmalı: $file", file.isFile && file.length() > 0)
            assertTrue(BitmapFactory.decodeFile(file.absolutePath) != null)
        }
    }

    @Test
    fun `restitchDirectory verilen runId ile benzersiz dilim adlari yazar`() = runBlocking {
        val dir = temp.newFolder("unique-names")
        val originals = (1..3).map { index ->
            File(dir, "raw-%04d.png".format(index)).also { writePage(it, bubbleAt = 300 * index) }
        }
        val result = restitcher().restitchDirectory(dir, List(3) { 200 to 2000 }, runId = "alpha")
        assertNotNull(result)
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        assertTrue(files.isNotEmpty())
        assertTrue(
            "beklenen ad bicimi: ${files.map { it.name }}",
            files.all { it.name.startsWith("smart-alpha-") && it.extension == "png" },
        )
        assertTrue("orijinaller basari sonrasi silinmeli", originals.none { it.exists() })
    }

    @Test
    fun `restitchDirectory tasima hatasinda orijinalleri korur ve yeni dilimleri temizler`() = runBlocking {
        val dir = temp.newFolder("atomic-fail")
        val originals = (1..3).map { index ->
            File(dir, "raw-%04d.png".format(index)).also { writePage(it, bubbleAt = 300 * index) }
        }
        val obstacle = File(dir, "smart-testrun-0001.png")
        assertTrue(obstacle.mkdirs())
        File(obstacle, "keep.txt").writeText("x")

        val failed = runCatching {
            restitcher().restitchDirectory(dir, List(3) { 200 to 2000 }, runId = "testrun")
        }

        assertTrue("tasima hatasi beklenir", failed.isFailure)
        originals.forEach { file ->
            assertTrue("orijinal korunmali: ${file.name}", file.isFile && file.length() > 0)
        }
        assertTrue("engel klasoru korunmali", File(obstacle, "keep.txt").isFile)
        assertFalse("kismi yeni dilim kalmamali", File(dir, "smart-testrun-0002.png").exists())
        assertFalse("gecici dilim klasoru temizlenmeli", File(dir, ".smart_stitch").exists())
    }

    @Test
    fun `decode edilmis png silinebilir`() {
        val dir = temp.newFolder("locks")
        val onlyWritten = File(dir, "a.png")
        writePage(onlyWritten, bubbleAt = 100)
        assertTrue("yazilmis dosya silinmeli", onlyWritten.delete())

        val decoded = File(dir, "b.png")
        writePage(decoded, bubbleAt = 100)
        val bitmap = BitmapFactory.decodeFile(decoded.absolutePath)
        bitmap.recycle()
        System.gc()
        assertTrue("decode+recycle+gc sonrasi silinmeli", decoded.delete())
    }

    @Test
    fun `klasik manga boyutlarinda dilimleme uygulanmaz`() = runBlocking {
        val dir = temp.newFolder("manga")
        writePage(File(dir, "01.png"), bubbleAt = 100)
        val result = restitcher().restitchDirectory(dir, listOf(1280 to 2000))
        assertEquals(null, result)
    }
}
