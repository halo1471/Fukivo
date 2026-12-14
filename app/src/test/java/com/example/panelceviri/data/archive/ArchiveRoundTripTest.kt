package com.example.panelceviri.data.archive

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.StitchPart
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.model.ChapterStatus
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveRoundTripTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var sourceDirectory: File
    private lateinit var pageOne: File
    private lateinit var pageTwo: File
    private lateinit var chapter: ArchiveChapterData

    @Before
    fun setUp() {
        sourceDirectory = temporaryFolder.newFolder("kaynak")
        pageOne = File(sourceDirectory, "001.png").apply { writeBytes(pngBytes(1)) }
        pageTwo = File(sourceDirectory, "002.png").apply { writeBytes(pngBytes(2)) }
        chapter = sampleChapter()
    }

    @Test
    fun `ptz roundtrip keeps pages order metadata and translation`() {
        val initialOne = pageOne.readBytes()
        val initialTwo = pageTwo.readBytes()

        val bytes = export(
            format = ArchiveFormat.PTZ,
            chapters = listOf(ArchiveChapterExport(folderPath = emptyList(), chapter = chapter)),
            singleChapterAtRoot = true,
        )
        assertTrue("Çıktı ZIP imzasıyla başlamalı", ArchiveMagic.isZip(bytes))

        val restored = analyze(extract(bytes)).single()

        assertEquals("Bölüm 1", restored.title)
        assertEquals(ChapterStatus.TRANSLATED, restored.status)
        assertEquals(listOf("001.png", "002.png"), restored.pages.map { it.fileName })
        assertEquals(sha256Hex(pageOne), restored.pages[0].sha256)
        assertEquals(sha256Hex(pageTwo), restored.pages[1].sha256)
        assertEquals(800, restored.pages[0].width)
        assertEquals(1200, restored.pages[0].height)

        val translations = restored.translations!!
        assertEquals(2, translations.bubbles.size)
        assertEquals("Merhaba", translations.bubbles.first { it.id == "b1" }.translatedText)
        assertEquals(1, translations.stitches.size)
        assertEquals("Birleşik çeviri", translations.stitches.first().translatedText)
        assertEquals(listOf("001.png"), translations.approvedPages)

        // Orijinal görseller salt okunur: baytlar ve hash değişmez.
        assertTrue(initialOne.contentEquals(pageOne.readBytes()))
        assertTrue(initialTwo.contentEquals(pageTwo.readBytes()))
    }

    @Test
    fun `ptz archive never contains secrets or render patches`() {
        val bytes = export(
            format = ArchiveFormat.PTZ,
            chapters = listOf(ArchiveChapterExport(emptyList(), chapter)),
            singleChapterAtRoot = true,
        )
        val extracted = extract(bytes)
        val json = extracted.jsonFiles.values.joinToString("\n") { it.readText() }
        assertTrue(json.contains("panelceviri-ptz"))
        assertTrue(json.contains("detected_bubbles"))
        assertTrue(json.contains("stitched_bubbles"))
        assertFalse(json.contains("api_key", ignoreCase = true))
        assertFalse(json.contains("apiKey", ignoreCase = true))
        assertFalse(json.contains("render_patches", ignoreCase = true))
        assertFalse(json.contains("renderPatch", ignoreCase = true))
        assertFalse(json.contains("baseUrl", ignoreCase = true))
        assertFalse(json.contains("model", ignoreCase = true))
    }

    @Test
    fun `ptz restore remaps chapter ids page paths bubbles and stitches`() {
        val bytes = export(
            format = ArchiveFormat.PTZ,
            chapters = listOf(ArchiveChapterExport(emptyList(), chapter)),
            singleChapterAtRoot = true,
        )
        val restored = analyze(extract(bytes)).single()
        val newPaths = restored.pages.associate { page ->
            page.relativePath to "/kutuphane/yeni/${page.fileName}"
        }

        val entities = PtzEntityMapper.map(
            chapterId = 42L,
            chapter = restored,
            pagePaths = newPaths,
        )

        assertEquals(2, entities.bubbles.size)
        assertTrue(entities.bubbles.all { it.chapterId == 42L })
        assertEquals(
            listOf(1, 2),
            entities.bubbles.sortedBy { it.pageIndex }.map { it.pageIndex },
        )
        assertEquals("/kutuphane/yeni/001.png", entities.bubbles.first { it.pageIndex == 1 }.pagePath)
        assertEquals("Merhaba", entities.bubbles.first { it.pageIndex == 1 }.translatedText)

        assertEquals(1, entities.stitches.size)
        val parts = ArchiveJsonCodec.decodeStitchParts(entities.stitches.first().partsJson)
        assertEquals(2, parts.size)
        assertEquals("/kutuphane/yeni/001.png", parts[0].pagePath)
        assertEquals(
            entities.bubbles.first { it.pageIndex == 1 }.id,
            parts[0].bubbleId,
        )
        assertEquals("/kutuphane/yeni/002.png", parts[1].pagePath)
        assertTrue(entities.stitches.first().groupId.startsWith("import-42-"))

        assertEquals(1, entities.reviews.size)
        assertEquals("/kutuphane/yeni/001.png", entities.reviews.first().pagePath)
        assertTrue(entities.reviews.first().isApproved)
        assertTrue(entities.warnings.isEmpty())
    }

    @Test
    fun `cbz roundtrip has no metadata and computes hashes from scratch`() {
        val bytes = export(
            format = ArchiveFormat.CBZ,
            chapters = listOf(ArchiveChapterExport(emptyList(), chapter)),
            singleChapterAtRoot = true,
        )
        val extracted = extract(bytes)
        assertTrue(extracted.jsonFiles.isEmpty())

        val restored = analyze(extracted).single()
        assertNull(restored.meta)
        assertNull(restored.translations)
        assertEquals(ChapterStatus.RAW, restored.status)
        assertEquals(2, restored.pages.size)
        assertEquals(sha256Hex(pageOne), restored.pages[0].sha256)
        assertEquals(sha256Hex(pageTwo), restored.pages[1].sha256)
    }

    @Test
    fun `folder tree export preserves nested paths and empty folders`() {
        val bytes = export(
            format = ArchiveFormat.CBZ,
            chapters = listOf(
                ArchiveChapterExport(listOf("Seri"), chapter),
                ArchiveChapterExport(listOf("Seri"), chapter.copy(title = "Bölüm 2")),
            ),
            singleChapterAtRoot = false,
            emptyFolders = listOf(listOf("Seri", "Boş Klasör")),
        )
        val extracted = extract(bytes)
        val paths = extracted.images.map { it.relativePath }.toSet()
        assertTrue(paths.contains("Seri/Bölüm 1/001.png"))
        assertTrue(paths.contains("Seri/Bölüm 1/002.png"))
        assertTrue(paths.contains("Seri/Bölüm 2/001.png"))
        assertTrue(paths.contains("Seri/Bölüm 2/002.png"))
        assertTrue(extracted.directoryPaths.contains("Seri/Boş Klasör"))

        val chapters = analyze(extracted)
        assertEquals(
            listOf("Seri/Bölüm 1", "Seri/Bölüm 2"),
            chapters.map { it.relativeDir },
        )
        assertEquals(listOf("Bölüm 1", "Bölüm 2"), chapters.map { it.title })
    }

    @Test
    fun `same folder and title never overwrites an existing chapter`() {
        val bytes = export(
            format = ArchiveFormat.CBZ,
            chapters = listOf(
                ArchiveChapterExport(listOf("Seri"), chapter),
                ArchiveChapterExport(listOf("Seri"), chapter),
            ),
            singleChapterAtRoot = false,
        )
        val paths = extract(bytes).images.map { it.relativePath }.toSet()
        assertTrue(paths.contains("Seri/Bölüm 1/001.png"))
        assertTrue(paths.contains("Seri/Bölüm 1 (2)/001.png"))
        assertEquals(4, paths.size)
    }

    @Test
    fun `zip slip entries are rejected end to end`() {
        val destination = temporaryFolder.newFolder("extract-slip")
        val malicious = buildZip(
            mapOf(
                "../evil.png" to pngBytes(1),
                "Seri/../../evil2.png" to pngBytes(1),
            ),
        )
        try {
            ArchiveExtractor.extract(ByteArrayInputStream(malicious), destination)
            fail("Zip-Slip arşivi kabul edildi")
        } catch (expected: ArchiveSecurityException) {
            assertTrue(expected.message.orEmpty().isNotBlank())
        }
        assertFalse(File(destination.parentFile, "evil.png").exists())
        assertFalse(File(destination.parentFile, "evil2.png").exists())
    }

    @Test
    fun `junk entries are skipped and counted`() {
        val bytes = buildZip(
            mapOf(
                "__MACOSX/._001.png" to byteArrayOf(1, 2, 3, 4),
                "bolum/.DS_Store" to byteArrayOf(1, 2, 3, 4),
                "bolum/Thumbs.db" to byteArrayOf(1, 2, 3, 4),
                "bolum/001.png" to pngBytes(1),
            ),
        )
        val extracted = extract(bytes)
        assertEquals(1, extracted.images.size)
        assertEquals("bolum/001.png", extracted.images.single().relativePath)
        assertEquals(3, extracted.skippedJunk)
    }

    @Test
    fun `ptz hash mismatch is rejected`() {
        val meta = """
            {
              "schemaVersion": 1,
              "format": "panelceviri-ptz",
              "chapter": { "title": "Bölüm X", "status": "TRANSLATED", "pageCount": 1 },
              "pages": [
                { "file": "001.png", "index": 1, "width": 10, "height": 10, "sha256": "deadbeef" }
              ]
            }
        """.trimIndent()
        val bytes = buildZip(
            mapOf(
                "001.png" to pngBytes(1),
                "meta.json" to meta.toByteArray(Charsets.UTF_8),
            ),
        )
        try {
            analyze(extract(bytes))
            fail("SHA-256 uyuşmazlığı kabul edildi")
        } catch (expected: ArchiveFormatException) {
            assertTrue(expected.message.orEmpty().contains("SHA-256"))
        }
    }

    @Test
    fun `unsupported schema version is rejected`() {
        val meta = """
            {
              "schemaVersion": 99,
              "format": "panelceviri-ptz",
              "chapter": { "title": "Bölüm X", "status": "RAW", "pageCount": 1 },
              "pages": [ { "file": "001.png", "index": 1 } ]
            }
        """.trimIndent()
        val bytes = buildZip(
            mapOf(
                "001.png" to pngBytes(1),
                "meta.json" to meta.toByteArray(Charsets.UTF_8),
            ),
        )
        try {
            analyze(extract(bytes))
            fail("Desteklenmeyen şema kabul edildi")
        } catch (expected: ArchiveFormatException) {
            assertTrue(expected.message.orEmpty().contains("şema"))
        }
    }

    @Test
    fun `archive without images is rejected`() {
        val bytes = buildZip(mapOf("notlar.txt" to "merhaba".toByteArray()))
        try {
            analyze(extract(bytes))
            fail("Görselsiz arşiv kabul edildi")
        } catch (expected: ArchiveFormatException) {
            assertTrue(expected.message.orEmpty().isNotBlank())
        }
    }

    private fun sampleChapter(): ArchiveChapterData {
        val boxOne = BubbleBox.of(10, 20, 210, 120)
        val boxTwo = BubbleBox.of(30, 40, 230, 140)
        val bubbleOne = DetectedBubble(
            id = "b1",
            chapterId = 1L,
            pagePath = pageOne.absolutePath,
            pageIndex = 1,
            box = boxOne,
            type = BubbleType.BUBBLE,
            detectionSource = DetectionSource.MLKIT_RESCUE,
            score = 0.9f,
            ocrText = "こんにちは",
            ocrRawText = "こんにちは",
            ocrConfidence = 0.95f,
            readingOrder = 1,
            hasBubbleRegion = true,
            translatedText = "Merhaba",
        )
        val bubbleTwo = DetectedBubble(
            id = "b2",
            chapterId = 1L,
            pagePath = pageTwo.absolutePath,
            pageIndex = 2,
            box = boxTwo,
            type = BubbleType.BUBBLE,
            detectionSource = DetectionSource.ONNX,
            readingOrder = 1,
            hasBubbleRegion = true,
            translatedText = "Dünya",
        )
        val stitch = StitchedBubble(
            groupId = "g1",
            chapterId = 1L,
            parts = listOf(
                StitchPart("b1", 1, pageOne.absolutePath, boxOne),
                StitchPart("b2", 2, pageTwo.absolutePath, boxTwo),
            ),
            combinedOcrText = "こんにちは世界",
            isApproved = true,
            translatedText = "Birleşik çeviri",
        )
        return ArchiveChapterData(
            title = "Bölüm 1",
            status = ChapterStatus.TRANSLATED,
            pages = listOf(
                ArchivePageData(
                    index = 1,
                    file = pageOne,
                    width = 800,
                    height = 1200,
                    sha256 = sha256Hex(pageOne),
                ),
                ArchivePageData(
                    index = 2,
                    file = pageTwo,
                    width = 800,
                    height = 1200,
                    sha256 = sha256Hex(pageTwo),
                ),
            ),
            bubbles = listOf(bubbleOne, bubbleTwo),
            stitches = listOf(stitch),
            approvedPages = setOf(pageOne.absolutePath),
        )
    }

    private fun export(
        format: ArchiveFormat,
        chapters: List<ArchiveChapterExport>,
        singleChapterAtRoot: Boolean,
        emptyFolders: List<List<String>> = emptyList(),
    ): ByteArray {
        val plan = ArchiveExportPlanBuilder.build(
            ArchiveExportPlanRequest(
                chapters = chapters,
                format = format,
                singleChapterAtRoot = singleChapterAtRoot,
                emptyFolders = emptyFolders,
            ),
        )
        val output = ByteArrayOutputStream()
        ArchiveZipWriter.write(plan, output)
        return output.toByteArray()
    }

    private fun extract(bytes: ByteArray): ExtractedArchive {
        val destination = temporaryFolder.newFolder("extract-${UUID.randomUUID()}")
        return ArchiveExtractor.extract(ByteArrayInputStream(bytes), destination)
    }

    private fun analyze(extracted: ExtractedArchive): List<ExtractedChapter> =
        ArchiveContentAnalyzer.analyze(extracted, fallbackTitle = "yedek")

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun pngBytes(seed: Int): ByteArray =
        byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        ) + ByteArray(16) { seed.toByte() }
}
