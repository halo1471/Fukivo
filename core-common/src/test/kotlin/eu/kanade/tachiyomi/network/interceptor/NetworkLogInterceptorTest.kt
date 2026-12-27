package eu.kanade.tachiyomi.network.interceptor

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkLogInterceptorTest {

    @Test
    fun `sorgu parametreleri log icin maskelenir`() {
        assertEquals(
            "https://api.example.com/v1/chat?***",
            maskUrlForLog("https://api.example.com/v1/chat?api_key=secret&token=abc".toHttpUrl()),
        )
        assertEquals(
            "http://192.168.1.5:8080/translate?***",
            maskUrlForLog("http://192.168.1.5:8080/translate?q=gizli".toHttpUrl()),
        )
    }

    @Test
    fun `sorgusuz adres oldugu gibi kalir`() {
        assertEquals(
            "https://api.example.com/v1/models",
            maskUrlForLog("https://api.example.com/v1/models".toHttpUrl()),
        )
    }

    @Test
    fun `kullanici bilgisi parca ve varsayilan port loglanmaz`() {
        assertEquals(
            "https://api.example.com:8443/v1/chat?***",
            maskUrlForLog("https://user:pass@api.example.com:8443/v1/chat?token=abc#frag".toHttpUrl()),
        )
        assertEquals(
            "https://api.example.com/v1/models",
            maskUrlForLog("https://user:pass@api.example.com:443/v1/models#frag".toHttpUrl()),
        )
    }
}
