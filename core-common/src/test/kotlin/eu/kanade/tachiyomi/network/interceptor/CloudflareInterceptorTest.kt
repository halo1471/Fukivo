package eu.kanade.tachiyomi.network.interceptor

import eu.kanade.tachiyomi.network.AndroidCookieJar
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cloudflare olmayan yanitlarda interceptor'in hicbir seye karismadigini
 * dogrular: yanit aynen doner, dogrulama ekrani acilmaz (cerez jar'i ve
 * verifier hic kullanilmaz).
 */
class CloudflareInterceptorTest {

    private val request = Request.Builder()
        .url("https://manhwaread.example/?s=&sort=popular")
        .header("User-Agent", "test-agent")
        .build()

    private class CallCounter {
        val proceedCount = AtomicInteger(0)
    }

    /**
     * Gercek OkHttp zinciri: son interceptor sabit yaniti dondurur, boylece
     * aga cikilmaz ama interceptor'lar normal sirayla calisir.
     */
    private fun execute(
        code: Int,
        cfMitigated: String? = null,
        server: String? = null,
    ): Pair<Response, Int> {
        val counter = CallCounter()

        val terminal = Interceptor { chain ->
            counter.proceedCount.incrementAndGet()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("test")
                .body(BODY.toResponseBody("text/html".toMediaType()))
                .apply {
                    if (server != null) header("Server", server)
                    if (cfMitigated != null) header("cf-mitigated", cfMitigated)
                }
                .build()
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(CloudflareInterceptor(AndroidCookieJar()) { "test-agent" })
            .addInterceptor(terminal)
            .build()

        val response = client.newCall(request).execute()
        return response to counter.proceedCount.get()
    }

    private fun assertUntouched(
        code: Int,
        cfMitigated: String? = null,
        server: String? = null,
    ) {
        val (response, proceedCount) = execute(code, cfMitigated, server)

        assertEquals("Yanit kodu degismemeli", code, response.code)
        assertEquals("Govde degismemeli", BODY, response.body.string())
        assertEquals("Istek yalnizca bir kez yapilmali", 1, proceedCount)
        assertFalse(response.isCloudflareChallenge())
        response.close()
    }

    @Test
    fun `basarili yanit hic dokunulmadan doner`() {
        assertUntouched(code = 200, server = "cloudflare")
    }

    @Test
    fun `duz 403 cloudflare sunucusunda challenge sayilmaz`() {
        assertUntouched(code = 403, server = "cloudflare")
    }

    @Test
    fun `challenge basligi olmayan 503 dokunulmadan doner`() {
        assertUntouched(code = 503, server = "cloudflare-nginx")
    }

    @Test
    fun `404 dokunulmadan doner`() {
        assertUntouched(code = 404, server = "cloudflare")
    }

    @Test
    fun `challenge basligi olsa da cloudflare olmayan sunucu ele alinmaz`() {
        assertUntouched(code = 403, cfMitigated = "challenge", server = "nginx")
    }

    @Test
    fun `cf-mitigated challenge ve cloudflare birlikte challenge sayilir`() {
        assertTrue(CloudflareChallenge.isChallenge(403, "challenge", "cloudflare"))
        assertTrue(CloudflareChallenge.isChallenge(503, "challenge", null))
    }

    @Test
    fun `challenge olmayan yanitlar tespit edilmez`() {
        assertFalse(CloudflareChallenge.isChallenge(200, "challenge", "cloudflare"))
        assertFalse(CloudflareChallenge.isChallenge(403, null, "cloudflare"))
        assertFalse(CloudflareChallenge.isChallenge(403, "managed", "cloudflare"))
        assertFalse(CloudflareChallenge.isChallenge(403, "challenge", "nginx"))
        assertFalse(CloudflareChallenge.isChallenge(503, "challenge", "nginx"))
    }

    private companion object {
        const val BODY = "<html><body>test</body></html>"
    }
}
