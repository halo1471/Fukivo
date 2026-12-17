package com.example.panelceviri.ml.ocr

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * Baberu OCR karakter düzeyi tokenizer'ı (saf Kotlin; JVM'de test edilir).
 *
 * Sözlük `vocab.json` bir JSON dizisidir (her öğe bir karakter/string). Kimlik
 * düzeni: 0 `<pad>`, 1 `<bos>`, 2 `<eos>`, 3 `<unk>`, 4..N `charset[id-4]`.
 * Unicode U+FFFF üstü karakterler Kotlin'de iki UTF-16 birimi olabilir; dizideki
 * string olduğu gibi korunur.
 */
class BaberuTokenizer private constructor(private val idToToken: List<String>) {

    val vocabSize: Int get() = idToToken.size

    /** Üretilen token metnini birleştirir; özel tokenlar (id < 4) atlanır. */
    fun decode(ids: IntArray): String = buildString {
        for (id in ids) {
            if (id < FIRST_CHAR_ID) continue
            idToToken.getOrNull(id)?.let { append(it) }
        }
    }

    /**
     * Tekrar koşusu sınırında "içerik" sayılan tokenlar: tek kod noktası,
     * `ーｰ〜~` dışında ve Unicode kategorisi L veya N. `onnx_infer.py` ile birebir.
     */
    val contentIds: Set<Int> by lazy {
        idToToken.mapIndexedNotNull { id, token ->
            if (id < FIRST_CHAR_ID) return@mapIndexedNotNull null
            val codePoints = token.codePointCount(0, token.length)
            val first = token.codePointAt(0)
            val isLetterOrNumber = when (Character.getType(first)) {
                Character.UPPERCASE_LETTER.toInt(),
                Character.LOWERCASE_LETTER.toInt(),
                Character.TITLECASE_LETTER.toInt(),
                Character.MODIFIER_LETTER.toInt(),
                Character.OTHER_LETTER.toInt(),
                Character.DECIMAL_DIGIT_NUMBER.toInt(),
                Character.LETTER_NUMBER.toInt(),
                Character.OTHER_NUMBER.toInt(),
                -> true
                else -> false
            }
            if (codePoints == 1 && token !in SYMBOL_LIKE && isLetterOrNumber) id else null
        }.toSet()
    }

    companion object {
        const val PAD = 0
        const val BOS = 1
        const val EOS = 2
        const val UNK = 3
        const val FIRST_CHAR_ID = 4

        private val SYMBOL_LIKE = setOf("ー", "ｰ", "〜", "~")

        /** `vocab.json` metninden (JSON string dizisi) tokenizer üretir. */
        fun fromVocabJson(json: String): BaberuTokenizer {
            val array = Json.parseToJsonElement(json) as? JsonArray
                ?: error("vocab.json bir JSON dizisi olmalı")
            val charset = array.map { it.jsonPrimitive.content }
            val idToToken = ArrayList<String>(charset.size + FIRST_CHAR_ID)
            repeat(FIRST_CHAR_ID) { idToToken += "" }
            idToToken += charset
            return BaberuTokenizer(idToToken)
        }

        fun load(file: File): BaberuTokenizer = fromVocabJson(file.readText(Charsets.UTF_8))
    }
}
