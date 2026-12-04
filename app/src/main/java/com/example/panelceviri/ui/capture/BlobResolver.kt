package com.example.panelceviri.ui.capture

import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

/** WebView köprü adı; blob indirme JS'i bu ada konuşur. */
internal const val BLOB_BRIDGE_NAME = "PanelCeviriBlob"

/** WebView içindeki blob verisini parça parça Kotlin tarafına aktaran köprü. */
interface BlobDownloadListener {
    fun onChunk(requestId: String, chunk: String)
    fun onDone(requestId: String, mimeType: String)
    fun onError(requestId: String, message: String)
}

class BlobBridge : BlobDownloadListener {

    @Volatile
    var target: BlobDownloadListener? = null

    @JavascriptInterface
    override fun onChunk(requestId: String, chunk: String) {
        target?.onChunk(requestId, chunk)
    }

    @JavascriptInterface
    override fun onDone(requestId: String, mimeType: String) {
        target?.onDone(requestId, mimeType)
    }

    @JavascriptInterface
    override fun onError(requestId: String, message: String) {
        target?.onError(requestId, message)
    }
}

/**
 * `blob:` URL'lerini WebView içinde `fetch` ile okuyup base64 parçaları hâlinde
 * köprüye aktarır. WebView indirme bitene kadar yaşamalıdır. Sonuç URL -> data
 * URL eşlemesidir; başarısız blob'lar `null` değer alır.
 */
class BlobResolver(
    private val webView: WebView,
    private val bridge: BlobBridge,
    private val onFinished: (Map<String, String?>) -> Unit,
) : BlobDownloadListener {

    private val lock = Any()
    private val chunks = mutableMapOf<String, StringBuilder>()
    private val requestToUrl = mutableMapOf<String, String>()
    private val results = mutableMapOf<String, String?>()
    private var pending = 0
    private var finished = false

    fun start(urls: List<String>) {
        if (urls.isEmpty()) {
            finishWith(emptyMap())
            return
        }
        synchronized(lock) {
            pending = urls.size
            finished = false
        }
        bridge.target = this
        urls.forEachIndexed { index, url ->
            val requestId = "blob-$index-${System.nanoTime()}"
            synchronized(lock) { requestToUrl[requestId] = url }
            webView.post {
                webView.evaluateJavascript(script(requestId, url), null)
            }
        }
    }

    override fun onChunk(requestId: String, chunk: String) {
        synchronized(lock) {
            chunks.getOrPut(requestId) { StringBuilder() }.append(chunk)
        }
    }

    override fun onDone(requestId: String, mimeType: String) {
        var snapshot: Map<String, String?>? = null
        synchronized(lock) {
            val url = requestToUrl[requestId]
            if (url != null) {
                val payload = chunks[requestId]?.toString().orEmpty()
                val mime = mimeType.substringBefore(';').trim()
                    .ifBlank { "application/octet-stream" }
                results[url] = if (payload.isEmpty()) {
                    null
                } else {
                    "data:$mime;base64,$payload"
                }
            }
            chunks.remove(requestId)
            pending -= 1
            if (pending <= 0) {
                snapshot = completeLocked()
            }
        }
        snapshot?.let(onFinished)
    }

    override fun onError(requestId: String, message: String) {
        var snapshot: Map<String, String?>? = null
        synchronized(lock) {
            val url = requestToUrl[requestId]
            if (url != null) results[url] = null
            chunks.remove(requestId)
            pending -= 1
            if (pending <= 0) {
                snapshot = completeLocked()
            }
        }
        snapshot?.let(onFinished)
    }

    /** Ekran kapanırken çağrılır; geri çağırma tetiklemez. */
    fun abandon() {
        synchronized(lock) {
            finished = true
            bridge.target = null
            chunks.clear()
            requestToUrl.clear()
            results.clear()
        }
    }

    private fun completeLocked(): Map<String, String?>? {
        if (finished) return null
        finished = true
        bridge.target = null
        return results.toMap()
    }

    private fun finishWith(values: Map<String, String?>) {
        val shouldNotify = synchronized(lock) {
            if (finished) {
                false
            } else {
                finished = true
                bridge.target = null
                true
            }
        }
        if (shouldNotify) onFinished(values)
    }

    private fun script(requestId: String, url: String): String {
        val quotedId = JSONObject.quote(requestId)
        val quotedUrl = JSONObject.quote(url)
        return """
            (function () {
              var id = $quotedId;
              var url = $quotedUrl;
              var bridge = window.$BLOB_BRIDGE_NAME;
              if (!bridge) { return; }
              fetch(url, { credentials: 'include' }).then(function (response) {
                return response.blob();
              }).then(function (blob) {
                var reader = new FileReader();
                reader.onloadend = function () {
                  try {
                    var result = reader.result || '';
                    var comma = result.indexOf(',');
                    var mime = comma >= 0
                      ? result.substring(5, comma).split(';')[0]
                      : (blob.type || 'application/octet-stream');
                    var payload = comma >= 0 ? result.substring(comma + 1) : '';
                    var chunkSize = 524288;
                    for (var offset = 0; offset < payload.length; offset += chunkSize) {
                      bridge.onBlobChunk(id, payload.substring(offset, offset + chunkSize));
                    }
                    bridge.onBlobDone(id, mime);
                  } catch (error) {
                    bridge.onBlobError(id, String(error));
                  }
                };
                reader.onerror = function () {
                  bridge.onBlobError(id, String(reader.error));
                };
                reader.readAsDataURL(blob);
              }).catch(function (error) {
                bridge.onBlobError(id, String(error));
              });
            })();
        """.trimIndent()
    }
}
