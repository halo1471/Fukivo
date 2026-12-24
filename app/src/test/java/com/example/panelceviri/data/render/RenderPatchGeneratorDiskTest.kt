package com.example.panelceviri.data.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.analysis.TraceScope
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.DetectedBubbleEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.RenderPatchEntity
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod
import com.example.panelceviri.domain.render.RenderPatch
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.ml.render.InpaintResult
import com.example.panelceviri.ml.render.Inpainter
import com.example.panelceviri.ml.typeset.FakeTypesetter
import com.example.panelceviri.ml.typeset.TypesetInput
import com.example.panelceviri.ml.typeset.TypesetLayoutEngine
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderPatchGeneratorDiskTest {

    private class CountingInpainter : Inpainter {
        var calls = 0

        override suspend fun inpaint(
            pagePath: String,
            bubble: DetectedBubble,
            forcedMethod: CleanMethod,
        ): InpaintResult? {
            calls++
            return null
        }
    }

    private lateinit var db: PanelCeviriDatabase

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
    }

    @Test
    fun `diskteki kucuk free text yamasinda expanded inner box ve punto kalici olur`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.folderDao().insert(FolderEntity(id = 1L, parentId = null, name = "S", createdAt = 0L))
        db.chapterDao().insert(
            ChapterEntity(id = 1L, folderId = 1L, title = "B1", pageCount = 1, status = "ANALYZED", createdAt = 0L),
        )

        val dir = Files.createTempDirectory("disk-free-text-test").toFile()
        val pageFile = File(dir, "page.png")
        val page = Bitmap.createBitmap(800, 1403, Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.WHITE)
        try {
            FileOutputStream(pageFile).use { out ->
                assertTrue(page.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            page.recycle()
        }

        val box = BubbleBox(300, 407, 469, 474)
        val text = "Bana \"baba\" de, ben en güçlü babayım!"
        val bubble = DetectedBubble(
            id = "free-text",
            chapterId = 1L,
            pagePath = pageFile.absolutePath,
            pageIndex = 0,
            box = box,
            type = BubbleType.FREE_TEXT,
            detectionSource = DetectionSource.MANUAL,
            translatedText = text,
            hasBubbleRegion = false,
        )
        val neighbor = DetectedBubble(
            id = "neighbor",
            chapterId = 1L,
            pagePath = pageFile.absolutePath,
            pageIndex = 0,
            box = BubbleBox(500, 380, 640, 510),
            type = BubbleType.BUBBLE,
            detectionSource = DetectionSource.MANUAL,
            hasBubbleRegion = true,
        )
        db.detectedBubbleDao().insertAll(
            listOf(bubble, neighbor).map(DetectedBubbleEntity::fromDomain),
        )
        val settings = TranslationSettings(translateFreeText = true)
        val scale = TypesetLayoutEngine.pageScaleFor(800)
        val firstTypeset = FakeTypesetter().layout(
            TypesetInput(
                text = text,
                box = box,
                shape = BubbleShapeKind.RECTANGLE,
                minFontSizeSp = settings.overlayMinFontSize * scale,
                maxFontSizeSp = 44f,
                applyEllipseShrink = false,
                pageScale = scale,
            ),
        )
        assertTrue(firstTypeset.fontSizeSp < 9.5f * scale || firstTypeset.isOverflow)

        val inputHash = RenderPatchCacheManager.inputHash(
            pagePath = pageFile.absolutePath,
            pageIndex = 0,
            left = box.left,
            top = box.top,
            right = box.right,
            bottom = box.bottom,
            text = text,
            cleanMethod = CleanMethod.SOLID.name,
            manualFontSizeSp = null,
            fontName = settings.overlayFont.name,
            minFontSizeSp = settings.overlayMinFontSize,
            maxFontSizeSp = settings.overlayMaxFontSize,
        )
        val cacheDirectory = File(dir, "cache").apply { mkdirs() }
        val patchFile = File(cacheDirectory, "$inputHash.webp")
        val cachedBitmap = Bitmap.createBitmap(193, 91, Bitmap.Config.ARGB_8888)
        cachedBitmap.eraseColor(Color.WHITE)
        try {
            FileOutputStream(patchFile).use { out ->
                assertTrue(cachedBitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            cachedBitmap.recycle()
        }
        val patchKey = RenderPatch.bubbleKey(bubble.id)
        db.renderPatchDao().upsert(
            RenderPatchEntity.fromDomain(
                RenderPatch(
                    patchKey = patchKey,
                    chapterId = 1L,
                    pagePath = pageFile.absolutePath,
                    pageIndex = 0,
                    box = box,
                    innerBox = firstTypeset.innerBox,
                    patchFilePath = patchFile.absolutePath,
                    inputHash = inputHash,
                    fontSizeSp = firstTypeset.fontSizeSp,
                    isOverflow = firstTypeset.isOverflow,
                    cleanMethod = CleanMethod.SOLID,
                    updatedAt = 1L,
                ),
            ),
        )

        val inpainter = CountingInpainter()
        val generator = RenderPatchGenerator(
            inpainter = inpainter,
            typesetter = FakeTypesetter(),
            cacheManager = RenderPatchCacheManager(cacheDirectory),
            patchDao = db.renderPatchDao(),
            bubbleDao = db.detectedBubbleDao(),
            traceScope = TraceScope(),
        )
        val generated = generator.generate(bubble, settings)

        assertNotNull(generated)
        assertEquals(0, inpainter.calls)
        generated!!
        assertTrue(generated.typeset!!.fontSizeSp > firstTypeset.fontSizeSp * 1.05f)
        assertFalse(generated.typeset.isOverflow)
        assertEquals(generated.typeset.innerBox, generated.patch.innerBox)
        assertTrue(generated.typeset.clipRect.right <= neighbor.box.left - 6)
        assertEquals(
            generated.patch.innerBox,
            db.renderPatchDao().getByKey(patchKey)!!.toDomain().innerBox,
        )
        generated.patchBitmap.recycle()
        generated.maskBitmap.recycle()
    }

    @Test
    fun `guncel hashli disk yamasi inpainter cagrilmadan okunur bayat hash uretime duser`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.folderDao().insert(FolderEntity(id = 1L, parentId = null, name = "S", createdAt = 0L))
        db.chapterDao().insert(
            ChapterEntity(id = 1L, folderId = 1L, title = "B1", pageCount = 1, status = "ANALYZED", createdAt = 0L),
        )

        val dir = Files.createTempDirectory("disk-patch-test").toFile()
        val pageFile = File(dir, "page.png")
        val page = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.WHITE)
        try {
            FileOutputStream(pageFile).use { out ->
                assertTrue(page.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            page.recycle()
        }

        val bubbleBox = BubbleBox(10, 10, 110, 80)
        val bubble = DetectedBubble(
            id = "b1",
            chapterId = 1L,
            pagePath = pageFile.absolutePath,
            pageIndex = 1,
            box = bubbleBox,
            type = BubbleType.BUBBLE,
            detectionSource = DetectionSource.FALLBACK,
            ocrText = "Hello",
            translatedText = "Merhaba",
            hasBubbleRegion = true,
        )
        val settings = TranslationSettings()
        val hash = RenderPatchCacheManager.inputHash(
            pagePath = pageFile.absolutePath,
            pageIndex = 1,
            left = 10, top = 10, right = 110, bottom = 80,
            text = "Merhaba",
            cleanMethod = CleanMethod.SOLID.name,
            manualFontSizeSp = null,
            fontName = "PATRICK_HAND",
            minFontSizeSp = settings.overlayMinFontSize,
            maxFontSizeSp = settings.overlayMaxFontSize,
        )
        val cacheManager = RenderPatchCacheManager(File(dir, "cache"))
        val diskBitmap = Bitmap.createBitmap(155, 143, Bitmap.Config.ARGB_8888)
        diskBitmap.eraseColor(Color.WHITE)
        // Robolectric WebP codec'i sinirli oldugundan dosya PNG icerigiyle yazilir;
        // BitmapFactory icerik koklayarak cozer (uzanti onemsiz).
        val patchFile = File(File(dir, "cache").apply { mkdirs() }, "$hash.webp")
        try {
            FileOutputStream(patchFile).use { out ->
                assertTrue(diskBitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            diskBitmap.recycle()
        }
        db.renderPatchDao().upsert(
            RenderPatchEntity.fromDomain(
                RenderPatch(
                    patchKey = RenderPatch.bubbleKey("b1"),
                    chapterId = 1L,
                    pagePath = pageFile.absolutePath,
                    pageIndex = 1,
                    box = bubbleBox,
                    innerBox = BubbleBox(20, 20, 100, 70),
                    patchFilePath = patchFile.absolutePath,
                    inputHash = hash,
                    fontSizeSp = 14f,
                    isOverflow = false,
                    cleanMethod = CleanMethod.SOLID,
                    updatedAt = 1L,
                ),
            ),
        )

        val inpainter = CountingInpainter()
        val generator = RenderPatchGenerator(
            inpainter = inpainter,
            typesetter = FakeTypesetter(),
            cacheManager = cacheManager,
            patchDao = db.renderPatchDao(),
            bubbleDao = db.detectedBubbleDao(),
            traceScope = TraceScope(),
        )

        cacheManager.putTextStyle(hash, 0xFFE55050.toInt(), 0xFFFFFFFF.toInt())
        val generatedRaw = generator.generate(bubble, settings)
        assertNotNull(generatedRaw)
        val generated = generatedRaw!!
        assertEquals("disk yamasi varken inpainter cagrilmamali", 0, inpainter.calls)
        assertEquals(0xFFE55050.toInt(), generated.textColor)
        assertEquals(0xFFFFFFFF.toInt(), generated.strokeColor)
        // ONNX_TEXT sıkı metin kutusu: ikinci elips daraltması ve OVAL şekli yok.
        val tight = bubble.copy(
            type = BubbleType.BUBBLE,
            detectionSource = DetectionSource.ONNX_TEXT,
            hasBubbleRegion = true,
        )
        assertEquals(com.example.panelceviri.domain.render.BubbleShapeKind.RECTANGLE, generator.inferShape(tight))
        org.junit.Assert.assertFalse(generator.applyEllipseShrinkFor(tight))
        assertEquals(155, generated.patchBitmap.width)
        assertEquals(143, generated.patchBitmap.height)
        assertEquals(14f, generated.typeset?.fontSizeSp ?: -1f, 0.001f)
        generated.patchBitmap.recycle()
        generated.maskBitmap.recycle()

        // Ayar araligi degisince hash uyusmazligi tam uretime duser (sahte inpainter null doner).
        val stale = generator.generate(bubble, settings.copy(overlayMaxFontSize = 18f))
        assertNull(stale)
        assertEquals(1, inpainter.calls)
    }
}
