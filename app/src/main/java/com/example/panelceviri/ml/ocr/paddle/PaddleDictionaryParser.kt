package com.example.panelceviri.ml.ocr.paddle

/**
 * PaddleOCR `inference.yml` içindeki `character_dict` listesini saf Kotlin ile
 * ayrıştırır. YAML kütüphanesi kullanılmaz (bağımlılık eklenmez).
 *
 * Gerçek PP-OCRv6 dosyasının kanıtlanmış biçimi (Aşama 13.1+13.2 teşhisi):
 * - `character_dict:` 43. satırda; listesi dosya sonuna kadar 18.708 öğe.
 * - Öğeler `  - '!'` (tek tırnaklı), `  - $` (düz skaler) veya boşluk-glif
 *   girişleri için `  - 　` (U+3000 gibi) olabilir.
 * - Java/Kotlin `trim()` U+3000'i whitespace sayar; bu yüzden skaler **ham
 *   satırdan** (sağdan trim'siz) alınır ve liste öğesi yapısal olarak
 *   (girinti + '-' + boşluk) bulunur. Aksi halde parser tam 1748. girişte
 *   "liste bitti" sanıp keser (cihazdaki 1748/18708 hatasının kök nedeni).
 * - Yorumlar ve sonraki anahtarlar atlanır; yalnız dosya sonu boş satırları
 *   düşer, U+3000 dahil tüm girişler korunur.
 */
object PaddleDictionaryParser {

    fun parse(inferenceYml: String): List<String> {
        val lines = inferenceYml.lineSequence().toList()
        val start = lines.indexOfFirst { line ->
            line.trimStart().startsWith("character_dict:") && !line.trimStart().startsWith("-")
        }
        require(start >= 0) { "inference.yml içinde character_dict bulunamadı" }
        val keyIndent = leadingIndent(lines[start])
        val entries = mutableListOf<String>()
        for (index in start + 1 until lines.size) {
            val raw = lines[index]
            if (raw.isBlank()) continue
            val indent = leadingIndent(raw)
            if (indent <= keyIndent && !isDashItem(raw, indent)) {
                // Aynı veya daha az girintili yeni anahtar: liste bitti.
                break
            }
            if (isDashItem(raw, indent)) {
                entries += decodeScalarPreserving(raw.substring(indent + 2))
            }
            // Daha derin girintili öğe olmayan satır (devam satırı): atla.
        }
        require(entries.isNotEmpty()) { "character_dict boş" }
        return entries
    }

    /** Girinti + '-' + (boşluk veya satır sonu) → YAML blok liste öğesi. */
    private fun isDashItem(raw: String, indent: Int): Boolean {
        if (indent >= raw.length) return false
        if (raw[indent] != '-') return false
        if (indent + 1 >= raw.length) return false
        return raw[indent + 1] == ' ' || raw[indent + 1] == '\t'
    }

    private fun leadingIndent(raw: String): Int {
        var index = 0
        while (index < raw.length && (raw[index] == ' ' || raw[index] == '\t')) index++
        return index
    }

    /**
     * Tek/çift tırnaklı skaleri çözer; düz skalere **sağ trim uygulamaz**
     * (yalnız YAML'ın söktüğü ASCII boşluk/sekme sonları atılır) — böylece
     * U+3000, U+3013, U+FF9E gibi boşluk/sembol glifleri kaybolmaz.
     */
    fun decodeScalar(rawValue: String): String {
        // Yalnız ASCII boşluk/sekme kırılır; U+3000/NBSP gibi glifler korunur.
        val value = rawValue.trim(' ', '\t')
        if (value.length >= 2 && value.first() == '\'' && value.last() == '\'') {
            return value.substring(1, value.length - 1).replace("''", "'")
        }
        if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
            return decodeDoubleQuoted(value.substring(1, value.length - 1))
        }
        return value
    }

    /** Tırnak çözümü ham skalerle çağrılır; liste öğesinde doğrudan kullanılır. */
    private fun decodeScalarPreserving(rawScalar: String): String = decodeScalar(rawScalar)

    private fun decodeDoubleQuoted(body: String): String {
        val out = StringBuilder(body.length)
        var index = 0
        while (index < body.length) {
            val ch = body[index]
            if (ch == '\\' && index + 1 < body.length) {
                when (val next = body[index + 1]) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'r' -> out.append('\r')
                    '"' -> out.append('"')
                    '\\' -> out.append('\\')
                    'u' -> {
                        val hex = body.substring(index + 2, minOf(index + 6, body.length))
                        val code = hex.toIntOrNull(16)
                        if (code != null) {
                            out.append(code.toChar())
                            index += 4
                        } else {
                            out.append(next)
                        }
                    }
                    else -> out.append(next)
                }
                index += 2
            } else {
                out.append(ch)
                index += 1
            }
        }
        return out.toString()
    }
}
