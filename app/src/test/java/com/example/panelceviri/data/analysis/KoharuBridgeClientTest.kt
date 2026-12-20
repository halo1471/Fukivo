package com.example.panelceviri.data.analysis

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Koharu köprü istemcisi: gerçek HTTP üzerinden (saf JVM mini sunucu). */
class KoharuBridgeClientTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: MiniHttpServer
    private val client = KoharuBridgeClient(OkHttpClient())

    private var healthStatus = 200
    private var healthBody = """{"ok":true,"koharu_ready":true,"bridge_version":1,"koharu_url":"x"}"""
    private var processStatus = 200
    private var processBody = """
        {"ok":true,"width":800,"height":1200,"duration_ms":2850,
         "bubbles":[{"left":10,"top":20,"right":110,"bottom":60,"text":"HELLO","is_sfx":false,
                     "text_color":"#000000"}],
         "inpainted_image_base64":"aGVsbG8=","inpainted_mime":"image/png"}
    """.trimIndent()

    private var healthRequests = 0
    @Volatile
    private var processRequests = 0
    @Volatile
    private var processDelayMs = 0L
    private var lastToken: String? = null
    private var lastProcessQuery: String? = null
    private var lastProcessBody: ByteArray? = null
    private var lastProcessContentType: String? = null
    private var lastProcessBlocksHeader: String? = null

    @Before
    fun setUp() {
        server = MiniHttpServer { request ->
            when {
                request.path == "/health" -> {
                    healthRequests++
                    lastToken = request.headers["x-bridge-token"]
                    MiniResponse(healthStatus, "application/json", healthBody)
                }
                request.path == "/process_page" -> {
                    processRequests++
                    lastToken = request.headers["x-bridge-token"]
                    lastProcessQuery = request.query
                    lastProcessContentType = request.headers["content-type"]
                    lastProcessBody = request.body
                    lastProcessBlocksHeader = request.headers["x-bridge-blocks"]
                    val delayMs = processDelayMs
                    if (delayMs > 0) Thread.sleep(delayMs)
                    MiniResponse(processStatus, "application/json", processBody)
                }
                else -> MiniResponse(404, "application/json", """{"ok":false}""")
            }
        }
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun baseUrl(): String = "http://127.0.0.1:${server.port}"

    private fun pageFile() = temp.newFile("page.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

    @Test
    fun `health hazir ve koharu kapali ayirt edilir`() = runBlocking {
        assertEquals(KoharuHealthResult.Ready, client.checkHealth(baseUrl(), ""))
        healthBody = """{"ok":true,"koharu_ready":false}"""
        assertEquals(KoharuHealthResult.BridgeUpKoharuClosed, client.checkHealth(baseUrl(), ""))
        healthStatus = 401
        assertEquals(KoharuHealthResult.Unauthorized, client.checkHealth(baseUrl(), "token"))
        assertEquals("token", lastToken)
    }

    @Test
    fun `health ulasilamazsa unreachable doner`() = runBlocking {
        server.close()
        val result = client.checkHealth(baseUrl(), "")
        assertTrue("gercek: $result", result is KoharuHealthResult.Unreachable)
    }

    @Test
    fun `process page yanitini cozer ve mime ile gonderir`() = runBlocking {
        val response = client.processPage(baseUrl(), "secret", pageFile().absolutePath, includeSfx = false)
        assertNotNull(response)
        assertEquals(800, response!!.width)
        assertEquals(1200, response.height)
        assertEquals(2850L, response.durationMs)
        assertEquals(1, response.bubbles.size)
        assertEquals("HELLO", response.bubbles[0].text)
        assertEquals("aGVsbG8=", response.inpaintedImageBase64)
        assertEquals("secret", lastToken)
        assertTrue("sorgu: $lastProcessQuery", lastProcessQuery!!.contains("mode=clean"))
        assertTrue("sorgu: $lastProcessQuery", lastProcessQuery!!.contains("include_sfx=0"))
        assertEquals("image/png", lastProcessContentType)
        assertEquals(3, lastProcessBody!!.size)
    }

    @Test
    fun `tam mod istegi ve translatedText isFullRendered cozumu`() = runBlocking {
        processBody = """
            {"ok":true,"mode":"full","width":800,"height":1200,"duration_ms":4200,
             "bubbles":[{"left":10,"top":20,"right":110,"bottom":60,"text":"HELLO",
                         "translated_text":"MERHABA","is_sfx":false}],
             "rendered_image_base64":"cmVuZGVy","is_full_rendered":true}
        """.trimIndent()
        val response = client.processPage(baseUrl(), "", pageFile().absolutePath, includeSfx = true, fullTranslate = true)
        assertNotNull(response)
        assertTrue("sorgu: $lastProcessQuery", lastProcessQuery!!.contains("mode=full"))
        assertTrue(response!!.isFullRendered)
        assertEquals("cmVuZGVy", response.renderedImageBase64)
        assertEquals("MERHABA", response.bubbles[0].translatedText)
        assertNull(response.inpaintedImageBase64)
    }

    @Test
    fun `stages sorgusu sirali gonderilir ve bilinmeyen stage elenir`() = runBlocking {
        val response = client.processPage(
            baseUrl = baseUrl(),
            token = "",
            pagePath = pageFile().absolutePath,
            includeSfx = true,
            stages = setOf("translate", "inpaint", "detect", "recognize", "render"),
        )
        assertNotNull(response)
        assertTrue("sorgu: $lastProcessQuery", lastProcessQuery!!.contains("stages=detect,recognize,inpaint,translate"))
        assertTrue("sorgu: $lastProcessQuery", !lastProcessQuery!!.contains("mode="))
        assertTrue("sorgu: $lastProcessQuery", lastProcessQuery!!.contains("include_sfx=1"))
        assertNull(lastProcessBlocksHeader)
    }

    @Test
    fun `bloklar base64 json header olarak gonderilir`() = runBlocking {
        val blocks = listOf(
            KoharuBlockDto(
                left = 10,
                top = 20,
                right = 110,
                bottom = 60,
                text = "HELLO",
                isSfx = true,
            ),
        )
        val response = client.processPage(
            baseUrl = baseUrl(),
            token = "",
            pagePath = pageFile().absolutePath,
            includeSfx = true,
            stages = setOf("inpaint", "translate"),
            blocks = blocks,
        )
        assertNotNull(response)
        val decoded = String(
            java.util.Base64.getDecoder().decode(lastProcessBlocksHeader!!),
            Charsets.UTF_8,
        )
        assertTrue("bloklar: $decoded", decoded.contains("\"text\":\"HELLO\""))
        assertTrue("bloklar: $decoded", decoded.contains("\"is_sfx\":true"))
        assertTrue("bloklar: $decoded", decoded.contains("\"right\":110"))
    }

    @Test
    fun `bos blok listesi header gondermez`() = runBlocking {
        client.processPage(
            baseUrl = baseUrl(),
            token = "",
            pagePath = pageFile().absolutePath,
            includeSfx = false,
            stages = setOf("detect", "recognize"),
            blocks = emptyList(),
        )
        assertNull(lastProcessBlocksHeader)
        assertTrue("sorgu: $lastProcessQuery", lastProcessQuery!!.contains("stages=detect,recognize"))
    }

    @Test
    fun `process page 503 ve gecersiz json null doner`() = runBlocking {
        val page = pageFile().absolutePath
        processStatus = 503
        assertNull(client.processPage(baseUrl(), "", page, includeSfx = true))
        processStatus = 200
        processBody = "bu json degil"
        assertNull(client.processPage(baseUrl(), "", page, includeSfx = true))
    }

    @Test
    fun `job iptali aktif http istegini keser ve devre kesiciyi acmaz`() = runBlocking {
        processDelayMs = 2_000
        val page = pageFile().absolutePath
        val job = launch(Dispatchers.IO) {
            client.processPage(baseUrl(), "", page, includeSfx = true)
        }
        // İstek sunucuya ulaşana kadar bekle; iptal gerçekten uçuştaki çağrıyı kessin.
        while (processRequests == 0) delay(10)
        val started = System.currentTimeMillis()
        job.cancelAndJoin()
        val elapsed = System.currentTimeMillis() - started
        assertTrue("iptal $elapsed ms sürdü", elapsed < 1_000)
        // Devre kesici açılmadı: sonraki istek yine sunucuya gider.
        processDelayMs = 0
        assertNotNull(client.processPage(baseUrl(), "", page, includeSfx = true))
        assertEquals(2, processRequests)
    }
}

internal data class MiniRequest(
    val method: String,
    val path: String,
    val query: String,
    val headers: Map<String, String>,
    val body: ByteArray,
)

internal data class MiniResponse(val status: Int, val contentType: String, val body: String)

/**
 * Testler için minik HTTP/1.1 sunucusu: istek satırı + başlıklar + gövdeyi okur,
 * `Connection: close` ile tek yanıt yazıp bağlantıyı kapatır.
 */
internal class MiniHttpServer(
    private val handler: (MiniRequest) -> MiniResponse,
) : AutoCloseable {

    private val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    @Volatile
    private var running = true

    val port: Int get() = serverSocket.localPort

    private val worker = thread(isDaemon = true, name = "mini-http") {
        while (running && !serverSocket.isClosed) {
            val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
            runCatching { serve(socket) }
            runCatching { socket.close() }
        }
    }

    private fun serve(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "")
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val index = line.indexOf(':')
            if (index > 0) {
                headers[line.substring(0, index).trim().lowercase()] =
                    line.substring(index + 1).trim()
            }
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(body, read, length - read)
            if (count <= 0) break
            read += count
        }
        val response = handler(MiniRequest(method, path, query, headers, body.copyOf(read)))
        write(socket.getOutputStream(), response)
    }

    private fun readLine(input: BufferedInputStream): String? {
        val builder = StringBuilder()
        while (true) {
            val value = input.read()
            if (value < 0) return if (builder.isEmpty()) null else builder.toString()
            if (value == '\n'.code) break
            if (value != '\r'.code) builder.append(value.toChar())
        }
        return builder.toString()
    }

    private fun write(output: OutputStream, response: MiniResponse) {
        val body = response.body.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 ${response.status} X\r\n" +
            "Content-Type: ${response.contentType}\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    override fun close() {
        running = false
        runCatching { serverSocket.close() }
        worker.join(2_000)
    }
}
