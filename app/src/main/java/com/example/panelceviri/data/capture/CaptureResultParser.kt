package com.example.panelceviri.data.capture

import com.example.panelceviri.domain.capture.CaptureImage
import com.example.panelceviri.domain.capture.CaptureImageType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * `assets/capture.js` tarafından üretilen JSON dizisini güvenli biçimde çözer.
 * Bozuk kayıtlar tek tek atlanır; tamamı bozuksa boş liste döner.
 */
object CaptureResultParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(raw: String): List<CaptureImage> {
        val payload = raw.trim()
        if (payload.isEmpty() || payload == "null") return emptyList()

        val decoded = runCatching {
            json.decodeFromString<List<WireImage>>(payload)
        }.getOrNull() ?: return emptyList()

        return decoded
            .mapIndexedNotNull { position, item ->
                val url = item.url.trim()
                if (url.isEmpty()) return@mapIndexedNotNull null
                CaptureImage(
                    url = url,
                    type = CaptureImageType.fromWire(item.type),
                    width = item.width.coerceAtLeast(0),
                    height = item.height.coerceAtLeast(0),
                    index = if (item.index >= 0) item.index else position,
                )
            }
            .distinctBy { it.url }
    }

    @Serializable
    private data class WireImage(
        val url: String = "",
        val type: String? = null,
        val width: Int = 0,
        val height: Int = 0,
        val index: Int = -1,
    )
}
