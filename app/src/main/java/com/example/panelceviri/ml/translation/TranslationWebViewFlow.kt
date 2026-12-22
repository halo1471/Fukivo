package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.DeepLFreeRules
import com.example.panelceviri.domain.translation.GoogleTranslateDom
import com.example.panelceviri.domain.translation.TranslationWebViewKey
import com.example.panelceviri.domain.translation.TranslationWebViewPlan
import com.example.panelceviri.domain.translation.TranslationWebViewSession
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** WebView üzerinde yapılan tek çeviri isteği. */
internal data class WebViewJob(
    val text: String,
    val sourceLanguage: String,
    val targetLanguage: String,
)

/** Sıcak/soğuk akışın sonucu. */
internal sealed interface WebViewFlowResult {
    data class Success(val text: String, val plan: TranslationWebViewPlan) : WebViewFlowResult

    data class Failure(val detail: String, val blocked: Boolean) : WebViewFlowResult
}

/** Android'den bağımsız WebView sürücüsü; birim testlerinde taklit edilebilir. */
internal interface TranslationWebViewDriver {
    suspend fun loadUrl(url: String)
    suspend fun evaluate(script: String): String
}

/** DOM'dan okunan tek durum. */
internal data class WebViewDomPoll(
    val status: String,
    val text: String,
    val detail: String,
)

