package com.example.panelceviri.domain.translation

/**
 * DeepL (ucretsiz/WebView) yanitlarini dogrulama.
 *
 * DeepL bazi istekleri engelleyip ceviri yerine uyari metni dondurur. Bu metin
 * asla ceviri olarak kabul edilmez. Ayrica hedef dil tutmuyorsa yanit reddedilir.
 */
object DeepLFreeRules {

    private val blockMarkers = listOf(
        "you're using an older version of deepl",
        "you are using an older version of deepl",
        "please update your browser",
        "too many requests",
        "access denied",
        "rate limit",
    )

    /** Kullanicinin gordugu Almanca ornek cumle; hedef dil TR iken kabul edilmez. */
    private val germanSampleMarkers = listOf(
        "hallo, wie geht es dir heute?",
        "hallo wie geht es dir heute",
        "wie geht es dir heute",
    )

    fun isBlockText(raw: String): Boolean {
        val normalized = raw.trim().lowercase()
        if (normalized.isEmpty()) return true
        return blockMarkers.any { normalized.contains(it) }
    }

    fun isGermanResponse(raw: String): Boolean {
        val normalized = raw.trim().lowercase()
        return germanSampleMarkers.any { normalized.contains(it) }
    }

    /**
     * Yaniti hedef dil icin kabul edilebilir mi?
     * [targetLanguage] `tr` gibi kisa kod.
     */
    fun isAcceptable(raw: String, targetLanguage: String): Boolean {
        if (isBlockText(raw)) return false
        if (targetLanguage.lowercase() == "tr" && isGermanResponse(raw)) return false
        return raw.isNotBlank()
    }

    /**
     * Metnin alfabesinden kaynak dil tahmini. WebView'da dili secmek icin.
     * Latin alfabesi icin `auto` doner.
     */
    fun inferSourceLanguage(text: String): String {
        val sample = text.take(400)
        if (sample.isBlank()) return "auto"
        val counts = mapOf(
            "ko" to sample.count { it in '\uAC00'..'\uD7A3' },
            "ja" to sample.count { it in '\u3040'..'\u30FF' },
            "zh" to sample.count { it in '\u4E00'..'\u9FFF' },
            "ru" to sample.count { it in '\u0400'..'\u04FF' },
            "ar" to sample.count { it in '\u0600'..'\u06FF' },
            "th" to sample.count { it in '\u0E00'..'\u0E7F' },
        )
        val best = counts.maxByOrNull { it.value }
        return if (best != null && best.value > 0) best.key else "auto"
    }

    /** WebView'da hedef dilin secili oldugunu dogrulayan JS. */
    fun targetLanguageScript(target: String): String = """
        (function() {
            var want = '${target.replace("'", "")}';
            var selectors = [
                'select[aria-label*="target" i]',
                'select[aria-label*="hedef" i]',
                'select[data-testid="translator-target-lang"]'
            ];
            for (var i = 0; i < selectors.length; i++) {
                var el = document.querySelector(selectors[i]);
                if (el && el.value) {
                    if (el.value !== want) {
                        el.value = want;
                        el.dispatchEvent(new Event('change', { bubbles: true }));
                        return 'changed';
                    }
                    return 'ok';
                }
            }
            return 'unknown';
        })();
    """.trimIndent()

    /** Boş etiket/kilitlenme durumunu tespit eden JS. */
    fun readinessScript(): String = """
        (function() {
            var out = document.querySelector('[data-testid="translator-target"], textarea[data-testid*="target"]');
            if (!out) return 'pending';
            var text = (out.value || out.innerText || '').trim();
            return text ? 'ready' : 'pending';
        })();
    """.trimIndent()
}
