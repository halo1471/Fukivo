package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.TranslationWebViewKey
import com.example.panelceviri.domain.translation.TranslationWebViewPlan
import com.example.panelceviri.domain.translation.TranslationWebViewSession
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationWebViewFlowTest {

    private var nowMs = 0L

    private fun session() = TranslationWebViewSession(clock = { nowMs })

    private fun flow(session: TranslationWebViewSession) = TranslationWebViewFlow(
        session = session,
        pause = { nowMs += it },
        now = { nowMs },
        pollMs = 120L,
        stabilityMs = 300L,
        coldOutputMs = 15_000L,
        warmOutputMs = 10_000L,
    )

    @Test
    fun `url text parametresiyle gelen cikti stale olmadan hemen doner`() = runBlocking {
        nowMs = 0
        val session = session()
        val ops = FakeOps(textQuery = true)
        val driver = FakeDriver(
            outputProvider = { "Nasılsın?" },
            input = "Hello, how are you?",
        )

        val result = flow(session).translate(
            driver,
            ops,
            WebViewJob("Hello, how are you?", "en", "tr"),
        )

        assertTrue(result is WebViewFlowResult.Success)
        result as WebViewFlowResult.Success
        assertEquals("Nasılsın?", result.text)
        assertEquals(TranslationWebViewPlan.COLD_LOAD, result.plan)
        assertEquals(1, driver.loadedUrls.size)
        assertFalse(driver.evaluations.contains("clear"))
        assertFalse(driver.evaluations.any { it.startsWith("write:") })
        assertTrue("hazır çıktı 1 sn içinde dönmeliydi: ${nowMs}ms", nowMs < 1_000L)
    }

    @Test
    fun `ayni anahtar ikinci cagrida loadUrl atlanir ve dom yeniden yazilir`() = runBlocking {
        nowMs = 0
        val session = session()
        val ops = FakeOps(textQuery = false)
        var output = "İlk"
        val driver = FakeDriver(outputProvider = { output }, input = "")
        driver.onWrite = { output = "Birinci: $it" }
        val flow = flow(session)

        val first = flow.translate(driver, ops, WebViewJob("Birinci", "en", "tr"))
        assertEquals("Birinci: Birinci", (first as WebViewFlowResult.Success).text)
        assertEquals(1, driver.loadedUrls.size)

        driver.onWrite = { output = "İkinci: $it" }
        val second = flow.translate(driver, ops, WebViewJob("İkinci", "en", "tr"))
        second as WebViewFlowResult.Success
        assertEquals("İkinci: İkinci", second.text)

        assertEquals(TranslationWebViewPlan.WARM, second.plan)
        assertEquals(1, driver.loadedUrls.size)
        assertEquals(2, driver.evaluations.count { it == "clear" })
        assertEquals(2, driver.evaluations.count { it.startsWith("write:") })
    }

    @Test
    fun `ayni metin tekrar istendiginde dom degeri kabul edilir`() = runBlocking {
        nowMs = 0
        val session = session()
        session.onSuccess(TranslationWebViewKey("google", "en", "tr"), "Aynı", "Aynı")
        val driver = FakeDriver(outputProvider = { "Aynı" }, input = "")

        val result = flow(session).translate(
            driver,
            FakeOps(textQuery = false),
            WebViewJob("Aynı", "en", "tr"),
        )

        assertEquals("Aynı", (result as WebViewFlowResult.Success).text)
        assertEquals(0, driver.loadedUrls.size)
        // DOM yine de temizlenip yeniden yazılır (önbellek yok).
        assertEquals(1, driver.evaluations.count { it == "clear" })
        assertEquals(1, driver.evaluations.count { it.startsWith("write:") })
        assertTrue("kararlılık sonrası dönmeliydi: ${nowMs}ms", nowMs < 2_000L)
    }

    @Test
    fun `bos stale sonrasi gec gelen eski ceviri kabul edilmez`() = runBlocking {
        nowMs = 0
        val session = session()
        val key = TranslationWebViewKey("deepl", "auto", "tr")
        session.onSuccess(
            key,
            "I JUST FINISHED COOKING! ARE YOU HUNGRY?",
            "Yemeği az önce pişirdim! Acıkmış mısın?",
        )
        var written = false
        var pollsAfterWrite = 0
        lateinit var driver: FakeDriver
        driver = FakeDriver(
            outputProvider = {
                if (!written) {
                    ""
                } else {
                    pollsAfterWrite++
                    if (pollsAfterWrite <= 4) {
                        "Yemeği az önce pişirdim! Acıkmış mısın?"
                    } else {
                        "Öyleyse nasıl bu kadar kolay başarılı olmasına izin verebilirim?"
                    }
                }
            },
            input = "",
        )
        driver.onWrite = { written = true }

        val result = flow(session).translate(
            driver,
            FakeOps(textQuery = false, siteKey = "deepl"),
            WebViewJob("IN THAT CASE, HOW CAN I LET HIM SUCCEED SO EASILY?", "auto", "tr"),
        )

        assertTrue(result is WebViewFlowResult.Success)
        result as WebViewFlowResult.Success
        assertEquals(
            "Öyleyse nasıl bu kadar kolay başarılı olmasına izin verebilirim?",
            result.text,
        )
        assertTrue("eski çeviri reddedilip yeni çeviri beklenmeli: $pollsAfterWrite", pollsAfterWrite > 4)
        assertEquals(
            "Öyleyse nasıl bu kadar kolay başarılı olmasına izin verebilirim?",
            session.lastSuccessfulTargetText,
        )
    }

    @Test
    fun `farkli metinde bayat cikti kabul edilmez`() = runBlocking {
        nowMs = 0
        val session = session()
        val key = TranslationWebViewKey("google", "en", "tr")
        session.onSuccess(key, "Eski metin")
        // Hedef kutu eski çeviride takılı kaldı; yeni metin hiç gelmedi.
        val driver = FakeDriver(outputProvider = { "Eski çeviri" }, input = "")

        val result = flow(session).translate(
            driver,
            FakeOps(textQuery = false),
            WebViewJob("Yeni metin", "en", "tr"),
        )

        assertTrue(result is WebViewFlowResult.Failure)
        result as WebViewFlowResult.Failure
        assertFalse(result.blocked)
        // Bayat çıktı reddedilir, bir kez soğuk yükleme denenir; o da zaman aşımına uğrar.
        assertTrue(result.detail.contains("15 sn"))
        // Bayat değer dönmek yerine zaman aşımına düşer ve sayfa kaybolur.
        assertEquals(TranslationWebViewPlan.COLD_LOAD, session.plan(key))
    }

    @Test
    fun `farkli kaynakta bosalma sonrasi eski cikti reddedilir ve soguk yeniden yuklenir`() = runBlocking {
        nowMs = 0
        val session = session()
        val key = TranslationWebViewKey("google", "en", "tr")
        session.onSuccess(key, "Önceki metin")
        var reads = 0
        var written = false
        lateinit var driver: FakeDriver
        driver = FakeDriver(
            outputProvider = {
                if (driver.loadedUrls.isEmpty() || !written) {
                    reads++
                    // Hedef kutu bir an boşalır, sonra eski çeviri geri gelir.
                    if (reads == 3) "" else "Eski çeviri"
                } else {
                    "Yeni çeviri"
                }
            },
            input = "",
        )
        driver.onWrite = { if (driver.loadedUrls.isNotEmpty()) written = true }

        val result = flow(session).translate(
            driver,
            FakeOps(textQuery = false),
            WebViewJob("Yeni metin", "en", "tr"),
        )

        assertEquals("Yeni çeviri", (result as WebViewFlowResult.Success).text)
        assertEquals("bayat çıktı soğuk yeniden yüklemeye yol açmalı", 1, driver.loadedUrls.size)
    }

    @Test
    fun `hedef dil kodu gecici deger olarak yoksayilir`() = runBlocking {
        nowMs = 0
        val session = session()
        var reads = 0
        val driver = FakeDriver(
            outputProvider = {
                reads++
                if (reads <= 5) "tr" else "Merhaba"
            },
            input = "Hello",
        )

        val result = flow(session).translate(
            driver,
            FakeOps(textQuery = true),
            WebViewJob("Hello", "en", "tr"),
        )

        assertEquals("Merhaba", (result as WebViewFlowResult.Success).text)
    }

    @Test
    fun `cikti gelmezse zaman asimi ve sayfa kaybolur`() = runBlocking {
        nowMs = 0
        val session = session()
        val driver = FakeDriver(outputProvider = { "" }, input = "Hello")

        val result = flow(session).translate(
            driver,
            FakeOps(textQuery = true),
            WebViewJob("Hello", "en", "tr"),
        )

        assertTrue(result is WebViewFlowResult.Failure)
        result as WebViewFlowResult.Failure
        assertFalse(result.blocked)
        assertTrue(result.detail.contains("15 sn"))
        assertTrue(nowMs >= 15_000L)

        val key = TranslationWebViewKey("google", "en", "tr")
        assertEquals(TranslationWebViewPlan.COLD_LOAD, session.plan(key))
    }

    private class FakeOps(
        private val textQuery: Boolean,
        override val siteKey: String = "google",
    ) : WebViewSiteOps {

        override fun url(text: String, sourceLanguage: String, targetLanguage: String): String =
            "https://example.test/?q=$text&sl=$sourceLanguage&tl=$targetLanguage"

        override fun usesTextQuery(text: String): Boolean = textQuery
        override fun readyScript(): String = "ready"
        override fun inputScript(): String = "input"
        override fun clearScript(): String = "clear"
        override fun writeScript(text: String): String = "write:$text"
        override fun outputScript(): String = "output"
        override fun sanitize(raw: String): String = raw.trim()

        override fun isTransient(text: String, targetLanguage: String): Boolean =
            text.trim().equals(targetLanguage.trim(), ignoreCase = true)
    }

    private class FakeDriver(
        private val outputProvider: () -> String,
        var input: String,
    ) : TranslationWebViewDriver {

        val loadedUrls = mutableListOf<String>()
        val evaluations = mutableListOf<String>()
        var onWrite: ((String) -> Unit)? = null

        override suspend fun loadUrl(url: String) {
            loadedUrls += url
        }

        override suspend fun evaluate(script: String): String {
            evaluations += script
            return when {
                script == "ready" -> """{"status":"ready"}"""
                script == "input" ->
                    """{"status":"ready","text":${JsonPrimitive(input)}}"""
                script == "clear" -> {
                    input = ""
                    okJson()
                }
                script.startsWith("write:") -> {
                    input = script.removePrefix("write:")
                    onWrite?.invoke(input)
                    okJson()
                }
                else -> {
                    val text = outputProvider()
                    if (text.isBlank()) {
                        """{"status":"pending"}"""
                    } else {
                        """{"status":"ready","text":${JsonPrimitive(text)}}"""
                    }
                }
            }
        }

        private fun okJson(): String = """{"status":"ok"}"""
    }
}
