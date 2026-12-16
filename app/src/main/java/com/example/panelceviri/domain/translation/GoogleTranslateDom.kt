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

    /**
     * `text` sorgu parametresinin üst sınırı. Çok uzun toplu metinlerde URL
     * şişmesini/HTTP 414'ü önlemek için parametre kullanılmaz; metin DOM'a yazılır.
     */
    const val TEXT_QUERY_MAX_LENGTH = 1800

    /** Kaynak metin alanı; birden çok olası işaret birlikte aranır. */
    const val INPUT_SELECTOR =
        "textarea[jsname=\"BJE2fc\"], textarea[aria-label=\"Kaynak metin\"], textarea.er8xn"

    /**
     * Sonuç bölgesi. Google bölgeyi `<c-wiz role="region" jsname="e79Xi">`
     * olarak render ediyor; etiket adı sürüme göre değişebildiği için yalnızca
     * `jsname` ile aranır. (Eski `div[role="region"]` seçicisi eşleşmiyordu.)
     */
    const val RESULT_REGION_SELECTOR = "[jsname=\"e79Xi\"]"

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
    )

    /** Arayüz metni çeviri sonucu sanılmasın diye temizler. */
    fun sanitize(raw: String): String {
        var text = raw
        uiLabels.forEach { label -> text = text.replace(label, "") }
        val lines = mutableListOf<String>()
        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            // Aynı satır ardışık gelirse (DOM'da iç içe span / yinelenen düğüm)
            // tek kez tutulur.
            if (lines.lastOrNull() == trimmed) continue
            lines += trimmed
        }
        return lines.joinToString("\n").trim()
    }

    /**
     * Google çevirmen URL'si. Metin kısa/orta ise `&text=` parametresiyle
     * taşınır; sayfa yüklenirken çeviri kendiliğinden tetiklenir. Uzun metin
     * URL'ye eklenmez, `setTextScript` ile DOM'a yazılır.
     */
    fun translatorUrl(source: String, target: String, text: String = ""): String {
        val base = "https://translate.google.com/?hl=tr&sl=$source&tl=$target&op=translate"
        if (!shouldUseTextQuery(text)) return base
        val encoded = encodeQueryText(text)
        return "$base&text=$encoded"
    }

    /** [text] `text` sorgu parametresiyle güvenle taşınabilecek uzunlukta mı? */
    fun shouldUseTextQuery(text: String): Boolean {
        if (text.isBlank()) return false
        return encodeQueryText(text).length <= TEXT_QUERY_MAX_LENGTH
    }

    private fun encodeQueryText(text: String): String =
        java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")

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

    /** Kaynak alanı temizleyen JS. Hedef kutudaki eski çıktı stale okuması için korunur. */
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

    /** Kaynak alanın **mevcut** değerini okuyan JS; JSON döndürür. */
    fun inputTextScript(): String = """
        (function(){
            var el = document.querySelector('$INPUT_SELECTOR');
            if (!el) return {status:'error', detail:'input-missing'};
            return {status:'ready', text: (el.value || '') + ''};
        })();
    """.trimIndent()

    /**
     * Sonucu okuyan JS; JSON döndürür.
     *
     * Önce sonuç bölgesindeki parça span'ları (paragraf kırılımı korunarak),
     * yoksa yedek kabın `innerText`'i okunur. "Çeviri sonuçları", "Çeviri
     * hatası" ve "Tekrar dene" gibi UI metinleri sonuç sayılmaz.
     *
     * Engel (captcha/consent/çeviri hatası) kontrolü metin kontrolünden
     * **önce** yapılır; böylece engel sayfasındaki bir etiket çeviri sanılmaz.
     */
    fun outputScript(): String = """
        (function(){
            var text = '';
            var region = document.querySelector('$RESULT_REGION_SELECTOR');
            if (region) {
                text = readParts(region);
                if (!text) {
                    var box = region.querySelector('$RESULT_FALLBACK_SELECTOR');
                    if (box) text = readBox(box);
                }
            }
            // Bölge hiç yoksa veya boşsa sonuç düğümleri global aranır. Google
            // sonuç bölgesini bazı sürümlerde `div`, bazılarında `c-wiz` olarak
            // render ediyor; okuma bölgeye bağımlı olmamalı.
            if (!text) text = readParts(document);
            if (!text) {
                var globalBox = document.querySelector('$RESULT_FALLBACK_SELECTOR');
                if (globalBox) text = readBox(globalBox);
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
            // "Çeviri hatası" bloğu normal sayfada gizli bir şablon olarak
            // bulunabilir; yalnızca sonuç metni yoksa engel say.
            else if (!text && (lower.indexOf('çeviri hatası') >= 0 ||
                     lower.indexOf('ceviri hatasi') >= 0 ||
                     lower.indexOf('tekrar dene') >= 0)) blocked = 'translate-error';
            if (blocked) return {status:'error', detail:blocked};
            if (text) return {status:'ready', text:text};
            return {status:'pending'};

            function readParts(root) {
                var parts = root.querySelectorAll('$RESULT_PART_SELECTOR');
                if (!parts.length) return '';
                // İç içe eşleşme: üst kapsayıcı span ile alt span birlikte
                // eşleşirse yalnız en içteki okunur (metin iki kez birleşmez).
                var lines = [];
                for (var i = 0; i < parts.length; i++) {
                    var contained = false;
                    for (var j = 0; j < parts.length; j++) {
                        if (i !== j && parts[i].contains(parts[j])) { contained = true; break; }
                    }
                    if (contained) continue;
                    var value = (parts[i].innerText || parts[i].textContent || '').trim();
                    if (value && lines.indexOf(value) < 0) lines.push(value);
                }
                return lines.join('\n').trim();
            }

            function readBox(box) {
                var clone = box.cloneNode(true);
                var junk = clone.querySelectorAll('$RESULT_JUNK_SELECTOR');
                for (var j = 0; j < junk.length; j++) {
                    if (junk[j].parentNode) junk[j].parentNode.removeChild(junk[j]);
                }
                return (clone.innerText || clone.textContent || '').trim();
            }
        })();
    """.trimIndent()
}
