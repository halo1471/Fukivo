package com.example.panelceviri.ml.ocr

/**
 * CTC greedy çözücü (PaddleOCR rec çıktısı: [T, C] olasılık matrisi).
 *
 * Kural: blankIndex = 0; ardışık aynı indeks tekilleştirilir; blank atlanır.
 * Güven: üretilen her karakter için seçilen sınıfın ortalama olasılığı.
 * Saf Kotlin'dir; JVM'de birebir test edilir.
 */
object CtcDecoder {

    data class Decoded(
        val text: String,
        val confidence: Float,
        val charCount: Int,
    )

    /**
     * @param probabilities [T][C] satırları (softmax çıktısı ya da logits).
     * @param dictionary en_dict satırları (index 0 = blank değil; blank ayrı).
     * @param appendTrailingSpace model C = dict + 2 ise son sınıf boşluktur.
     */
    fun decode(
        probabilities: List<FloatArray>,
        dictionary: List<String>,
        blankIndex: Int = 0,
        appendTrailingSpace: Boolean = false,
    ): Decoded {
        if (probabilities.isEmpty() || dictionary.isEmpty()) return Decoded("", 0f, 0)
        val trailingSpaceIndex = if (appendTrailingSpace) dictionary.size + 1 else -1
        val builder = StringBuilder()
        var confidenceSum = 0f
        var confidenceCount = 0
        var previous = -1
        for (row in probabilities) {
            if (row.isEmpty()) continue
            var best = 0
            for (index in row.indices) {
                if (row[index] > row[best]) best = index
            }
            if (best != blankIndex && best != previous) {
                val label = when {
                    best == trailingSpaceIndex -> " "
                    best - 1 in dictionary.indices -> dictionary[best - 1]
                    else -> ""
                }
                if (label.isNotEmpty()) {
                    builder.append(label)
                    confidenceSum += row[best]
                    confidenceCount += 1
                }
            }
            previous = best
        }
        return Decoded(
            text = builder.toString(),
            confidence = if (confidenceCount == 0) 0f else confidenceSum / confidenceCount,
            charCount = confidenceCount,
        )
    }
}
