package com.example.panelceviri.domain.analysis

import kotlin.math.abs

/**
 * Sayfa sınırını aşan birleşik (stitched) baloncuk çevirisini parçalara böler.
 *
 * Çeviri tek metin olarak üretilir; burada kelime sınırları korunarak parçaların
 * alan ağırlıklarına göre orantılı biçimde dağıtılır. Hiçbir kelime bölünmez ve
 * her parça (yeterli kelime varsa) en az bir kelime alır. Saf Kotlin'dir.
 */
object BoundaryTextSplitter {

    /**
     * [text] metnini [weights] ağırlıklarına göre [weights].size parçaya böler.
     * Boş metinde her parça boş dize olur. Ağırlık toplamı sıfırsa eşit dağıtılır.
     */
    fun split(text: String, weights: List<Float>): List<String> {
        if (weights.isEmpty()) return emptyList()
        val clean = text.trim()
        if (clean.isEmpty()) return List(weights.size) { "" }

        val words = clean.split(WHITESPACE).filter { it.isNotEmpty() }
        if (words.isEmpty()) return List(weights.size) { "" }

        // Kelime sayısı parça sayısından azsa kelimeler baştan itibaren dağıtılır.
        if (words.size < weights.size) {
            return List(weights.size) { index -> words.getOrElse(index) { "" } }
        }

        val effective = weights.map { it.coerceAtLeast(0.0001f) }
        val total = effective.sum()

        // Kümülatif sınır endeksleri; parça sayısı kelime sayısından fazlaysa
        // bazı parçalar boş kalır.
        val boundaries = IntArray(effective.size + 1)
        boundaries[0] = 0
        var cumulative = 0f
        for (index in effective.indices) {
            cumulative += effective[index]
            val ideal = if (total <= 0f) {
                words.size.toFloat() * (index + 1) / effective.size
            } else {
                words.size.toFloat() * cumulative / total
            }
            boundaries[index + 1] = ideal.toInt().coerceIn(0, words.size)
        }
        boundaries[effective.size] = words.size

        val minPerPart = if (words.size >= effective.size) 1 else 0

        // Cümle sonuna çapalama: oran sınırı cümle ortasına düşerse en yakın
        // cümle sonuna kaydır (sonraki parça küçük harfli/artık parçayla başlamasın).
        val sentenceEnds = words.indices.filter { index ->
            words[index].lastOrNull() in SENTENCE_ENDERS
        }
        for (index in 1 until effective.size) {
            val ideal = boundaries[index]
            val low = boundaries[index - 1] + minPerPart
            val high = words.size - (effective.size - index) * minPerPart
            if (low > high) continue
            val window = maxOf(2, words.size / effective.size)
            val candidate = sentenceEnds
                .filter { it + 1 in low..high && abs(it + 1 - ideal) <= window }
                .minByOrNull { abs(it + 1 - ideal) }
            if (candidate != null) boundaries[index] = candidate + 1
        }

        // Monotonluğu ve minimum bir kelime kuralını uygula.
        for (index in 1..effective.size) {
            val minimum = boundaries[index - 1] + minPerPart
            if (boundaries[index] < minimum) boundaries[index] = minimum
        }
        boundaries[effective.size] = words.size
        // Geriye doğru taşan sınırları düzelt.
        for (index in effective.size downTo 2) {
            val maximum = boundaries[index]
            if (boundaries[index - 1] > maximum - minPerPart) {
                boundaries[index - 1] = (maximum - minPerPart).coerceAtLeast(0)
            }
        }
        boundaries[0] = 0

        return List(effective.size) { index ->
            val start = boundaries[index].coerceIn(0, words.size)
            val end = boundaries[index + 1].coerceIn(start, words.size)
            words.subList(start, end).joinToString(" ")
        }
    }

    private val WHITESPACE = Regex("\\s+")

    /** Cümle sonu sayılan kapanış karakterleri (son kelime bunlarla biterse sınır adayı). */
    private val SENTENCE_ENDERS = setOf('.', '!', '?', '…', '"', '\'', ')', '”', '’')
}
