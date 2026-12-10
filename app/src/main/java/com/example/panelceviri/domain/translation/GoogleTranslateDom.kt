package com.example.panelceviri.domain.translation

import kotlinx.serialization.json.JsonPrimitive

/**
 * Google Translate web arayüzünün güncel DOM sözleşmesi.
 *
 * Seçiciler canlı `translate.google.com/?op=translate` sayfasından alınmıştır:
 * kaynak alan `textarea[jsname="BJE2fc"]`, sonuçlar
 * `div[role="region"][jsname="e79Xi"]` içindeki `span[jsname="W297wb"]` /
 * `.ryNqvb` parçalarıdır. Eski `#result_box` ve `[data-testid="output"]`
 * seçicileri artık yok; yalnızca yedek olarak denenir.
 *
 * Bu nesne Android framework'üne bağımlı değildir; birim testleriyle
 * doğrulanabilir.
 */
object GoogleTranslateDom {

    /** Kaynak metin alanı; birden çok olası işaret birlikte aranır. */
    const val INPUT_SELECTOR =
        "textarea[jsname=\"BJE2fc\"], textarea[aria-label=\"Kaynak metin\"], textarea.er8xn"

    /** Sonuç bölgesi. */
    const val RESULT_REGION_SELECTOR = "div[role=\"region\"][jsname=\"e79Xi\"]"

    /** Sonuç parçaları (paragraf kırılımları korunur). */
    const val RESULT_PART_SELECTOR = "span[jsname=\"W297wb\"], .ryNqvb"

    /** Yedek sonuç kabı. */
    const val RESULT_FALLBACK_SELECTOR = ".usGWQd[jsname=\"r5xl4\"], .usGWQd"

    /** Sonuç kabından ayıklanacak UI düğümleri. */
    const val RESULT_JUNK_SELECTOR =
        "button, [role=\"button\"], h2, .FqSPb, .xsPT1b, .DTXOJd, .PvPc2c, .HWmS8, .yHkUKc"

    /** Kullanıcıya gösterilmemesi gereken arayüz etiketleri. */
    val uiLabels = listOf(
        "Çeviri sonuçları",
        "Çeviri hatası",
        "Tekrar dene",
        "Kaynak metin",
        "Çeviri",
    )

    /** Arayüz metni çeviri sonucu sanılmasın diye temizler. */
    fun sanitize(raw: String): String {
        var text = raw
        uiLabels.forEach { label -> text = text.replace(label, "") }
        return text.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }

    /** Sayfanın hazır olup olmadığını bildiren JS; JSON döndürür. */
    fun readyScript(): String = """
        (function(){
            var el = document.querySelector('$INPUT_SELECTOR');
            if (el) return {status:'ready'};
            var lower = document.body ? (document.body.innerText || '').toLowerCase() : '';
            if (lower.indexOf('unusual traffic') >= 0 ||
                lower.indexOf('verify you are human') >= 0 ||
                lower.indexOf('captcha') >= 0 ||
                lower.indexOf('before you continue') >= 0) {
                return {status:'error', detail:'challenge'};
            }
            return {status:'pending'};
        })();
    """.trimIndent()

    /** Kaynak ve sonuç alanını temizleyen JS (bayat çıktı koruması). */
    fun clearScript(): String = """
        (function(){
            var el = document.querySelector('$INPUT_SELECTOR');
            if (!el) return {status:'error', detail:'input-missing'};
            var setter = Object.getOwnPropertyDescriptor(
                window.HTMLTextAreaElement.prototype, 'value'
            ).set;
            setter.call(el, '');
            el.dispatchEvent(new Event('input', {bubbles:true}));
            el.dispatchEvent(new Event('change', {bubbles:true}));
            return {status:'ok'};
        })();
    """.trimIndent()

    /** Kaynak alana metni native setter + input olayı ile yazan JS. */
    fun setTextScript(text: String): String {
        val quoted = JsonPrimitive(text).toString()
        return """
            (function(){
                var value = $quoted;
                var el = document.querySelector('$INPUT_SELECTOR');
                if (!el) return {status:'error', detail:'input-missing'};
                var setter = Object.getOwnPropertyDescriptor(
                    window.HTMLTextAreaElement.prototype, 'value'
                ).set;
                setter.call(el, '');
                el.dispatchEvent(new Event('input', {bubbles:true}));
                setter.call(el, value);
                el.dispatchEvent(new Event('input', {bubbles:true}));
                el.dispatchEvent(new Event('change', {bubbles:true}));
                try { el.dispatchEvent(new KeyboardEvent('keyup', {bubbles:true, key:'a'})); } catch (e) {}
                return {status:'ok'};
            })();
        """.trimIndent()
    }

    /**
     * Sonucu okuyan JS; JSON döndürür.
     *
     * Önce sonuç bölgesindeki parça span'ları (paragraf kırılımı korunarak),
     * yoksa yedek kabın `innerText`'i okunur. "Çeviri sonuçları", "Çeviri
     * hatası" ve "Tekrar dene" gibi UI metinleri sonuç sayılmaz.
     */
    fun outputScript(): String = """
        (function(){
            var region = document.querySelector('$RESULT_REGION_SELECTOR');
            var text = '';
            if (region) {
                var parts = region.querySelectorAll('$RESULT_PART_SELECTOR');
                if (parts.length) {
                    var lines = [];
                    for (var i = 0; i < parts.length; i++) {
                        var value = (parts[i].innerText || parts[i].textContent || '').trim();
                        if (value) lines.push(value);
                    }
                    text = lines.join('\n').trim();
                }
                if (!text) {
                    var box = region.querySelector('$RESULT_FALLBACK_SELECTOR');
                    if (box) {
                        var clone = box.cloneNode(true);
                        var junk = clone.querySelectorAll('$RESULT_JUNK_SELECTOR');
                        for (var j = 0; j < junk.length; j++) {
                            if (junk[j].parentNode) junk[j].parentNode.removeChild(junk[j]);
                        }
                        text = (clone.innerText || clone.textContent || '').trim();
                    }
                }
            }
            if (!text) {
                var legacy = document.querySelector(
                    '#result_box, [data-testid="output"], .result-shield-container'
                );
                if (legacy) text = (legacy.innerText || legacy.textContent || '').trim();
            }
            var lower = document.body ? (document.body.innerText || '').toLowerCase() : '';
            var blocked = '';
            if (lower.indexOf('unusual traffic') >= 0) blocked = 'unusual traffic';
            else if (lower.indexOf('verify you are human') >= 0 ||
                     lower.indexOf('captcha') >= 0) blocked = 'captcha';
            else if (lower.indexOf('before you continue') >= 0) blocked = 'consent';
            else if (lower.indexOf('çeviri hatası') >= 0 ||
                     lower.indexOf('ceviri hatasi') >= 0 ||
                     lower.indexOf('tekrar dene') >= 0) blocked = 'translate-error';
            if (text) return {status:'ready', text:text};
            if (blocked) return {status:'error', detail:blocked};
            return {status:'pending'};
        })();
    """.trimIndent()
}
