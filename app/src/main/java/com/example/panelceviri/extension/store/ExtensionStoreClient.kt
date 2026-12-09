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
import okhttp3.CacheControl
import okhttp3.Headers

data class ConditionalStoreFetch(
    val index: StoreIndex?,
    val notModified: Boolean,
    val etag: String?,
    val lastModified: String?,
)

@Singleton
class ExtensionStoreClient @Inject constructor(
    private val network: NetworkHelper,
    private val json: Json,
) {

    private val proto = ProtoBuf.Default

    suspend fun fetch(indexUrl: String): StoreIndex = withContext(Dispatchers.IO) {
        fetchLoop(indexUrl)
    }

    /** Conditional GET for repo index; `304` returns no index and no body parsing. */
    suspend fun fetchConditional(
        indexUrl: String,
        etag: String? = null,
        lastModified: String? = null,
    ): ConditionalStoreFetch = withContext(Dispatchers.IO) {
        fetchLoopConditional(indexUrl, etag, lastModified)
    }

    private suspend fun fetchLoopConditional(
        startUrl: String,
        initialEtag: String?,
        initialLastModified: String?,
    ): ConditionalStoreFetch {
        var currentUrl = startUrl
        var responseEtag: String? = null
        var responseLastModified: String? = null
        val visited = mutableSetOf<String>()
        var firstRequest = true

        while (true) {
            if (!visited.add(currentUrl)) throw IllegalStateException("Magaza indeksi dongusu: $currentUrl")

            val conditionalHeaders = if (firstRequest) {
                Headers.Builder().apply {
                    if (!initialEtag.isNullOrBlank()) add("If-None-Match", initialEtag.trim())
                    if (!initialLastModified.isNullOrBlank()) add("If-Modified-Since", initialLastModified.trim())
                }.build()
            } else {
                Headers.Builder().build()
            }

            val rawBytes = network.client.newCall(
                GET(currentUrl, conditionalHeaders, cache = CacheControl.FORCE_NETWORK),
            ).execute().use { response ->
                if (response.code == HTTP_NOT_MODIFIED && firstRequest) {
                    return ConditionalStoreFetch(index = null, notModified = true, etag = initialEtag, lastModified = initialLastModified)
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Magaza istegi basarisiz: HTTP ${response.code}")
                }
                responseEtag = response.header("ETag")
                responseLastModified = response.header("Last-Modified")
                response.body.bytes()
            }
            firstRequest = false

            when (val payload = decodePayload(rawBytes)) {
                is StorePayload.NetworkStore -> return ConditionalStoreFetch(
                    index = buildIndex(payload.store, currentUrl),
                    notModified = false,
                    etag = responseEtag,
                    lastModified = responseLastModified,
                )

                is StorePayload.LegacyRepo -> {
                    val next = payload.repo.indexV2
                    if (!next.isNullOrBlank()) {
                        currentUrl = next
                        continue
                    }
                    val base = currentUrl.substringBeforeLast('/')
                    val listBytes = gunzipIfNeeded(fetchBytes("$base/index.min.json"))
                    val list = json.decodeFromString<List<NetworkLegacyExtension>>(listBytes.decodeToString())
                    return ConditionalStoreFetch(
                        index = StoreIndex(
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
                        ),
                        notModified = false,
                        etag = responseEtag,
                        lastModified = responseLastModified,
                    )
                }

                is StorePayload.LegacyList -> {
                    val base = currentUrl.substringBeforeLast('/')
                    return ConditionalStoreFetch(
                        index = StoreIndex(
                            storeName = "Ozel magaza",
                            signingKey = "",
                            indexUrl = currentUrl,
                            extensions = payload.extensions.map {
                                it.toAvailable(baseUrl = base, storeName = "Ozel magaza", signingKey = "")
                            },
                        ),
                        notModified = false,
                        etag = responseEtag,
                        lastModified = responseLastModified,
                    )
                }
            }
        }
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

    private companion object {
        const val HTTP_NOT_MODIFIED = 304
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
