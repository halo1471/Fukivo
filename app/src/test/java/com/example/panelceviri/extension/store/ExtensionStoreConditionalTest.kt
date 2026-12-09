package com.example.panelceviri.extension.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.extensionSettingsDataStore
import eu.kanade.tachiyomi.network.NetworkHelper
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExtensionStoreConditionalTest {

    @Before
    fun setUp() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.extensionSettingsDataStore.edit { preferences ->
                preferences.clear()
                Unit
            }
        }
    }

    @Test
    fun `200 ETag LastModified saved 304 uses cached index no redownload no reparse headers`() = runBlocking {
        val server = TinyServer(maxRequests = 2) { requestNumber ->
            if (requestNumber == 1) {
                rawResponse(
                    status = "200 OK",
                    body = "[]",
                    headers = mapOf(
                        "ETag" to "\"v1\"",
                        "Last-Modified" to "Wed, 09 Dec 2026 00:00:00 GMT",
                    ),
                )
            } else {
                rawResponse(status = "304 Not Modified", body = "")
            }
        }
        server.start()
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settings = ExtensionSettingsStore(context)
            val repository = ExtensionStoreRepository(
                client = ExtensionStoreClient(NetworkHelper(context, "test"), Json { ignoreUnknownKeys = true }),
                settings = settings,
            )
            val url = server.urlFor("/index.pb")

            val first = repository.refresh(url).getOrThrow()
            val cached = repository.index.value
            check(cached != null)
            val second = repository.refresh(url).getOrThrow()

            assertEquals(2, server.requests.size)
            assertEquals(first, second)
            assertEquals(cached, repository.index.value)
            val validator = settings.storeHttpValidator(url)
            assertEquals("\"v1\"", validator.etag)
            assertEquals("Wed, 09 Dec 2026 00:00:00 GMT", validator.lastModified)

            val firstHeaders = server.requests[0]
            val secondHeaders = server.requests[1]
            assertNull(firstHeaders["if-none-match"])
            assertNull(firstHeaders["if-modified-since"])
            assertEquals("\"v1\"", secondHeaders["if-none-match"])
            assertEquals("Wed, 09 Dec 2026 00:00:00 GMT", secondHeaders["if-modified-since"])
        } finally {
            server.stop()
        }
    }

    @Test
    fun `fetchConditional 304 output no index`() = runBlocking {
        val server = TinyServer(maxRequests = 1) { rawResponse(status = "304 Not Modified", body = "") }
        server.start()
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val client = ExtensionStoreClient(NetworkHelper(context, "test"), Json { ignoreUnknownKeys = true })
            val result = client.fetchConditional(server.urlFor("/index.pb"), etag = "\"x\"", lastModified = "yesterday")
            assertTrue(result.notModified)
            assertNull(result.index)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `repository cold start does not send conditional headers`() = runBlocking {
        val server = TinyServer(maxRequests = 1) { rawResponse(status = "200 OK", body = "[]") }
        server.start()
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settings = ExtensionSettingsStore(context)
            val repository = ExtensionStoreRepository(
                client = ExtensionStoreClient(NetworkHelper(context, "test"), Json { ignoreUnknownKeys = true }),
                settings = settings,
            )
            val url = server.urlFor("/index.pb")
            // Persisted DataStore validators are present but `_index == null`.
            settings.setStoreHttpValidator(url, "\"old\"", "old-date")

            val result = repository.refresh(url).getOrThrow()

            assertTrue(result.extensions.isEmpty())
            assertTrue(repository.index.value != null)
            assertEquals(1, server.requests.size)
            assertNull(server.requests.single()["if-none-match"])
            assertNull(server.requests.single()["if-modified-since"])
        } finally {
            server.stop()
        }
    }

    private fun rawResponse(status: String, body: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val headerLines = buildList {
            add("HTTP/1.1 $status")
            add("Content-Type: application/json")
            add("Content-Length: ${bodyBytes.size}")
            add("Connection: close")
            headers.forEach { (name, value) -> add("$name: $value") }
            add("")
            add("")
        }.joinToString("\r\n")
        return headerLines.toByteArray(Charsets.UTF_8) + bodyBytes
    }

    private class TinyServer(
        private val maxRequests: Int,
        private val responseFor: (Int) -> ByteArray,
    ) {
        private val socket = ServerSocket(0)
        private var worker: Thread? = null
        val requests = CopyOnWriteArrayList<Map<String, String>>()

        fun urlFor(path: String): String = "http://127.0.0.1:${socket.localPort}$path"

        fun start() {
            socket.soTimeout = 5_000
            worker = thread(start = true, isDaemon = true, name = "tiny-http-test") {
                runCatching {
                    repeat(maxRequests) { index ->
                        socket.accept().use { client ->
                            client.soTimeout = 5_000
                            val reader = client.getInputStream().bufferedReader()
                            // Request line.
                            reader.readLine()
                            val headers = mutableMapOf<String, String>()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                val separator = line.indexOf(':')
                                if (separator > 0) {
                                    headers[line.substring(0, separator).trim().lowercase()] =
                                        line.substring(separator + 1).trim()
                                }
                            }
                            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                            if (contentLength > 0) {
                                val body = CharArray(contentLength)
                                reader.read(body, 0, contentLength)
                            }
                            requests += headers
                            val response = responseFor(index + 1)
                            client.getOutputStream().write(response)
                            client.getOutputStream().flush()
                        }
                    }
                }
            }
        }

        fun stop() {
            runCatching { socket.close() }
            worker?.join(500)
        }
    }
}
