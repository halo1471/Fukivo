package com.example.panelceviri.data.translation

import com.example.panelceviri.data.analysis.TraceScope
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.StitchPart
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.FakeTranslator
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.domain.translation.Translator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Uçtan uca sayfa çeviri hattı (10-c) sözleşmesi:
 * elle çeviri ezilmez, önbellek isabetinde motora gidilmez, SFX kapalıyken
 * motora/temizlemeye girmez, birleşik çeviri tek kez üretilir.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TranslatePageUseCaseTest {

    private class FakeSource(
        pageInfos: List<TranslationPageInfo> = listOf(
            TranslationPageInfo(index = 1, path = "/p1.jpg"),
            TranslationPageInfo(index = 2, path = "/p2.jpg"),
        ),
        hashByPath: Map<String, String> = mapOf(
            "/p1.jpg" to "hash-1",
            "/p2.jpg" to "hash-2",
        ),
    ) : PageTranslationSource {
        val bubbles = mutableMapOf<String, DetectedBubble>()
        val stitches = mutableMapOf<String, StitchedBubble>()
        val pages = pageInfos
        val hashes = hashByPath

        override suspend fun page(chapterId: Long, pagePath: String): TranslationPageContext =
            TranslationPageContext(
                chapterId = chapterId,
                pagePath = pagePath,
                pageIndex = pages.firstOrNull { it.path == pagePath }?.index ?: 1,
                pageHash = hashes[pagePath].orEmpty(),
                chapterTitle = "Bölüm 1",
            )

        override suspend fun transientPage(
            pagePath: String,
            pageIndex: Int,
        ): TranslationPageContext = TranslationPageContext(
            chapterId = 0L,
            pagePath = pagePath,
            pageIndex = pageIndex,
            pageHash = "transient",
            chapterTitle = "",
        )

        override suspend fun pages(chapterId: Long): List<TranslationPageInfo> = pages

        override suspend fun chapter(chapterId: Long): TranslationChapterContext =
            TranslationChapterContext(chapterId, "Bölüm 1", "ANALYZED", null)

        override suspend fun bubbles(pagePath: String): List<DetectedBubble> =
            bubbles.values.filter { it.pagePath == pagePath }

        override suspend fun bubble(id: String): DetectedBubble? = bubbles[id]

        override suspend fun ensureAnalyzed(chapterId: Long, pagePath: String, pageIndex: Int) = Unit

        override suspend fun stitches(chapterId: Long): List<StitchedBubble> = stitches.values.toList()

        override suspend fun stitch(groupId: String): StitchedBubble? = stitches[groupId]

        override suspend fun saveBubble(bubble: DetectedBubble) {
            bubbles[bubble.id] = bubble
        }

        override suspend fun saveStitch(stitch: StitchedBubble) {
            stitches[stitch.groupId] = stitch
        }

        override suspend fun previousTranslatedLines(
            chapterId: Long,
            pageIndex: Int,
            limit: Int,
        ): List<String> = emptyList()
    }

    private class FakeResolver(val translator: Translator) : TranslatorResolver {
        override suspend fun resolve(instruction: String?): ResolvedTranslator = ResolvedTranslator(
            translator = translator,
            profile = EngineProfile(
                id = "profile-1",
                name = "Test",
                type = TranslationEngineType.OPENAI,
                model = "test-model",
            ),
        )
    }

    private class CountingTranslator(
        private val delegate: FakeTranslator = FakeTranslator(),
    ) : Translator {
        var requestCount = 0
            private set
        var lastRequest: TranslationRequest? = null
            private set

        override val engineLabel: String get() = delegate.engineLabel
        override val supportsVision: Boolean get() = delegate.supportsVision

        override suspend fun translate(request: TranslationRequest): TranslationResult {
            requestCount += 1
            lastRequest = request
            return delegate.translate(request)
        }
    }

    private class CountingRenderer : TranslationRenderer {
        var bubbleCalls = 0
        var stitchPartCalls = 0
        var lastStitchTexts: List<String> = emptyList()

        override suspend fun renderBubble(
            bubble: DetectedBubble,
            settings: TranslationSettings,
            textOverride: String?,
        ): RenderedPatch {
            bubbleCalls += 1
            return RenderedPatch("bubble:${bubble.id}", bubble.pagePath, bubble.pageIndex, 12f)
        }

        override suspend fun renderStitchParts(
            parts: List<DetectedBubble>,
            texts: List<String>,
            settings: TranslationSettings,
            groupId: String,
        ): List<RenderedPatch> {
            stitchPartCalls += parts.size
            lastStitchTexts = texts
            return parts.map { part ->
                RenderedPatch("stitch:$groupId", part.pagePath, part.pageIndex, 10f)
            }
        }
    }

    private fun bubble(
        id: String,
        pagePath: String,
        pageIndex: Int,
        ocr: String? = "merhaba",
        translated: String? = null,
        manual: Boolean = false,
        type: BubbleType = BubbleType.BUBBLE,
    ): DetectedBubble = DetectedBubble(
        id = id,
        chapterId = 1L,
        pagePath = pagePath,
        pageIndex = pageIndex,
        box = BubbleBox(10, 20, 110, 120),
        type = type,
        detectionSource = DetectionSource.ONNX,
        ocrText = ocr,
        translatedText = translated,
        isTranslationManual = manual,
    )

    private fun newUseCase(
        source: FakeSource,
        cache: TranslationCacheStore = InMemoryTranslationCacheStore(),
        translator: CountingTranslator = CountingTranslator(),
        renderer: TranslationRenderer = CountingRenderer(),
        cleanPageCache: com.example.panelceviri.data.render.KoharuCleanPageCache? = null,
    ): TranslatePageUseCase = TranslatePageUseCase(
        source = source,
        cache = cache,
        resolver = FakeResolver(translator),
        renderer = renderer,
        traceScope = TraceScope(),
        koharuCleanPageCache = cleanPageCache,
    )

    @Test
    fun `elle cevrilen baloncuk motora gitmez ve ezilmez`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1, translated = "elle çeviri", manual = true)
        val translator = CountingTranslator()
        val useCase = newUseCase(source, translator = translator)

        val result = useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertEquals(0, translator.requestCount)
        assertEquals("elle çeviri", source.bubbles["b1"]?.translatedText)
        assertFalse(result.usedCache)
    }

    @Test
    fun `onbellek isabetinde motor cagrilmaz yerel render calisir`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1)
        val cache = InMemoryTranslationCacheStore()
        val translator = CountingTranslator()
        val renderer = CountingRenderer()
        val useCase = newUseCase(source, cache, translator, renderer)
        val modelKey = "OPENAI:test-model:profile-1"
        val resolved = ResolvedTranslator(
            translator = translator,
            profile = EngineProfile(
                id = "profile-1",
                name = "Test",
                type = TranslationEngineType.OPENAI,
                model = "test-model",
            ),
        )
        cache.put(
            cacheKey = useCase.cacheKeyFor(
                1L,
                "/p1.jpg",
                "hash-1",
                TranslationSettings.DEFAULTS,
                emptyMap(),
                resolved,
            ),
            pageHash = "hash-1",
            targetLang = "tr",
            modelKey = modelKey,
            translations = mapOf("b1" to "önbellek çevirisi"),
        )

        val result = useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertEquals(0, translator.requestCount)
        assertTrue(result.usedCache)
        assertEquals("önbellek çevirisi", source.bubbles["b1"]?.translatedText)
        assertEquals(1, renderer.bubbleCalls)
    }

    @Test
    fun `sozluge terim eklenince cacheKeyFor degisir ve ceviri onbellegi yenilenir`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1, ocr = "Little Light")
        val cache = InMemoryTranslationCacheStore()
        val translator = CountingTranslator()
        val useCase = newUseCase(source, cache, translator)
        val settings = TranslationSettings.DEFAULTS
        val resolved = ResolvedTranslator(
            translator = translator,
            profile = EngineProfile(
                id = "profile-1",
                name = "Test",
                type = TranslationEngineType.OPENAI,
                model = "test-model",
            ),
        )
        val glossary = mapOf("Little Light" to "Küçük Işık")
        val before = useCase.cacheKeyFor(1L, "/p1.jpg", "hash-1", settings, emptyMap(), resolved)
        val after = useCase.cacheKeyFor(1L, "/p1.jpg", "hash-1", settings, glossary, resolved)
        assertTrue("Sozluk parmak izi degismeli", before != after)
        cache.put(
            cacheKey = before,
            pageHash = "hash-1",
            targetLang = "tr",
            modelKey = "OPENAI:test-model:profile-1",
            translations = mapOf("b1" to "eski ceviri"),
        )

        val result = useCase.translatePage(1L, "/p1.jpg", settings, glossary = glossary)

        assertFalse(result.usedCache)
        assertEquals(1, translator.requestCount)
        assertEquals(glossary, translator.lastRequest?.glossary)
    }

    @Test
    fun `sfx kapaliyken sfx kutusu motora ve temizlemeye girmez`() = runBlocking {
        val source = FakeSource()
        source.bubbles["sfx"] = bubble(
            "sfx",
            "/p1.jpg",
            1,
            ocr = "BANG",
            type = BubbleType.SFX,
        )
        val translator = CountingTranslator()
        val renderer = CountingRenderer()
        val useCase = newUseCase(source, translator = translator, renderer = renderer)

        val result = useCase.translatePage(
            1L,
            "/p1.jpg",
            TranslationSettings.DEFAULTS.copy(translateSfx = false, replaceSfx = false),
        )

        assertEquals(0, translator.requestCount)
        assertEquals(0, renderer.bubbleCalls)
        assertEquals(0, result.renderedPatches)
    }

    @Test
    fun `baloncuk disi yazi varsayilan kapaliyken motora ve temizlemeye girmez`() = runBlocking {
        val source = FakeSource()
        source.bubbles["free"] = bubble(
            "free", "/p1.jpg", 1, ocr = "Icr/ra/0", type = BubbleType.FREE_TEXT,
        )
        val translator = CountingTranslator()
        val renderer = CountingRenderer()
        val useCase = newUseCase(source, translator = translator, renderer = renderer)

        val result = useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertEquals(0, translator.requestCount)
        assertEquals(0, renderer.bubbleCalls)
        assertEquals(0, result.renderedPatches)
    }

    @Test
    fun `baloncuk disi yazi ayar acikken cevrilir`() = runBlocking {
        val source = FakeSource()
        source.bubbles["free"] = bubble(
            "free", "/p1.jpg", 1, ocr = "Icr/ra/0", type = BubbleType.FREE_TEXT,
        )
        val translator = CountingTranslator()
        val useCase = newUseCase(source, translator = translator)

        useCase.translatePage(
            1L, "/p1.jpg", TranslationSettings.DEFAULTS.copy(translateFreeText = true),
        )

        assertEquals(1, translator.requestCount)
        assertEquals("[Icr/ra/0]", source.bubbles["free"]?.translatedText)
    }

    @Test
    fun `birlestirilmis baloncuk tek kez cevrilir ve parcalara bolunur`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1, ocr = "hello")
        source.bubbles["b2"] = bubble("b2", "/p2.jpg", 2, ocr = "world")
        source.stitches["g1"] = StitchedBubble(
            groupId = "g1",
            chapterId = 1L,
            parts = listOf(
                StitchPart("b1", 1, "/p1.jpg", BubbleBox(10, 900, 300, 1180)),
                StitchPart("b2", 2, "/p2.jpg", BubbleBox(10, 0, 300, 260)),
            ),
            combinedOcrText = "hello world",
        )
        val translator = CountingTranslator(
            FakeTranslator(
                transform = { request ->
                    TranslationResult(
                        bubbles = request.bubbles.map {
                            TranslationBubbleResult(it.id, "merhaba dünya")
                        },
                    )
                },
            ),
        )
        val renderer = CountingRenderer()
        val useCase = newUseCase(source, translator = translator, renderer = renderer)

        val first = useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertTrue(first.translatedStitches > 0)
        assertEquals(1, translator.requestCount)
        assertEquals("merhaba dünya", source.stitches["g1"]?.translatedText)
        assertEquals(2, renderer.stitchPartCalls)
        assertEquals(
            "merhaba dünya",
            renderer.lastStitchTexts.joinToString(" ").replace(Regex(" +"), " ").trim(),
        )
        // Birleşik grubun parçası ayrıca baloncuk olarak çevrilmez/çizilmez.
        assertNull(source.bubbles["b1"]?.translatedText)
        assertEquals(0, renderer.bubbleCalls)

        // İkinci sayfada çeviri zaten var: motora tekrar gidilmez.
        val second = useCase.translatePage(1L, "/p2.jpg", TranslationSettings.DEFAULTS)

        assertEquals(0, second.translatedStitches)
        assertEquals(1, translator.requestCount)
        assertNull(source.bubbles["b2"]?.translatedText)
    }

    @Test
    fun `ayni sayfa hash'i farkli bolumde onbellegi paylasmaz`() = runBlocking {
        val pageA = "/seriesA/chapter1/001.jpg"
        val pageB = "/seriesB/chapter2/001.jpg"
        val source = FakeSource(
            pageInfos = listOf(
                TranslationPageInfo(index = 1, path = pageA),
                TranslationPageInfo(index = 1, path = pageB),
            ),
            hashByPath = mapOf(pageA to "same-hash", pageB to "same-hash"),
        )
        val translator = CountingTranslator()
        val cache = InMemoryTranslationCacheStore()
        val useCase = newUseCase(source, cache, translator)
        val resolved = ResolvedTranslator(
            translator = translator,
            profile = EngineProfile(
                id = "profile-1",
                name = "Test",
                type = TranslationEngineType.OPENAI,
                model = "test-model",
            ),
        )
        // A bölümünün önbelleği: aynı sayfa hash'i, aynı baloncuk id'si.
        cache.put(
            cacheKey = useCase.cacheKeyFor(
                1L,
                pageA,
                "same-hash",
                TranslationSettings.DEFAULTS,
                emptyMap(),
                resolved,
            ),
            pageHash = "same-hash",
            targetLang = "tr",
            modelKey = resolved.modelKey,
            translations = mapOf("b1" to "A BOLUMUNUN CEVIRISI"),
        )
        source.bubbles["b1"] = bubble("b1", pageB, 1, ocr = "SERI B")

        useCase.translatePage(2L, pageB, TranslationSettings.DEFAULTS)

        assertEquals("farkli bolum onbellegi kullanmamali", 1, translator.requestCount)
        assertEquals("[Seri b]", source.bubbles["b1"]?.translatedText)
    }

    @Test
    fun `tekrarlanan veya bilinmeyen yanit id'si baska baloncuga yazmaz`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1, ocr = "BIR")
        source.bubbles["b2"] = bubble("b2", "/p1.jpg", 1, ocr = "IKI")
        val translator = CountingTranslator(
            FakeTranslator(
                transform = { _ ->
                    TranslationResult(
                        bubbles = listOf(
                            TranslationBubbleResult(0, "DOGRU"),
                            TranslationBubbleResult(0, "TEKRAR"),
                            TranslationBubbleResult(99, "BILINMEYEN"),
                        ),
                    )
                },
            ),
        )
        val useCase = newUseCase(source, translator = translator)

        useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertEquals("Dogru", source.bubbles["b1"]?.translatedText)
        assertNull("eksik id kaydirilmamali", source.bubbles["b2"]?.translatedText)
    }

    @Test
    fun `normal ceviri eski koharu full render onbellegini siler`() {
        val context = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.content.Context>()
        val cleanCache = com.example.panelceviri.data.render.KoharuCleanPageCache(context)
        cleanCache.clearAll()
        val page = java.io.File(context.cacheDir, "translate-clear.png")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertNotNull(cleanCache.putFullRendered(page.absolutePath, byteArrayOf(7, 8)))
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", page.absolutePath, 1, translated = "eski")
        val useCase = newUseCase(source, cleanPageCache = cleanCache)

        runBlocking {
            useCase.translatePage(1L, page.absolutePath, TranslationSettings.DEFAULTS)
        }

        assertNull(cleanCache.getFullRendered(page.absolutePath))
        cleanCache.clearAll()
    }

    @Test
    fun `motor yoksa ag cagrisi yapilmaz ve needsTranslator doner`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1)
        val useCase = TranslatePageUseCase(
            source = source,
            cache = InMemoryTranslationCacheStore(),
            resolver = object : TranslatorResolver {
                override suspend fun resolve(instruction: String?): ResolvedTranslator? = null
            },
            renderer = CountingRenderer(),
            traceScope = TraceScope(),
        )

        val result = useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertTrue(result.needsTranslator)
        assertEquals(0, result.translatedBubbles)
    }

    @Test
    fun `cevirisi olan sayfa ikinci cagrida motora gitmez`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1, translated = "mevcut çeviri")
        val translator = CountingTranslator()
        val useCase = newUseCase(source, translator = translator)

        val result = useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertEquals(0, translator.requestCount)
        assertEquals(0, result.translatedBubbles)
    }

    @Test
    fun `farkli sayfa hash hedef dil veya motor icin onbellek kullanilmaz`() = runBlocking {
        val source = FakeSource()
        source.bubbles["b1"] = bubble("b1", "/p1.jpg", 1)
        val cache = InMemoryTranslationCacheStore()
        val translator = CountingTranslator()
        val useCase = newUseCase(source, cache, translator)

        val modelKey = "OPENAI:test-model:profile-1"
        // Aynı metin ama farklı sayfa hash'i: bu sayfa için önbellek yoktur.
        cache.put(
            cacheKey = RoomTranslationCacheStore.cacheKey("hash-2", "tr", modelKey),
            pageHash = "hash-2",
            targetLang = "tr",
            modelKey = modelKey,
            translations = mapOf("b1" to "yanlış sayfa çevirisi"),
        )
        // Aynı hash ama farklı hedef dil/model: yine kullanılmaz.
        cache.put(
            cacheKey = RoomTranslationCacheStore.cacheKey("hash-1", "en", modelKey),
            pageHash = "hash-1",
            targetLang = "en",
            modelKey = modelKey,
            translations = mapOf("b1" to "yanlış dil çevirisi"),
        )

        val result = useCase.translatePage(1L, "/p1.jpg", TranslationSettings.DEFAULTS)

        assertFalse(result.usedCache)
        assertEquals(1, translator.requestCount)
        assertEquals("[merhaba]", source.bubbles["b1"]?.translatedText)
    }

    @Test
    fun `onbellek anahtari ayni girdilerde ayni farkli surumde farklidir`() {
        val base = RoomTranslationCacheStore.cacheKey("hash-1", "tr", "OPENAI:m:p")
        val same = RoomTranslationCacheStore.cacheKey("hash-1", "tr", "OPENAI:m:p")
        val otherVersion = RoomTranslationCacheStore.cacheKey(
            pageHash = "hash-1",
            targetLang = "tr",
            modelKey = "OPENAI:m:p",
            version = RoomTranslationCacheStore.CACHE_VERSION + "-other",
        )

        assertEquals(base, same)
        assertTrue(base != otherVersion)
    }
}
