package com.example.panelceviri.data.translation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.panelceviri.domain.analysis.BoundaryTextSplitter
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.data.analysis.TraceScope
import com.example.panelceviri.data.analysis.TraceSession
import com.example.panelceviri.domain.render.RenderEligibility
import com.example.panelceviri.domain.translation.BubbleImagePolicy
import com.example.panelceviri.domain.translation.SfxPolicy
import com.example.panelceviri.domain.translation.TranslationBubble
import com.example.panelceviri.domain.translation.TranslationImage
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.domain.translation.TranslationInputPreprocessor
import com.example.panelceviri.ml.render.CropBitmaps
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** LLM beklenirken ön-ısıtılacak en fazla baloncuk (bellek güvenliği). */
private const val PREWARM_LIMIT = 8

/** Tek sayfa çevirisinin sonucu. [needsTranslator] true ise ağ çağrısı yapılmadı. */
data class PageTranslationResult(
    val pagePath: String,
    val translatedBubbles: Int = 0,
    val translatedStitches: Int = 0,
    val usedCache: Boolean = false,
    val needsTranslator: Boolean = false,
    val renderedPatches: Int = 0,
    val error: String? = null,
)

/**
 * Uçtan uca sayfa çevirisi (10-c).
 *
 * Sıra: filtre (ignored/SFX/elle) → çeviri önbelleği → tek istekte toplu çeviri
 * → birleşik (stitched) metin → yerel inpaint + yerleştirme. Önbellek isabetinde
 * veya çevrilecek baloncuk kalmadığında motora **hiç** çağrı yapılmaz; yalnız
 * yerel render koşar (#46). Elle düzenlenmiş çeviri asla ezilmez.
 */
