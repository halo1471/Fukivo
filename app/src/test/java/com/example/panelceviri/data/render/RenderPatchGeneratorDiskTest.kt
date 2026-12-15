package com.example.panelceviri.data.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.RenderPatchEntity
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.CleanMethod
import com.example.panelceviri.domain.render.RenderPatch
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.ml.render.InpaintResult
import com.example.panelceviri.ml.render.Inpainter
import com.example.panelceviri.ml.typeset.FakeTypesetter
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
            siblingBoxes: List<BubbleBox>,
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
            type = BubbleType.FREE_TEXT,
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
            detectionSettingsStore = com.example.panelceviri.data.analysis.DetectionSettingsStore(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
            ),
        )

        val generated = generator.generate(bubble, settings)
        assertNotNull(generated)
        assertEquals("disk yamasi varken inpainter cagrilmamali", 0, inpainter.calls)
        assertEquals(155, generated!!.patchBitmap.width)
        assertEquals(143, generated.patchBitmap.height)
        assertEquals(14f, generated.typeset?.fontSizeSp ?: -1f, 0.001f)
        generated.patchBitmap.recycle()
        generated.maskBitmap.recycle()

        // Ayar araligi degisince hash uyusmazligi tam uretime duser (sahte inpainter null doner).
        val stale = generator.generate(bubble, settings.copy(overlayMaxFontSize = 18f))
        assertNull(stale)
        assertEquals(1, inpainter.calls)
    }

    private class FakeStitchInpainter : Inpainter {
        override suspend fun inpaint(
            pagePath: String,
            bubble: DetectedBubble,
            forcedMethod: CleanMethod,
            siblingBoxes: List<BubbleBox>,
        ): com.example.panelceviri.ml.render.InpaintResult {
            val w = bubble.box.width.coerceAtLeast(1)
            val h = bubble.box.height.coerceAtLeast(1)
            val patch = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
            }
            val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
            }
            return com.example.panelceviri.ml.render.InpaintResult(
                patchBitmap = patch,
                maskBitmap = mask,
                method = CleanMethod.SOLID,
                cropRect = bubble.box,
                targetRect = bubble.box,
                shape = com.example.panelceviri.domain.render.BubbleShapeKind.RECTANGLE,
                carvedCorner = false,
            )
        }
    }

    @Test
    fun `dikiş ikinci geçiş ortak puntuyu olceksiz kullanir`() = runBlocking {
        // Tur 1 regresyonu: common (sayfa-px) ikinci kez pageScale ile
        // çarpılıyordu -> dev taşan punto. fixedFontSizePx doğrudan geçilmeli.
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.folderDao().insert(FolderEntity(id = 1L, parentId = null, name = "S", createdAt = 0L))
        db.chapterDao().insert(
            ChapterEntity(id = 1L, folderId = 1L, title = "B1", pageCount = 1, status = "ANALYZED", createdAt = 0L),
        )

        val dir = Files.createTempDirectory("stitch-font-test").toFile()
        val pageFile = File(dir, "page.png")
        val page = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888) // scale = 2,22
        page.eraseColor(Color.WHITE)
        try {
            FileOutputStream(pageFile).use { out ->
                assertTrue(page.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            page.recycle()
        }

        val generator = RenderPatchGenerator(
            inpainter = FakeStitchInpainter(),
            typesetter = FakeTypesetter(),
            cacheManager = RenderPatchCacheManager(File(dir, "cache")),
            patchDao = db.renderPatchDao(),
            detectionSettingsStore = com.example.panelceviri.data.analysis.DetectionSettingsStore(context),
        )
        val settings = TranslationSettings()
        fun part(id: String, box: BubbleBox) = DetectedBubble(
            id = id,
            chapterId = 1L,
            pagePath = pageFile.absolutePath,
            pageIndex = 1,
            box = box,
            type = BubbleType.BUBBLE,
            detectionSource = DetectionSource.FALLBACK,
        )
        val parts = listOf(
            part("s1", BubbleBox(10, 10, 210, 90)),
            part("s2", BubbleBox(10, 120, 410, 200)),
        )
        val texts = listOf("Kısa metin", "Daha uzun bir metin burada")

        // 1. geçiş doğal puntoları (ayrı grup anahtarıyla disk çakışması yok).
        val firstSizes = parts.mapIndexedNotNull { index, p ->
            generator.generateForStitchPart(p, settings, texts[index], "probe")
                ?.also { it.patchBitmap.recycle(); it.maskBitmap.recycle() }
                ?.typeset?.fontSizeSp?.takeIf { it > 0f }
        }
        assertEquals(2, firstSizes.size)
        val expectedCommon = firstSizes.min()

        val generated = generator.generateForStitchParts(parts, texts, settings, "g1")
        try {
            assertEquals(2, generated.size)
            generated.forEach { patch ->
                // Çift ölçek olsaydı common * 2,22 olurdu; doğrudan common eşit olmalı.
                assertEquals(expectedCommon, patch.typeset!!.fontSizeSp, 0.01f)
            }
        } finally {
            generated.forEach { it.patchBitmap.recycle(); it.maskBitmap.recycle() }
        }
    }
}
