package com.example.panelceviri.extension.debug

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HttpDiagnosticResult(
    val url: String,
    val code: Int?,
    val server: String?,
    val cfMitigated: String?,
    val bodyHead: String?,
    val error: String?,
)

object ExtensionDiagnostics {

    suspend fun testPopular(source: Source): Result<List<String>> = runCatching {
        withContext(Dispatchers.IO) {
            source.getPopularManga(1)
                .mangas
                .take(10)
                .map { it.title }
        }
    }

    suspend fun httpDiagnostic(network: NetworkHelper, url: String): HttpDiagnosticResult =
        withContext(Dispatchers.IO) {
            try {
                network.client.newCall(GET(url)).execute().use { response ->
                    val bodyHead = runCatching {
                        response.peekBody(2048).string().take(500)
                    }.getOrNull()

                    HttpDiagnosticResult(
                        url = url,
                        code = response.code,
                        server = response.header("Server"),
                        cfMitigated = response.header("cf-mitigated"),
                        bodyHead = bodyHead,
                        error = null,
                    )
                }
            } catch (throwable: Throwable) {
                HttpDiagnosticResult(
                    url = url,
                    code = null,
                    server = null,
                    cfMitigated = null,
                    bodyHead = null,
                    error = throwable.message ?: throwable.javaClass.name,
                )
            }
        }

    /**
     * `NoClassDefFoundError` / `ClassNotFoundException` zincirindeki sinif adini
     * `Host'ta eksik sinif: X` biciminde dondurur.
     */
    fun formatMissingClass(throwable: Throwable): String? {
        val missing = generateSequence(throwable) { it.cause }
            .firstNotNullOfOrNull { cause ->
                when (cause) {
                    is NoClassDefFoundError -> cause.message
                    is ClassNotFoundException -> cause.message
                    else -> null
                }
            }
            ?.substringBefore(' ')
            ?.replace('/', '.')
            ?.takeIf { it.isNotBlank() }
            ?: return null

        return "Host'ta eksik sinif: $missing"
    }

    fun formatFailure(throwable: Throwable): String {
        val missingClass = formatMissingClass(throwable)
        val details = buildString {
            append(throwable.message ?: throwable.javaClass.name)
            appendLine()
            appendLine()
            append(throwable.stackTraceToString())
        }
        return if (missingClass != null) "$missingClass\n\n$details" else details
    }
}
