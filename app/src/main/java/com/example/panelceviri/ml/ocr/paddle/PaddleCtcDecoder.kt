package com.example.panelceviri.ml.ocr.paddle

import kotlin.math.exp

/**
 * PaddleOCR CTC çözücüsü (saf Kotlin, greedy).
 *
 * Sınıf eşlemesi: 0 = blank, 1..[dictionary].size = karakter sözlüğü,
 * son sınıf = boşluk (model 18.708 girişli sözlük için 18.710 sınıf üretir).
 * Ardışık tekrarlar ve blank'ler atılır; güven, seçilen adımların ortalama
 * softmax olasılığıdır.
 */
object PaddleCtcDecoder {

    const val BLANK_INDEX = 0

    data class DecodedText(
        val text: String,
        val confidence: Float,
        val classIndices: List<Int>,
    )

    fun decode(
        logits: FloatArray,
        timeSteps: Int,
        classCount: Int,
        dictionary: List<String>,
        applySoftmax: Boolean = true,
    ): DecodedText {
        if (timeSteps <= 0 || classCount <= 0) return DecodedText("", 0f, emptyList())
        val steps = minOf(timeSteps, logits.size / classCount)
        if (steps <= 0) return DecodedText("", 0f, emptyList())

        val text = StringBuilder()
        val selected = mutableListOf<Int>()
        val probabilities = mutableListOf<Float>()
        var previous = -1
        for (t in 0 until steps) {
            val base = t * classCount
            var bestIndex = 0
            var bestValue = Float.NEGATIVE_INFINITY
            for (c in 0 until classCount) {
                val value = logits[base + c]
                if (value > bestValue) {
                    bestValue = value
                    bestIndex = c
                }
            }
            val probability = if (applySoftmax) {
                softmaxProbability(logits, base, classCount, bestIndex)
            } else {
                bestValue.coerceIn(0f, 1f)
            }
            if (bestIndex == BLANK_INDEX || bestIndex == previous) {
                previous = bestIndex
                continue
            }
            previous = bestIndex
            val character = characterFor(bestIndex, dictionary, classCount)
            if (character != null) {
                text.append(character)
                selected += bestIndex
                probabilities += probability
            }
        }
        val confidence = if (probabilities.isEmpty()) 0f else probabilities.average().toFloat()
        return DecodedText(text.toString(), confidence, selected)
    }

    /**
     * Sınıf indeksini karaktere çevirir. Blank için null; sözlük dışı ve
     * son sınıf (boşluk) güvenli biçimde eşlenir.
     */
    fun characterFor(index: Int, dictionary: List<String>, classCount: Int): String? {
        if (index <= 0) return null
        if (index <= dictionary.size) return dictionary[index - 1]
        return if (classCount >= dictionary.size + 2 && index == dictionary.size + 1) " " else null
    }

    private fun softmaxProbability(logits: FloatArray, base: Int, classCount: Int, index: Int): Float {
        var maxValue = Float.NEGATIVE_INFINITY
        for (c in 0 until classCount) {
            val value = logits[base + c]
            if (value > maxValue) maxValue = value
        }
        var sum = 0.0
        for (c in 0 until classCount) {
            sum += exp((logits[base + c] - maxValue).toDouble())
        }
        if (sum <= 0.0) return 0f
        return (exp((logits[base + index] - maxValue).toDouble()) / sum).toFloat()
    }
}
