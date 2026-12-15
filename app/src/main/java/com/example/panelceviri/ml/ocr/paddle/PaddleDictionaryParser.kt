package com.example.panelceviri.ml.ocr.paddle

/**
 * PaddleOCR `inference.yml` içindeki `character_dict` listesini saf Kotlin ile
 * ayrıştırır. YAML kütüphanesi kullanılmaz (bağımlılık eklenmez).
 *
 * Gerçek dosyada öğeler tek tırnaklı veya düz skaler olabilir; tek tırnak
 * içinde `''` kaçışı `'` anlamına gelir. Yalnızca liste öğeleri alınır;
 * yorumlar ve sonraki anahtarlar atlanır.
 */
object PaddleDictionaryParser {

    fun parse(inferenceYml: String): List<String> {
        val lines = inferenceYml.lineSequence().toList()
        val start = lines.indexOfFirst { line ->
            line.trimEnd().trimStart().startsWith("character_dict:") && !line.trimStart().startsWith("-")
        }
        require(start >= 0) { "inference.yml içinde character_dict bulunamadı" }
        val entries = mutableListOf<String>()
        for (index in start + 1 until lines.size) {
            val raw = lines[index]
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) break
            if (!trimmed.startsWith("- ")) {
                // Liste bitti: aynı veya daha az girintili yeni anahtar.
                val indent = raw.indexOfFirst { !it.isWhitespace() }
                val keyIndent = lines[start].indexOfFirst { !it.isWhitespace() }
                if (indent <= keyIndent) break
                continue
            }
            entries += decodeScalar(trimmed.removePrefix("- ").trim())
        }
        require(entries.isNotEmpty()) { "character_dict boş" }
        return entries
    }

    /** Tek/çift tırnakları çözer; düz skaleri olduğu gibi döndürür. */
    fun decodeScalar(rawValue: String): String {
        val value = rawValue.trim()
        if (value.length >= 2 && value.first() == '\'' && value.last() == '\'') {
            return value.substring(1, value.length - 1).replace("''", "'")
        }
        if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
            val body = value.substring(1, value.length - 1)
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
        return value
    }
}
