package com.example.panelceviri.ml.translation

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** OkHttp cagrisini IO uzerinde calistirip govdeyi dondurur. */
suspend fun OkHttpClient.executeText(request: Request): String = withContext(Dispatchers.IO) {
    newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
            throw TranslationHttpException(
                code = response.code,
                message = body.take(300).ifBlank { "HTTP ${response.code}" },
            )
        }
        body
    }
}

fun requireBody(body: String, engine: String): String {
    if (body.isBlank()) throw IOException("$engine bos yanit dondurdu.")
    return body
}
