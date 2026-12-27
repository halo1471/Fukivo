package com.fukivo.app.extension

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import com.fukivo.app.extension.cloudflare.CloudflareLauncher
import eu.kanade.tachiyomi.network.CloudflareVerifierHolder
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.TypeReference
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.lang.reflect.Type

/**
 * Uzanti API'sinin ihtiyac duydugu Injekt ve ag altyapisini kurar.
 */
object HostEnvironment {

    @Volatile
    private var initialized = false

    @Volatile
    private var resolvedUserAgent: String = ""

    lateinit var networkHelper: NetworkHelper
        private set

    /** OkHttp ve WebView ayni degeri kullanir; tanilamada karsilastirilir. */
    val webViewUserAgent: String
        get() = resolvedUserAgent.ifBlank { fallbackUserAgent() }

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun initialize(application: Application) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return

            // Never call WebSettings.getDefaultUserAgent on the main thread:
            // it initializes Chromium and costs hundreds of ms on cold start.
            val userAgent = fallbackUserAgent()
            resolvedUserAgent = userAgent
            val helper = NetworkHelper(application) { resolvedUserAgent }

            val scope = InjektScope(DefaultRegistrar())
            scope.addSingleton(typeRef(Application::class.java), application)
            scope.addSingleton(typeRef(Context::class.java), application)
            scope.addSingleton(typeRef(NetworkHelper::class.java), helper)
            scope.addSingleton(typeRef(Json::class.java), json)
            scope.addSingleton(typeRef(JavaScriptEngine::class.java), JavaScriptEngine(application))
            Injekt = scope

            networkHelper = helper
            CloudflareVerifierHolder.verifier = CloudflareLauncher(application)
            initialized = true
        }
    }

    /** Resolves WebView's real UA off the critical startup path. */
    suspend fun warmUpUserAgent(context: Context) {
        val resolved = withContext(Dispatchers.IO) {
            runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
        }
        if (!resolved.isNullOrBlank()) {
            resolvedUserAgent = resolved
        }
    }

    private fun fallbackUserAgent(): String =
        System.getProperty("http.agent") ?: "Mozilla/5.0 (Linux; Android)"

    private fun <T : Any> typeRef(cls: Class<T>): TypeReference<T> =
        object : TypeReference<T> {
            override val type: Type
                get() = cls
        }
}
