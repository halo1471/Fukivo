package com.fukivo.app.domain.translation

import kotlinx.serialization.json.JsonPrimitive

/**
 * DeepL (ücretsiz/WebView) yanıtlarını doğrulama.
 *
 * DeepL bazı istekleri engelleyip çeviri yerine uyarı metni döndürür. Bu metin
 * asla çeviri olarak kabul edilmez. Ayrıca hedef dil tutmuyorsa yanıt reddedilir.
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

    /** Kullanıcının gördüğü Almanca örnek cümle; hedef dil TR iken kabul edilmez. */
    private val germanSampleMarkers = listOf(
        "hallo, wie geht es dir heute?",
        "hallo wie geht es dir heute",
        "wie geht es dir heute",
    )

    /** Profil test cümlesi; hedefe çevrilmeden aynen dönerse kabul edilmez. */
    private val sampleEchoMarkers = listOf(
        "hello, how are you",
        "hello how are you",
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
     * Yanıtı hedef dil için kabul edilebilir mi?
     * [targetLanguage] `tr` gibi kısa kod.
     */
    fun isAcceptable(raw: String, targetLanguage: String): Boolean {
        if (isBlockText(raw)) return false
        val target = TranslationLanguages.deepLTargetCode(targetLanguage)
        if (target != "de" && isGermanResponse(raw)) return false
        // Not: kaynakla aynı metin burada reddedilmez. Gerçek baloncuklarda
        // özel isim/kısa ifade ("OK", "Leon") değişmeden kalabilir; test
        // cümlesinin aynen dönmesi Deneme Çevirisi doğrulamasında yakalanır.
        return raw.isNotBlank()
    }

    /** Profil testinde kullanılan İngilizce örnek cümle aynen döndü mü? */
    fun isSampleEcho(raw: String): Boolean {
        val normalized = raw.trim().lowercase()
        return sampleEchoMarkers.any { normalized.contains(it) }
    }

    /**
     * DeepL çevirmen URL'si. Metin fragment'a gömülmez; yalnızca dil çifti
     * taşınır, metin DOM üzerinden yazılır.
     */
    fun translatorUrl(source: String, target: String): String =
        "https://www.deepl.com/tr/translator#" + translatorFragment(source, target)

    /** `#<kaynak>/<hedef>` parçası; `+` ve `/` güvenli biçimde kodlanır. */
    fun translatorFragment(source: String, target: String): String {
        fun encode(value: String): String =
            java.net.URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")
        return "${encode(source)}/${encode(target)}"
    }

    /**
     * Metnin alfabesinden kaynak dil tahmini. WebView'da dili seçmek için.
     * Latin alfabesi için `auto` döner.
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

    /** Kaynak düzenleyicinin hazır olup olmadığını bildiren JS (eski API uyumu). */
    fun readinessScript(): String = """
        (function() {
            var el = document.querySelector(
                '[data-testid="translator-source-input"] [contenteditable="true"]'
            );
            return el ? 'ready' : 'pending';
        })();
    """.trimIndent()

    /** Sayfa hazır mı? JSON döndürür; challenge/engel durumunu da bildirir. */
    fun readyScript(): String = """
        (function(){
            var el = document.querySelector(
                '[data-testid="translator-source-input"] [contenteditable="true"]'
            );
            if (el) return {status:'ready'};
            var lower = document.body ? (document.body.innerText || '').toLowerCase() : '';
            if (lower.indexOf('unusual traffic') >= 0 ||
                lower.indexOf('verify you are human') >= 0 ||
                lower.indexOf('captcha') >= 0 ||
                lower.indexOf('too many requests') >= 0) {
                return {status:'error', detail:'challenge'};
            }
            return {status:'pending'};
        })();
    """.trimIndent()

    /**
     * Yalnızca kaynak kutuyu temizler. Hedef kutudaki eski çıktı, sıcak
     * oturumda "stale" olarak okunabilsin diye korunur.
     */
    fun clearSourceScript(): String = """
        (function(){
            var el = document.querySelector(
                '[data-testid="translator-source-input"] [contenteditable="true"]'
            );
            if (!el) return {status:'error', detail:'input-missing'};
            try { el.focus(); } catch (e) {}
            try { document.execCommand('selectAll', false, null); } catch (e) {}
            try { document.execCommand('delete', false, null); } catch (e) {}
            el.textContent = '';
            el.dispatchEvent(new Event('input', {bubbles:true}));
            el.dispatchEvent(new Event('change', {bubbles:true}));
            return {status:'ok'};
        })();
    """.trimIndent()

    /** Kaynak alana metni yazar; doğal paragraf kırılımları korunur. */
    fun setTextScript(text: String): String {
        val quoted = JsonPrimitive(text).toString()
        return """
            (function(){
                var value = $quoted;
                var el = document.querySelector(
                    '[data-testid="translator-source-input"] [contenteditable="true"]'
                );
                if (!el) return {status:'error', detail:'input-missing'};
                try { el.focus(); } catch (e) {}
                try { document.execCommand('selectAll', false, null); } catch (e) {}
                try { document.execCommand('delete', false, null); } catch (e) {}
                var inserted = false;
                try { inserted = document.execCommand('insertText', false, value); } catch (e) {}
                if (!inserted) { el.textContent = value; }
                el.dispatchEvent(new Event('input', {bubbles:true}));
                el.dispatchEvent(new Event('change', {bubbles:true}));
                return {status:'ok'};
            })();
        """.trimIndent()
    }

    /** Hedef dilin seçili olup olmadığını bildiren JS; JSON döndürür. */
    fun targetLanguageScript(target: String): String {
        val want = scriptLiteral(target)
        return """
            (function() {
                var want = $want;
                var el = document.querySelector('[data-testid="translator-target-lang"]');
                var current = el ? (el.getAttribute('dl-selected-lang') || '') : '';
                var lower = current.toLowerCase();
                if (lower && lower.indexOf(want.toLowerCase()) === 0) {
                    return {status:'ok', detail:current};
                }
                return {status:'pending', detail:current};
            })();
        """.trimIndent()
    }

    /** Hedef dil menüsünü açan JS. */
    fun openTargetLanguagePickerScript(): String = """
        (function() {
            var btn = document.querySelector('[data-testid="translator-target-lang-btn"]');
            if (!btn) return {status:'error', detail:'lang-button-missing'};
            btn.click();
            return {status:'ok'};
        })();
    """.trimIndent()

    /**
     * Hedef dil menüsünden [target] seçmeye çalışır.
     * Önce `[data-testid="translator-lang-option-<tgt>"]`, sonra metin eşleşmesi.
     */
    fun selectTargetLanguageScript(target: String): String {
        val want = scriptLiteral(target)
        val aliases = aliasesFor(target)
        val aliasesJs = aliases.joinToString(",") { scriptLiteral(it) }
        return """
            (function() {
                var want = $want;
                var aliases = [$aliasesJs];
                var el = document.querySelector('[data-testid="translator-lang-option-' + want + '"]');
                if (!el) {
                    var options = document.querySelectorAll(
                        '[data-testid^="translator-lang-option-"], [role="option"]'
                    );
                    for (var i = 0; i < options.length; i++) {
                        var node = options[i];
                        var code = (node.getAttribute('data-testid') || '')
                            .replace('translator-lang-option-', '')
                            .toLowerCase();
                        var text = (node.innerText || node.textContent || '').toLowerCase();
                        var matched = code === want.toLowerCase();
                        for (var a = 0; a < aliases.length; a++) {
                            if (text.indexOf(aliases[a]) >= 0) matched = true;
                        }
                        if (matched) { el = node; break; }
                    }
                }
                if (!el) return {status:'not-found'};
                el.click();
                return {status:'ok'};
            })();
        """.trimIndent()
    }

    /**
     * Hedef çıktıyı okuyan JS; JSON döndürür.
     *
     * Güncel DeepL DOM'u `d-textarea[data-testid="translator-target-input"]`
     * içindeki `contenteditable` öğesini kullanır.
     */
    fun outputScript(): String = """
        (function() {
            var el = document.querySelector(
                '[data-testid="translator-target-input"] [contenteditable="true"]'
            );
            var text = el ? ((el.innerText || el.textContent || '') + '').trim() : '';
            var lower = document.body ? (document.body.innerText || '').toLowerCase() : '';
            var blocked = '';
            if (lower.indexOf('unusual traffic') >= 0) blocked = 'unusual traffic';
            else if (lower.indexOf('verify you are human') >= 0 ||
                     lower.indexOf('captcha') >= 0) blocked = 'captcha';
            else if (lower.indexOf('too many requests') >= 0 ||
                     lower.indexOf('access denied') >= 0) blocked = 'engel';
            if (text) return {status:'ready', text:text};
            if (blocked) return {status:'error', detail:blocked};
            return {status:'pending'};
        })();
    """.trimIndent()

    private fun aliasesFor(target: String): List<String> =
        when (TranslationLanguages.deepLTargetCode(target)) {
        "tr" -> listOf("türkçe", "turkce", "turkish")
        "en" -> listOf("ingilizce", "english")
        "de" -> listOf("almanca", "german", "deutsch")
        "fr" -> listOf("fransızca", "fransizca", "french", "français")
        "es" -> listOf("ispanyolca", "spanish", "español")
        "it" -> listOf("i̇talyanca", "italyanca", "italian", "italiano")
        "ru" -> listOf("rusça", "rusca", "russian", "русский")
        "ar" -> listOf("arapça", "arapca", "arabic", "العربية")
        "ja" -> listOf("japonca", "japanese", "日本語")
        "ko" -> listOf("korece", "korean", "한국어")
        "zh" -> listOf("çince", "cince", "chinese", "中文")
        else -> emptyList()
    }

    private fun scriptLiteral(value: String): String =
        "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"
}
