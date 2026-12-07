package com.example.panelceviri.extension

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import com.example.panelceviri.extension.cloudflare.CloudflareLauncher
import eu.kanade.tachiyomi.network.CloudflareVerifierHolder
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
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

    lateinit var networkHelper: NetworkHelper
        private set

    /** OkHttp ve WebView ayni degeri kullanir; tanilamada karsilastirilir. */
    lateinit var webViewUserAgent: String
        private set

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun initialize(application: Application) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return

            val userAgent = resolveUserAgent(application)
            val helper = NetworkHelper(application, userAgent)

            val scope = InjektScope(DefaultRegistrar())
            scope.addSingleton(typeRef(Application::class.java), application)
            scope.addSingleton(typeRef(Context::class.java), application)
            scope.addSingleton(typeRef(NetworkHelper::class.java), helper)
            scope.addSingleton(typeRef(Json::class.java), json)
            scope.addSingleton(typeRef(JavaScriptEngine::class.java), JavaScriptEngine(application))
            Injekt = scope

            networkHelper = helper
            webViewUserAgent = userAgent
            CloudflareVerifierHolder.verifier = CloudflareLauncher(application)
            initialized = true
        }
    }

    private fun <T : Any> typeRef(cls: Class<T>): TypeReference<T> =
        object : TypeReference<T> {
            override val type: Type
                get() = cls
        }

    private fun resolveUserAgent(context: Context): String = runCatching {
        WebSettings.getDefaultUserAgent(context)
    }.getOrElse {
        System.getProperty("http.agent") ?: "Mozilla/5.0 (Linux; Android)"
    }
}
