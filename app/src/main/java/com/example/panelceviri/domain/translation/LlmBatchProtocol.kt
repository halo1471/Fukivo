package com.example.panelceviri.domain.translation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * LLM toplu ceviri JSON protokolu.
 *
 * Istek:  `{"bubbles":[{"id":1,"text":"..."}]}`
 * Yanit:  `{"bubbles":[{"id":1,"text":"...","skip":false}]}`
 *
 * Motorlar ```json citlerini, fazladan aciklama metnini ve bozuk JSON'u
 * temizlemek zorundadir.
 */
object LlmBatchProtocol {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** ```json ... ``` citlerini ve cevre metni temizler. */
    fun stripFences(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```")) {
            val firstNewline = text.indexOf('\n')
            if (firstNewline >= 0) {
                text = text.substring(firstNewline + 1)
            } else {
                text = text.removePrefix("```")
            }
            val fenceEnd = text.lastIndexOf("```")
            if (fenceEnd >= 0) text = text.substring(0, fenceEnd)
            text = text.trim()
        }
        // Model bazen aciklama ekleyip sonra JSON yazar; ilk { ile son } arasini al.
        // Dizi koku ([...]) korunur.
        if (!text.trimStart().startsWith("[")) {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) {
                text = text.substring(start, end + 1)
            }
        }
        return text.trim()
    }

    /**
     * Yaniti ayristirir. Bozuksa `null` doner; cagiran katman tekrar dener.
     */
    fun parse(raw: String, expectedIds: Collection<Int>? = null): List<TranslationBubbleResult>? {
        val cleaned = stripFences(raw)
        if (cleaned.isBlank()) return null
        val root = runCatching { json.parseToJsonElement(cleaned) }.getOrNull() ?: return null
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> root["bubbles"] as? JsonArray ?: return null
            else -> return null
        }
        val results = array.mapNotNull { element -> parseItem(element) }
        if (results.isEmpty() && array.isNotEmpty()) return null
        if (expectedIds != null) {
            val ids = results.map { it.id }.toSet()
            if (!ids.containsAll(expectedIds.toSet())) return null
        }
        return results
    }

    private fun parseItem(element: kotlinx.serialization.json.JsonElement): TranslationBubbleResult? {
        val obj = element as? JsonObject ?: return null
        val id = (obj["id"] as? JsonPrimitive)?.intOrNull ?: return null
        val text = (obj["text"] as? JsonPrimitive)?.contentOrNull ?: ""
        val skip = (obj["skip"] as? JsonPrimitive)?.contentOrNull?.toBoolean() ?: false
        return TranslationBubbleResult(id = id, text = text, skip = skip)
    }
}
