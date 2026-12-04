package com.example.panelceviri.data.capture

import com.example.panelceviri.domain.capture.CaptureImage
import com.example.panelceviri.domain.capture.CaptureImageType
import com.example.panelceviri.domain.capture.CaptureReadingMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/**
 * `assets/capture.js` tarafından üretilen JSON'u güvenli biçimde çözer.
 * Hem düz dizi (eski biçim) hem de `{images, warning, readingMode}` nesnesi
 * kabul edilir. Bozuk kayıtlar tek tek atlanır.
 */
object CaptureResultParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(raw: String): CaptureParseResult {
        val payload = raw.trim()
        if (payload.isEmpty() || payload == "null") {
            return CaptureParseResult()
        }

        val root = runCatching { json.parseToJsonElement(payload) }.getOrNull()
            ?: return CaptureParseResult()

        val wireImages: List<WireImage>
        val warning: String?
        val readingMode: String?

        when (root) {
            is JsonArray -> {
                wireImages = runCatching {
                    json.decodeFromJsonElement<List<WireImage>>(root)
                }.getOrNull().orEmpty()
                warning = null
                readingMode = null
            }

            is JsonObject -> {
                wireImages = root["images"]?.let { element ->
                    runCatching {
                        json.decodeFromJsonElement<List<WireImage>>(element)
                    }.getOrNull()
                }.orEmpty()
                warning = root["warning"]?.let { element ->
                    runCatching { element.jsonPrimitive.content }.getOrNull()
                }?.takeIf { it.isNotBlank() }
                readingMode = root["readingMode"]?.let { element ->
                    runCatching { element.jsonPrimitive.content }.getOrNull()
                }
            }

            else -> return CaptureParseResult()
        }

        val images = wireImages
            .mapIndexedNotNull { position, item ->
                val failed = item.failed
                val url = item.url.trim()
                if (url.isEmpty() && !failed) return@mapIndexedNotNull null
                CaptureImage(
                    url = if (url.isEmpty()) PLACEHOLDER_PREFIX + position else url,
                    type = CaptureImageType.fromWire(item.type),
                    width = item.width.coerceAtLeast(0),
                    height = item.height.coerceAtLeast(0),
                    index = if (item.index >= 0) item.index else position,
                    noReferrer = item.noReferrer,
                    failed = failed,
                )
            }
            .distinctBy { it.url }

        return CaptureParseResult(
            images = images,
            warning = warning,
            readingMode = CaptureReadingMode.fromWire(readingMode),
        )
    }

    private const val PLACEHOLDER_PREFIX = "placeholder://failed/"

    @Serializable
    private data class WireImage(
        val url: String = "",
        val type: String? = null,
        val width: Int = 0,
        val height: Int = 0,
        val index: Int = -1,
        val noReferrer: Boolean = false,
        val failed: Boolean = false,
    )
}

/** Ayrıştırılmış tarama sonucu: görseller ve sayfalı mod uyarısı. */
data class CaptureParseResult(
    val images: List<CaptureImage> = emptyList(),
    val warning: String? = null,
    val readingMode: CaptureReadingMode = CaptureReadingMode.UNKNOWN,
)