@Singleton
class TranslatePageUseCase @Inject constructor(
    private val source: PageTranslationSource,
    private val cache: TranslationCacheStore,
    private val resolver: TranslatorResolver,
    private val renderer: TranslationRenderer,
    private val traceScope: TraceScope,
    private val koharuCleanPageCache: com.example.panelceviri.data.render.KoharuCleanPageCache? = null,
    private val localStageProgressStore:
        com.example.panelceviri.data.analysis.LocalStageProgressStore? = null,
) {

    /**
     * Önbellek anahtarı: bölüm + sayfa yolu + sayfa hash'i + hedef dil + motor
     * kimliği yanında aktif profil ayarları (temperature/topP/maxTokens), sistem
     * istemi hash'i, çeviri modu, SFX ayarı ve seri sözlüğü hash'ini içerir.
     * Bölüm ve sayfa yolu anahtara girer: farklı seriler aynı sayfa hash'ine
     * (ör. aynı görsel) sahip olsa bile çeviriler asla paylaşılmaz.
     */
    internal fun cacheKeyFor(
        chapterId: Long,
        pagePath: String,
        pageHash: String,
        settings: TranslationSettings,
        glossary: Map<String, String>,
        resolved: ResolvedTranslator,
    ): String {
        val profile = resolved.profile
        val glossaryRaw = glossary.entries
            .sortedBy { it.key }
            .joinToString("\n") { "${it.key}=${it.value}" }
        val fingerprint = listOf(
            "chapter=$chapterId",
            "page=$pagePath",
            profile.id,
            profile.model,
            profile.temperature.toString(),
            profile.topP.toString(),
            profile.maxTokens?.toString() ?: "-",
            sha256Hex(profile.systemPrompt),
            settings.mode.name,
            settings.translateSfx.toString(),
            settings.replaceSfx.toString(),
            settings.translateFreeText.toString(),
            settings.sourceLanguage,
            sha256Hex(glossaryRaw),
        ).joinToString("|")
        return RoomTranslationCacheStore.cacheKey(
            pageHash = pageHash,
            targetLang = settings.targetLanguage,
            modelKey = resolved.modelKey,
            fingerprint = fingerprint,
        )
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    suspend fun translatePage(
        chapterId: Long,
        pagePath: String,
        settings: TranslationSettings,
        glossary: Map<String, String> = emptyMap(),
        force: Boolean = false,
        pageIndexHint: Int = 0,
    ): PageTranslationResult {
        // Normal "Çevir" telefon içi motor + yerel render kullanır: eski Koharu
        // tam-sayfa PNG'si yeni çevirinin üstüne binmesin. Yalnız bu sayfanın
        // PNG'si silinir; analyze/translate işaretleri korunur.
        koharuCleanPageCache?.deleteFullRenderedForPages(listOf(pagePath))
        val page = source.page(chapterId, pagePath)
            ?: source.transientPage(pagePath, pageIndexHint)
        // Baloncuk yoksa algılama + OCR (yerel). analyze işareti varsa (Koharu
        // detect+recognize dahil) sayfa yeniden analiz edilmez.
        val analyzeDone = localStageProgressStore?.isDone(
            pagePath,
            com.example.panelceviri.data.analysis.LocalStageProgressStore.STAGE_ANALYZE,
        ) == true
        if (source.bubbles(pagePath).isEmpty() && !analyzeDone) {
            try {
                source.ensureAnalyzed(chapterId, pagePath, page.pageIndex)
            } catch (cancellation: kotlin.coroutines.cancellation.CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Analiz başarısızsa mevcut akış baloncuk listesiyle devam eder.
            }
        }
        val bubbles = source.bubbles(pagePath)
        val chapterStitches = source.stitches(chapterId)
        val pageStitches = chapterStitches.filter { stitch ->
            stitch.parts.any { it.pagePath == pagePath }
        }

        val resolved = runCatching { resolver.resolve() }.getOrNull()
        val stitchPartIds = chapterStitches
            .flatMap { stitch -> stitch.parts.map { it.bubbleId } }
            .toSet()
        val trace = traceScope.current ?: TraceSession.NOOP
        val bubbleTargets = bubbles.filter { bubble ->
            val eligible = !bubble.isIgnored &&
                bubble.id !in stitchPartIds &&
                !bubble.isTranslationManual &&
                bubble.translateOverride.isNullOrBlank() &&
                (force || bubble.translatedText.isNullOrBlank()) &&
                (settings.translateSfx || bubble.effectiveType != BubbleType.SFX) &&
                (settings.translateFreeText || bubble.effectiveType != BubbleType.FREE_TEXT)
            if (trace.enabled) {
                trace.event(
                    bubble.pageIndex + 1,
                    "translate_target",
                    traceId = "p${bubble.pageIndex + 1}-${bubble.id.take(10)}",
                    fields = mapOf(
                        "bubbleId" to bubble.id,
                        "box" to bubble.box,
                        "effectiveType" to bubble.effectiveType.name,
                        "isIgnored" to bubble.isIgnored,
                        "isStitchPart" to (bubble.id in stitchPartIds),
                        "isTranslationManual" to bubble.isTranslationManual,
                        "hasTranslateOverride" to !bubble.translateOverride.isNullOrBlank(),
                        "hasTranslatedText" to !bubble.translatedText.isNullOrBlank(),
                        "force" to force,
                        "translateSfx" to settings.translateSfx,
                        "translateFreeText" to settings.translateFreeText,
                        "targeted" to eligible,
                        "reason" to when {
                            bubble.isIgnored -> "ignored"
                            bubble.id in stitchPartIds -> "stitch_part"
                            bubble.isTranslationManual -> "translation_manual"
                            !bubble.translateOverride.isNullOrBlank() -> "translate_override"
                            !(force || bubble.translatedText.isNullOrBlank()) -> "already_translated"
                            !(settings.translateSfx || bubble.effectiveType != BubbleType.SFX) -> "sfx_disabled"
                            !(settings.translateFreeText || bubble.effectiveType != BubbleType.FREE_TEXT) -> "free_text_disabled"
                            else -> null
                        },
                    ),
                )
            }
            eligible
        }
        val stitchTargets = pageStitches.filter { stitch ->
            !stitch.isTranslationManual &&
                !stitch.combinedOcrText.isNullOrBlank() &&
                (force || stitch.translatedText.isNullOrBlank())
        }

        var usedCache = false
        var translatedBubbles = 0
        var translatedStitches = 0
        var needsTranslator = false
        val cacheKey = resolved?.let {
            cacheKeyFor(page.chapterId, page.pagePath, page.pageHash, settings, glossary, it)
        }

        val pendingBubbles = mutableListOf<DetectedBubble>()
        val pendingStitches = mutableListOf<StitchedBubble>()

        if (cacheKey != null && (bubbleTargets.isNotEmpty() || stitchTargets.isNotEmpty())) {
            val cached = cache.get(cacheKey)
            if (cached != null) {
                usedCache = true
                for (bubble in bubbleTargets) {
                    val text = cached.translations[bubble.id]?.takeIf { it.isNotBlank() } ?: continue
                    // Önbellek eski sürümden kalmış olabilir; temizleme yine uygulanır.
                    val cleaned = TranslationInputPreprocessor.cleanupResponse(
                        text, glossary, settings.targetLanguage,
                    )
                    if (cleaned.isBlank()) continue
                    if (applyBubbleTranslation(bubble.id, pagePath, cleaned)) translatedBubbles += 1
                }
                for (stitch in stitchTargets) {
                    val text = cached.translations[stitchKey(stitch)]?.takeIf { it.isNotBlank() }
                        ?: continue
                    val cleaned = TranslationInputPreprocessor.cleanupResponse(
                        text, glossary, settings.targetLanguage,
                    )
                    if (cleaned.isBlank()) continue
                    if (applyStitchTranslation(stitch.groupId, chapterId, cleaned)) translatedStitches += 1
                }
            }
        }

        // Önbellekten gelmeyen hedefler motora gider.
        for (bubble in bubbleTargets) {
            val fresh = source.bubble(bubble.id) ?: bubble
            if (!fresh.isTranslationManual && fresh.translatedText.isNullOrBlank()) {
                pendingBubbles += fresh
            }
        }
        for (stitch in stitchTargets) {
            val fresh = source.stitches(chapterId).firstOrNull { it.groupId == stitch.groupId } ?: stitch
            if (!fresh.isTranslationManual && fresh.translatedText.isNullOrBlank()) {
                pendingStitches += fresh
            }
        }

        if (pendingBubbles.isNotEmpty() || pendingStitches.isNotEmpty()) {
            if (resolved == null) {
                needsTranslator = true
            } else {
                // LLM ağ yanıtı beklenirken uygun baloncukların inpaint'ini önden ısıt;
                // renderPage sırasında Inpainter önbelleği anında döner. İptalde
                // coroutineScope prewarm'ı da iptal eder (CancellationException yutulmaz).
                val outcome = coroutineScope {
                    val prewarm = launch(Dispatchers.Default) {
                        prewarmInpaint(pendingBubbles, settings)
                    }
                    val translated = translateWithEngine(
                        chapterId = chapterId,
                        page = page,
                        settings = settings,
                        glossary = glossary,
                        resolved = resolved,
                        bubbles = pendingBubbles,
                        stitches = pendingStitches,
                    )
                    prewarm.join()
                    translated
                }
                translatedBubbles += outcome.first
                translatedStitches += outcome.second
                if (outcome.first > 0 || outcome.second > 0) {
                    val all = collectTranslations(chapterId, pagePath, pageStitches)
                    if (all.isNotEmpty()) {
                        cache.put(
                            cacheKey = cacheKey
                                ?: cacheKeyFor(
                                    page.chapterId,
                                    page.pagePath,
                                    page.pageHash,
                                    settings,
                                    glossary,
                                    resolved,
                                ),
                            pageHash = page.pageHash,
                            targetLang = settings.targetLanguage,
                            modelKey = resolved.modelKey,
                            translations = all,
                        )
                    }
                }
            }
        }

        val rendered = renderPage(chapterId, pagePath, settings)
        if (!needsTranslator) {
            localStageProgressStore?.markDone(
                pagePath,
                com.example.panelceviri.data.analysis.LocalStageProgressStore.STAGE_TRANSLATE,
            )
        }

        return PageTranslationResult(
            pagePath = pagePath,
            translatedBubbles = translatedBubbles,
            translatedStitches = translatedStitches,
            usedCache = usedCache,
            needsTranslator = needsTranslator,
            renderedPatches = rendered,
        )
    }

    /**
     * Kullanıcının tek baloncuk için istediği yeniden çeviri. [shorten] true ise
     * geçici profile "kısa tut" yönergesi eklenir. Elle çeviri bayrağı korunur.
     */
    suspend fun retranslateBubble(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        glossary: Map<String, String> = emptyMap(),
        shorten: Boolean = false,
    ): String? {
        val text = bubble.translateOverride ?: bubble.ocrText ?: return null
        if (text.isBlank()) return null
        val instruction = if (shorten) SHORTEN_INSTRUCTION else null
        val resolved = resolver.resolve(instruction) ?: return null
        val request = TranslationRequest(
            bubbles = listOf(
                TranslationBubble(
                    id = 0,
                    text = text,
                    isSfx = bubble.effectiveType == BubbleType.SFX,
                    ocrConfidence = bubble.ocrConfidence ?: 1f,
                ),
            ),
            sourceLanguage = settings.sourceLanguage,
            targetLanguage = settings.targetLanguage,
            previousLines = bubble.chapterId?.let { chapterId ->
                source.previousTranslatedLines(chapterId, bubble.pageIndex, 5)
            }.orEmpty(),
            glossary = glossary,
            seriesTitle = bubble.chapterId?.let { source.chapter(it)?.title },
            includeSfx = true,
        )
        val result = resolved.translator.translate(request)
        val translated = result.bubbles.firstOrNull()?.text
            ?.let { TranslationInputPreprocessor.cleanupResponse(it, glossary, settings.targetLanguage) }
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val fresh = source.bubble(bubble.id) ?: bubble
        source.saveBubble(fresh.copy(translatedText = translated, isTranslationManual = false))
        return translated
    }

    private suspend fun translateWithEngine(
        chapterId: Long,
        page: TranslationPageContext,
        settings: TranslationSettings,
        glossary: Map<String, String>,
        resolved: ResolvedTranslator,
        bubbles: List<DetectedBubble>,
        stitches: List<StitchedBubble>,
    ): Pair<Int, Int> {
        val requestBubbles = mutableListOf<TranslationBubble>()
        val bubbleById = mutableMapOf<Int, DetectedBubble>()
        var id = 0
        val trace = traceScope.current ?: TraceSession.NOOP
        for (bubble in bubbles) {
            val raw = bubble.translateOverride ?: bubble.ocrText
            if (raw.isNullOrBlank()) {
                if (trace.enabled) {
                    trace.event(
                        bubble.pageIndex + 1,
                        "translation_input_skipped",
                        traceId = "p${bubble.pageIndex + 1}-${bubble.id.take(10)}",
                        fields = mapOf("bubbleId" to bubble.id, "reason" to "no_text"),
                    )
                }
                continue
            }
            val preprocessed = TranslationInputPreprocessor.preprocess(raw, glossary)
            val image = croppedImage(bubble, settings, resolved.translator.supportsVision)
            if (trace.enabled) {
                trace.event(
                    bubble.pageIndex + 1,
                    "translation_input",
                    traceId = "p${bubble.pageIndex + 1}-${bubble.id.take(10)}",
                    fields = mapOf(
                        "bubbleId" to bubble.id,
                        "ocrText" to bubble.ocrText,
                        "ocrRawText" to bubble.ocrRawText,
                        "translateOverride" to bubble.translateOverride,
                        "rawUsed" to raw,
                        "preprocessed" to preprocessed,
                        "changedByPreprocess" to (preprocessed != raw),
                        "isSfx" to (bubble.effectiveType == BubbleType.SFX),
                        "effectiveType" to bubble.effectiveType.name,
                        "ocrConfidence" to bubble.ocrConfidence,
                        "imageAttached" to (image != null),
                    ),
                )
            }
            requestBubbles += TranslationBubble(
                id = id,
                text = preprocessed,
                isSfx = bubble.effectiveType == BubbleType.SFX,
                ocrConfidence = bubble.ocrConfidence ?: 1f,
                croppedImage = image,
            )
            bubbleById[id] = bubble
            id += 1
        }
        val stitchById = mutableMapOf<Int, StitchedBubble>()
        for (stitch in stitches) {
            val raw = stitch.combinedOcrText ?: continue
            if (raw.isBlank()) continue
            val preprocessed = TranslationInputPreprocessor.preprocess(raw, glossary)
            if (trace.enabled) {
                trace.event(
                    stitch.parts.firstOrNull()?.pageIndex?.plus(1) ?: 0,
                    "translation_input_stitch",
                    fields = mapOf(
                        "groupId" to stitch.groupId,
                        "combinedOcrText" to stitch.combinedOcrText,
                        "ocrRawText" to stitch.ocrRawText,
                        "translatedText" to stitch.translatedText,
                        "preprocessed" to preprocessed,
                        "changedByPreprocess" to (preprocessed != raw),
                    ),
                )
            }
            requestBubbles += TranslationBubble(
                id = id,
                text = preprocessed,
                isSfx = false,
            )
            stitchById[id] = stitch
            id += 1
        }
        if (requestBubbles.isEmpty()) return 0 to 0

        val sanitized = SfxPolicy.filter(
            requestBubbles.map {
                BubbleImagePolicy.sanitize(it, settings, resolved.translator.supportsVision)
            },
            settings,
        )
        if (sanitized.isEmpty()) return 0 to 0
        val request = TranslationRequest(
            bubbles = sanitized,
            sourceLanguage = settings.sourceLanguage,
            targetLanguage = settings.targetLanguage,
            previousLines = source.previousTranslatedLines(chapterId, page.pageIndex, 5),
            glossary = glossary,
            seriesTitle = page.chapterTitle,
            includeSfx = settings.translateSfx,
        )
        val result = resolved.translator.translate(request)
        var appliedBubbles = 0
        var appliedStitches = 0
        // Ayn� id ikinci kez gelirse ilk yan�t kazan�r; bilinmeyen id yok say�l�r.
        // B�ylece eksik/tekrarl� JSON yan�t� ba�ka baloncu�a metin kayd�rmaz.
        val appliedResponseIds = mutableSetOf<Int>()
        for (item in result.bubbles) {
            if (!appliedResponseIds.add(item.id)) continue
            val text = TranslationInputPreprocessor.cleanupResponse(
                item.text, glossary, settings.targetLanguage,
            )
            if (text.isBlank()) continue
            bubbleById[item.id]?.let { bubble ->
                if (applyBubbleTranslation(bubble.id, bubble.pagePath, text)) appliedBubbles += 1
            }
            stitchById[item.id]?.let { stitch ->
                if (applyStitchTranslation(stitch.groupId, chapterId, text)) appliedStitches += 1
            }
            if (trace.enabled) {
                val bubble = bubbleById[item.id]
                trace.event(
                    bubble?.pageIndex?.plus(1) ?: 0,
                    "translation_response",
                    traceId = bubble?.let { "p${it.pageIndex + 1}-${it.id.take(10)}" },
                    fields = mapOf(
                        "requestId" to item.id,
                        "bubbleId" to bubble?.id,
                        "stitchGroupId" to stitchById[item.id]?.groupId,
                        "rawResponse" to item.text,
                        "cleanedResponse" to text,
                    ),
                )
            }
        }
        return appliedBubbles to appliedStitches
    }

    private suspend fun applyBubbleTranslation(
        bubbleId: String,
        expectedPagePath: String?,
        text: String,
    ): Boolean {
        val fresh = source.bubble(bubbleId) ?: return false
        // Kimlik çakışması savunması: yanlış sayfadaki baloncuğa asla yazma.
        if (expectedPagePath != null && fresh.pagePath != expectedPagePath) return false
        if (fresh.isTranslationManual) return false
        source.saveBubble(fresh.copy(translatedText = text))
        return true
    }

    private suspend fun applyStitchTranslation(
        groupId: String,
        expectedChapterId: Long?,
        text: String,
    ): Boolean {
        val fresh = source.stitch(groupId) ?: return false
        if (expectedChapterId != null && fresh.chapterId != expectedChapterId) return false
        if (fresh.isTranslationManual) return false
        source.saveStitch(fresh.copy(translatedText = text))
        return true
    }

    private suspend fun collectTranslations(
        chapterId: Long,
        pagePath: String,
        pageStitches: List<StitchedBubble>,
    ): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (bubble in source.bubbles(pagePath)) {
            val text = bubble.translatedText?.takeIf { it.isNotBlank() } ?: continue
            map[bubble.id] = text
        }
        for (stitch in source.stitches(chapterId)) {
            if (stitch.parts.none { it.pagePath == pagePath }) continue
            val text = stitch.translatedText?.takeIf { it.isNotBlank() } ?: continue
            map[stitchKey(stitch)] = text
        }
        pageStitches.forEach { stitch ->
            val text = stitch.translatedText?.takeIf { it.isNotBlank() } ?: return@forEach
            map.putIfAbsent(stitchKey(stitch), text)
        }
        return map
    }

    /** Yerel render: ağ çağrısı yok. Dönen değer üretilen yama sayısıdır. */
    /**
     * LLM ağ yanıtı beklenirken ilk [PREWARM_LIMIT] uygun baloncuğun inpaint'ini
     * paralel ısıtır. Tek baloncuk hatası yutulur; iptal yutulmaz.
     */
    private suspend fun prewarmInpaint(
        bubbles: List<DetectedBubble>,
        settings: TranslationSettings,
    ) = coroutineScope {
        bubbles.asSequence()
            .filter {
                RenderEligibility.isEligible(
                    it,
                    settings.translateSfx,
                    settings.replaceSfx,
                    settings.translateFreeText,
                )
            }
            .take(PREWARM_LIMIT)
            .forEach { bubble ->
                launch {
                    try {
                        renderer.prewarm(bubble, settings)
                    } catch (cancellation: kotlinx.coroutines.CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        // Ön-ısıtma en iyi çaba: hata gerçek render'ı etkilemez.
                    }
                }
            }
    }

    private suspend fun renderPage(
        chapterId: Long,
        pagePath: String,
        settings: TranslationSettings,
    ): Int {
        var produced = 0
        val allStitches = source.stitches(chapterId)
        val coveredBubbleIds = allStitches
            .flatMap { stitch -> stitch.parts.map { it.bubbleId } }
            .toSet()
        val bubbles = source.bubbles(pagePath)
        for (bubble in bubbles) {
            if (bubble.id in coveredBubbleIds) continue
            if (!RenderEligibility.isEligible(
                    bubble,
                    settings.translateSfx,
                    settings.replaceSfx,
                    settings.translateFreeText,
                )
            ) {
                continue
            }
            if (!RenderEligibility.hasDisplayText(bubble) && bubble.translatedText.isNullOrBlank()) {
                continue
            }
            if (renderer.renderBubble(bubble, settings) != null) produced += 1
        }
        val stitches = allStitches.filter { stitch ->
            stitch.parts.any { it.pagePath == pagePath }
        }
        // Aynı parçayı taşıyan çakışan ikinci grup metni ikinci kez çizmesin.
        val claimedPartIds = mutableSetOf<String>()
        for (stitch in stitches) {
            val pagePartIds = stitch.parts
                .filter { it.pagePath == pagePath }.map { it.bubbleId }
            if (pagePartIds.any { it in claimedPartIds }) continue
            claimedPartIds += pagePartIds
            val combined = stitch.translatedText?.takeIf { it.isNotBlank() } ?: continue
            // Temizleme, kenara uzatılmış parça kutuları ve kenar bayraklarıyla yapılır.
            val parts = stitch.parts.mapIndexedNotNull { index, part ->
                val bubble = source.bubble(part.bubbleId) ?: return@mapIndexedNotNull null
                bubble.withBox(part.box).copy(
                    touchesTop = bubble.touchesTop || part.box.top == 0 ||
                        index == stitch.parts.lastIndex,
                    touchesBottom = bubble.touchesBottom || index == 0,
                )
            }
            if (parts.isEmpty()) continue
            val weights = parts.map { it.box.area.toFloat().coerceAtLeast(1f) }
            val texts = BoundaryTextSplitter.split(combined, weights)
            produced += renderer.renderStitchParts(parts, texts, settings, stitch.groupId).size
        }
        return produced
    }

    private suspend fun croppedImage(
        bubble: DetectedBubble,
        settings: TranslationSettings,
        supportsVision: Boolean,
    ): TranslationImage? = withContext(Dispatchers.Default) {
        if (!supportsVision ||
            !settings.imageSendingEnabled ||
            !settings.imageSendingConsent ||
            settings.mode == com.example.panelceviri.domain.translation.TranslationMode.TEXT_ONLY
        ) {
            return@withContext null
        }
        if (settings.mode == com.example.panelceviri.domain.translation.TranslationMode.AUTO_FALLBACK &&
            (bubble.ocrConfidence ?: 0f) >= BubbleImagePolicy.AUTO_FALLBACK_CONFIDENCE
        ) {
            return@withContext null
        }
        val crop: Bitmap = CropBitmaps.decodeCrop(bubble.pagePath, bubble.box) ?: return@withContext null
        try {
            val scaled = scaleToLongEdge(crop, BubbleImagePolicy.MAX_LONG_EDGE)
            try {
                val stream = ByteArrayOutputStream()
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, BubbleImagePolicy.JPEG_QUALITY, stream)) {
                    return@withContext null
                }
                TranslationImage(
                    bytes = stream.toByteArray(),
                    width = scaled.width,
                    height = scaled.height,
                )
            } finally {
                if (scaled !== crop) scaled.recycle()
            }
        } finally {
            crop.recycle()
        }
    }

    private fun scaleToLongEdge(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    private fun stitchKey(stitch: StitchedBubble): String = "stitch:${stitch.groupId}"

    private companion object {
        const val SHORTEN_INSTRUCTION =
            "Çeviriyi baloncuk alanına sığacak kadar kısa tut; anlamı koru."
    }
}