internal fun parseWebViewDom(raw: String): WebViewDomPoll {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return WebViewDomPoll("pending", "", "")
    val json = runCatching {
        Json.parseToJsonElement(trimmed).jsonPrimitive.content
    }.getOrDefault(trimmed)
    val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull()
        ?: return WebViewDomPoll("pending", "", "")
    return WebViewDomPoll(
        status = obj["status"]?.jsonPrimitive?.contentOrNull ?: "pending",
        text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        detail = obj["detail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )
}

/**
 * Sitenin DOM sözleşmesi. Google ve DeepL farklı seçiciler kullanır; akışın
 * geri kalanı aynıdır.
 */
internal interface WebViewSiteOps {
    val siteKey: String

    fun url(text: String, sourceLanguage: String, targetLanguage: String): String
    fun usesTextQuery(text: String): Boolean
    fun readyScript(): String
    fun inputScript(): String
    fun clearScript(): String
    fun writeScript(text: String): String
    fun outputScript(): String
    fun sanitize(raw: String): String

    /** Hedef dil kodu gibi geçici/ara değerler çeviri sayılmaz. */
    fun isTransient(text: String, targetLanguage: String): Boolean =
        text.trim().equals(targetLanguage.trim(), ignoreCase = true)

    /** Dil menüsü gibi ön hazırlık; başarısızsa hata metni döner. */
    suspend fun prepare(
        driver: TranslationWebViewDriver,
        targetLanguage: String,
        pause: suspend (Long) -> Unit,
    ): String? = null
}

internal object GoogleWebViewSiteOps : WebViewSiteOps {
    override val siteKey: String = "google"

    override fun url(text: String, sourceLanguage: String, targetLanguage: String): String =
        GoogleTranslateDom.translatorUrl(sourceLanguage, targetLanguage, text)

    override fun usesTextQuery(text: String): Boolean =
        GoogleTranslateDom.shouldUseTextQuery(text)

    override fun readyScript(): String = GoogleTranslateDom.readyScript()
    override fun inputScript(): String = GoogleTranslateDom.inputTextScript()
    override fun clearScript(): String = GoogleTranslateDom.clearScript()
    override fun writeScript(text: String): String = GoogleTranslateDom.setTextScript(text)
    override fun outputScript(): String = GoogleTranslateDom.outputScript()
    override fun sanitize(raw: String): String = GoogleTranslateDom.sanitize(raw)
}

internal object DeepLWebViewSiteOps : WebViewSiteOps {
    override val siteKey: String = "deepl"

    override fun url(text: String, sourceLanguage: String, targetLanguage: String): String =
        DeepLFreeRules.translatorUrl(sourceLanguage, targetLanguage)

    override fun usesTextQuery(text: String): Boolean = false

    override fun readyScript(): String = DeepLFreeRules.readyScript()
    override fun inputScript(): String = INPUT_SCRIPT
    override fun clearScript(): String = DeepLFreeRules.clearSourceScript()
    override fun writeScript(text: String): String = DeepLFreeRules.setTextScript(text)
    override fun outputScript(): String = DeepLFreeRules.outputScript()
    override fun sanitize(raw: String): String = raw.trim()

    override suspend fun prepare(
        driver: TranslationWebViewDriver,
        targetLanguage: String,
        pause: suspend (Long) -> Unit,
    ): String? {
        if (isTargetSelected(driver, targetLanguage)) return null
        driver.evaluate(DeepLFreeRules.openTargetLanguagePickerScript())
        repeat(PICKER_ATTEMPTS) {
            driver.evaluate(DeepLFreeRules.selectTargetLanguageScript(targetLanguage))
            pause(PICKER_POLL_MS)
            if (isTargetSelected(driver, targetLanguage)) return null
        }
        return "hedef dil $targetLanguage seçilemedi"
    }

    private suspend fun isTargetSelected(
        driver: TranslationWebViewDriver,
        targetLanguage: String,
    ): Boolean = parseWebViewDom(
        driver.evaluate(DeepLFreeRules.targetLanguageScript(targetLanguage)),
    ).status == "ok"

    private const val PICKER_ATTEMPTS = 20
    private const val PICKER_POLL_MS = 120L

    private val INPUT_SCRIPT = """
        (function(){
            var el = document.querySelector(
                '[data-testid="translator-source-input"] [contenteditable="true"]'
            );
            if (!el) return {status:'error', detail:'input-missing'};
            return {status:'ready', text: ((el.innerText || el.textContent || '') + '')};
        })();
    """.trimIndent()
}

/**
 * Sıcak WebView akışı.
 *
 * - Aynı site + dil çifti yüklüyse `loadUrl` atlanır; DOM temizlenip yeni metin
 *   yazılır ve çıktı yeniden okunur (metin önbelleği yok).
 * - `&text=` ile açılan soğuk Google sayfasında çıktı hazır gelir; stale kabul
 *   edilmez, göründüğü an 300 ms kararlılıkla döner.
 * - Çıktı 120 ms aralıkla okunur; yeni ve boş olmayan metin 300 ms sabit
 *   kalınca anında dönülür.
 */
internal class TranslationWebViewFlow(
    private val session: TranslationWebViewSession,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { System.currentTimeMillis() },
    private val pollMs: Long = 120L,
    private val stabilityMs: Long = 180L,
    private val coldReadyMs: Long = 12_000L,
    private val warmReadyMs: Long = 5_000L,
    private val coldOutputMs: Long = 15_000L,
    private val warmOutputMs: Long = 10_000L,
) {

    suspend fun translate(
        driver: TranslationWebViewDriver,
        ops: WebViewSiteOps,
        job: WebViewJob,
        allowColdRetry: Boolean = true,
    ): WebViewFlowResult {
        val key = TranslationWebViewKey(
            site = ops.siteKey,
            sourceLanguage = job.sourceLanguage,
            targetLanguage = job.targetLanguage,
        )
        val plan = session.plan(key)
        val requestedText = job.text.trim()
        val previousSource = session.lastSuccessfulSourceText?.trim()
        val previousTarget = session.lastSuccessfulTargetText
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        // Aynı kaynak metin yalnızca önceki hedef çıktı da biliniyorsa tekrar kabul edilir.
        val sameAsLast = previousSource != null &&
            previousSource == requestedText &&
            previousTarget != null

        val readyTimeout = if (plan == TranslationWebViewPlan.COLD_LOAD) {
            coldReadyMs
        } else {
            warmReadyMs
        }

        if (plan == TranslationWebViewPlan.COLD_LOAD) {
            driver.loadUrl(ops.url(job.text, job.sourceLanguage, job.targetLanguage))
            val ready = pollDom(driver, ops.readyScript(), readyTimeout)
            if (ready.status == "error") {
                session.onPageLost()
                return WebViewFlowResult.Failure(ready.detail.ifBlank { "sayfa engeli" }, true)
            }
            if (ready.status != "ready") {
                session.onPageLost()
                return WebViewFlowResult.Failure("kaynak metin alanı bulunamadı", false)
            }
        } else {
            // Sıcak oturum: sayfa yerinde mi? Dil menüsü/kutu kontrolü tek eval.
            val ready = pollDom(driver, ops.readyScript(), warmReadyMs)
            if (ready.status != "ready") {
                session.onPageLost()
                return WebViewFlowResult.Failure(
                    if (ready.status == "error") ready.detail.ifBlank { "sayfa engeli" } else {
                        "kaynak metin alanı bulunamadı"
                    },
                    ready.status == "error",
                )
            }
        }

        val prepareError = ops.prepare(driver, job.targetLanguage, pause)
        if (prepareError != null) {
            session.onPageLost()
            return WebViewFlowResult.Failure(prepareError, false)
        }

        var staleSet: Set<String> = setOfNotNull(previousTarget)
        if (plan == TranslationWebViewPlan.COLD_LOAD && ops.usesTextQuery(job.text)) {
            // Metin URL ile geldi; hazır gelen çıktı stale değildir.
            val current = readOnce(driver, ops.inputScript())
            if (current.status == "error" || current.text.isBlank()) {
                val set = readOnce(driver, ops.writeScript(job.text))
                if (set.status == "error") {
                    session.onPageLost()
                    return WebViewFlowResult.Failure(
                        "metin yazılamadı (${set.detail.ifBlank { "input-missing" }})",
                        false,
                    )
                }
            }
        } else {
            val current = readOnce(driver, ops.outputScript())
            if (current.status == "error") {
                session.onPageLost()
                return WebViewFlowResult.Failure(
                    current.detail.ifBlank { "sayfa engeli" },
                    true,
                )
            }
            val initialDomText = ops.sanitize(current.text).trim().takeIf { it.isNotBlank() }
            staleSet = setOfNotNull(initialDomText, previousTarget)

            val cleared = readOnce(driver, ops.clearScript())
            if (cleared.status == "error") {
                session.onPageLost()
                return WebViewFlowResult.Failure(
                    "kaynak kutu temizlenemedi (${cleared.detail.ifBlank { "input-missing" }})",
                    false,
                )
            }
            val written = readOnce(driver, ops.writeScript(job.text))
            if (written.status == "error") {
                session.onPageLost()
                return WebViewFlowResult.Failure(
                    "metin yazılamadı (${written.detail.ifBlank { "input-missing" }})",
                    false,
                )
            }
            if (!waitForInputText(driver, ops, requestedText, warmReadyMs)) {
                session.onPageLost()
                return WebViewFlowResult.Failure(
                    "kaynak metin enjeksiyonu doğrulanamadı",
                    false,
                )
            }
        }

        val timeout = if (plan == TranslationWebViewPlan.COLD_LOAD) coldOutputMs else warmOutputMs
        val deadline = now() + timeout
        var lastText = ""
        var lastChangeAt = now()
        var lastStatus = "pending"
        var stableReads = 0
        var sawBlank = false

        while (now() <= deadline) {
            val poll = readOnce(driver, ops.outputScript())
            lastStatus = poll.status
            if (poll.status == "error") {
                session.onPageLost()
                return WebViewFlowResult.Failure(poll.detail.ifBlank { "sayfa engeli" }, true)
            }

            val text = ops.sanitize(poll.text).trim()
            if (text.isBlank()) {
                sawBlank = true
                lastText = ""
                lastChangeAt = now()
                stableReads = 0
            } else {
                if (text != lastText) {
                    lastText = text
                    lastChangeAt = now()
                    stableReads = 1
                } else {
                    stableReads++
                }
                val stableFor = now() - lastChangeAt
                val transient = ops.isTransient(text, job.targetLanguage)
                val fresh = if (sameAsLast) {
                    text == previousTarget || text !in staleSet
                } else {
                    text != requestedText && text !in staleSet
                }
                val transitioned = sameAsLast || sawBlank || text !in staleSet
                if (!transient && fresh && transitioned && stableReads >= 2 && stableFor >= stabilityMs) {
                    session.onSuccess(key, requestedText, text)
                    return WebViewFlowResult.Success(text, plan)
                }
            }
            pause(pollMs)
        }

        // Hedef kutu bayat değerde takıldı: oturumu geçersizleştirip bir kez
        // soğuk yükleme dene (sawBlank olsa bile bayat metin kabul edilmez).
        if (allowColdRetry && !sameAsLast && staleSet.isNotEmpty() && lastText in staleSet) {
            session.onPageLost()
            return translate(driver, ops, job, allowColdRetry = false)
        }
        session.onPageLost()
        return WebViewFlowResult.Failure(
            "çeviri çıktısı ${timeout / 1000} sn içinde gelmedi (son durum: $lastStatus)",
            false,
        )
    }

    /** Giriş kutusuna istenen metnin gerçekten yazıldığını doğrular (eski DOM yarışını keser). */
    private suspend fun waitForInputText(
        driver: TranslationWebViewDriver,
        ops: WebViewSiteOps,
        expected: String,
        timeoutMs: Long,
    ): Boolean {
        val deadline = now() + timeoutMs
        val normalizedExpected = expected.filterNot { it.isWhitespace() }
        while (now() <= deadline) {
            val poll = readOnce(driver, ops.inputScript())
            if (poll.status == "error") return false
            if (poll.status == "ready" &&
                poll.text.filterNot { it.isWhitespace() } == normalizedExpected
            ) {
                return true
            }
            pause(pollMs)
        }
        return false
    }

    private suspend fun pollDom(
        driver: TranslationWebViewDriver,
        script: String,
        timeoutMs: Long,
    ): WebViewDomPoll {
        val deadline = now() + timeoutMs
        var last = WebViewDomPoll("pending", "", "")
        while (now() <= deadline) {
            last = readOnce(driver, script)
            if (last.status == "ready" || last.status == "error") return last
            pause(pollMs)
        }
        return last
    }

    private suspend fun readOnce(
        driver: TranslationWebViewDriver,
        script: String,
    ): WebViewDomPoll = parseWebViewDom(driver.evaluate(script))
}
