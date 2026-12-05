@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.example.panelceviri.extension.store

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.protobuf.ProtoBuf

@Singleton
class ExtensionStoreClient @Inject constructor(
    private val network: NetworkHelper,
    private val json: Json,
) {

    private val proto = ProtoBuf.Default

    suspend fun fetch(indexUrl: String): StoreIndex = withContext(Dispatchers.IO) {
        fetchLoop(indexUrl)
    }

    private suspend fun fetchLoop(startUrl: String): StoreIndex {
        var currentUrl = startUrl
        val visited = mutableSetOf<String>()

        while (true) {
            if (!visited.add(currentUrl)) {
                throw IllegalStateException("Magaza indeksi dongusu: $currentUrl")
            }

            when (val payload = decodePayload(fetchBytes(currentUrl))) {
                is StorePayload.NetworkStore -> return buildIndex(payload.store, currentUrl)

                is StorePayload.LegacyRepo -> {
                    val next = payload.repo.indexV2
                    if (!next.isNullOrBlank()) {
                        currentUrl = next
                        continue
                    }

                    val base = currentUrl.substringBeforeLast('/')
                    val listBytes = gunzipIfNeeded(fetchBytes("$base/index.min.json"))
                    val list = json.decodeFromString<List<NetworkLegacyExtension>>(
                        listBytes.decodeToString(),
                    )
                    return StoreIndex(
                        storeName = payload.repo.meta.name,
                        signingKey = payload.repo.meta.signingKeyFingerprint,
                        indexUrl = currentUrl,
                        extensions = list.map {
                            it.toAvailable(
                                baseUrl = base,
                                storeName = payload.repo.meta.name,
                                signingKey = payload.repo.meta.signingKeyFingerprint,
                            )
                        },
                    )
                }

                is StorePayload.LegacyList -> {
                    val base = currentUrl.substringBeforeLast('/')
                    return StoreIndex(
                        storeName = "Ozel magaza",
                        signingKey = "",
                        indexUrl = currentUrl,
                        extensions = payload.extensions.map {
                            it.toAvailable(baseUrl = base, storeName = "Ozel magaza", signingKey = "")
                        },
                    )
                }
            }
        }
    }

    private suspend fun buildIndex(store: NetworkExtensionStore, indexUrl: String): StoreIndex {
        val list = store.extensionList
            ?: store.extensionListUrl?.let { url ->
                decodeExtensionList(fetchBytes(url))
            }
            ?: throw IllegalStateException("Magaza uzanti listesi icermiyor")

        return StoreIndex(
            storeName = store.name,
            signingKey = store.signingKey,
            indexUrl = indexUrl,
            extensions = store.copy(extensionList = list).toAvailableExtensions(),
        )
    }

    private fun decodePayload(rawBytes: ByteArray): StorePayload {
        val bytes = gunzipIfNeeded(rawBytes)
        val first = firstNonWhitespace(bytes)
        require(first >= 0) { "Magaza bos yanit dondurdu" }

        return when ((bytes[first].toInt() and 0xff).toChar()) {
            '[' -> StorePayload.LegacyList(
                json.decodeFromString<List<NetworkLegacyExtension>>(bytes.decodeToString()),
            )

            '{' -> {
                val text = bytes.decodeToString()
                val element = json.parseToJsonElement(text).jsonObject
                if (element.containsKey("meta")) {
                    StorePayload.LegacyRepo(
                        json.decodeFromString<NetworkLegacyExtensionRepo>(text),
                    )
                } else {
                    StorePayload.NetworkStore(
                        json.decodeFromString<NetworkExtensionStore>(text),
                    )
                }
            }

            else -> StorePayload.NetworkStore(
                proto.decodeFromByteArray<NetworkExtensionStore>(bytes),
            )
        }
    }

    private fun decodeExtensionList(rawBytes: ByteArray): NetworkExtensionStore.ExtensionList {
        val bytes = gunzipIfNeeded(rawBytes)
        val first = firstNonWhitespace(bytes)

        return if (first >= 0 && (bytes[first].toInt() and 0xff).toChar() == '{') {
            json.decodeFromString<NetworkExtensionStore.ExtensionList>(bytes.decodeToString())
        } else {
            proto.decodeFromByteArray<NetworkExtensionStore.ExtensionList>(bytes)
        }
    }

    private suspend fun fetchBytes(url: String): ByteArray {
        network.client.newCall(GET(url)).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Magaza istegi basarisiz: HTTP ${response.code}")
            }
            return response.body.bytes()
        }
    }

    private fun gunzipIfNeeded(bytes: ByteArray): ByteArray {
        if (bytes.size < 2) return bytes
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        if (first != 0x1f || second != 0x8b) return bytes

        return GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
    }

    private fun firstNonWhitespace(bytes: ByteArray): Int = bytes.indexOfFirst { byte ->
        val value = byte.toInt() and 0xff
        value != 0x20 && value != 0x0a && value != 0x0d && value != 0x09
    }

    private sealed interface StorePayload {
        data class NetworkStore(val store: NetworkExtensionStore) : StorePayload
        data class LegacyRepo(val repo: NetworkLegacyExtensionRepo) : StorePayload
        data class LegacyList(val extensions: List<NetworkLegacyExtension>) : StorePayload
    }
}
