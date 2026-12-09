package com.example.panelceviri.extension.store

import com.example.panelceviri.extension.HostExtension
import com.example.panelceviri.extension.LibVersion
import kotlin.coroutines.cancellation.CancellationException

data class ExtensionUpdate(
    val installed: HostExtension,
    val available: AvailableExtension,
) {
    val pkgName: String get() = available.pkgName
    val currentVersionCode: Long get() = installed.versionCode
    val currentVersionName: String get() = installed.versionName
    val newVersionCode: Long get() = available.versionCode
    val newVersionName: String get() = available.versionName
}

fun supportedLibVersion(libVersion: String?): Boolean =
    LibVersion.parse(libVersion) in LibVersion.SUPPORTED

fun repoVersionIsNewer(repoVersionCode: Long, installedVersionCode: Long): Boolean =
    repoVersionCode > installedVersionCode

fun isExtensionUpdate(installed: HostExtension, repo: AvailableExtension): Boolean =
    repo.pkgName == installed.pkgName &&
        repoVersionIsNewer(repo.versionCode, installed.versionCode) &&
        supportedLibVersion(repo.libVersion)

fun findExtensionUpdates(
    installed: List<HostExtension>,
    available: List<AvailableExtension>,
): List<ExtensionUpdate> {
    val installedByPkg = installed.associateBy { it.pkgName }
    return available
        .mapNotNull { repo ->
            val current = installedByPkg[repo.pkgName] ?: return@mapNotNull null
            if (isExtensionUpdate(current, repo)) ExtensionUpdate(current, repo) else null
        }
        .distinctBy { it.pkgName }
        .sortedBy { it.name.lowercase() }
}

private val ExtensionUpdate.name: String get() = available.name.ifBlank { pkgName }

enum class ExtensionUpdateOutcome {
    UPDATED,
    CANCELLED,
    FAILED,
    SIGNATURE_MISMATCH,
    NOT_FOUND,
    SKIPPED,
}

data class ExtensionUpdateProgress(
    val current: Int = 0,
    val total: Int = 0,
    val pkgName: String? = null,
) {
    val label: String get() = if (total <= 0) "" else "${current.coerceIn(0, total)}/$total"
}

data class ExtensionUpdateSummary(
    val updated: Int = 0,
    val cancelled: Int = 0,
    val failed: Int = 0,
    val signatureMismatch: Int = 0,
    val notFound: Int = 0,
    val skipped: Int = 0,
    val results: List<Pair<String, ExtensionUpdateOutcome>> = emptyList(),
) {
    fun userMessage(): String = buildList {
        if (updated > 0) add("$updated güncellendi")
        if (cancelled > 0) add("$cancelled iptal edildi")
        if (failed > 0) add("$failed başarısız")
        if (signatureMismatch > 0) add("$signatureMismatch imza uyuşmazlığı")
        if (notFound > 0) add("$notFound zaten kaldırıldı")
        if (skipped > 0) add("$skipped atlandı")
        if (isEmpty()) add("0 güncellendi, 0 iptal edildi")
    }.joinToString(", ")
}

object SequentialExtensionUpdateQueue {

    suspend fun run(
        updates: List<ExtensionUpdate>,
        installOne: suspend (ExtensionUpdate) -> ExtensionUpdateOutcome,
        onProgress: (ExtensionUpdateProgress) -> Unit = {},
    ): ExtensionUpdateSummary {
        val packages = updates.distinctBy { it.available.pkgName }
        val total = packages.size
        if (total == 0) return ExtensionUpdateSummary()

        val results = mutableListOf<Pair<String, ExtensionUpdateOutcome>>()
        onProgress(ExtensionUpdateProgress(current = 0, total = total))

        packages.forEachIndexed { index, update ->
            val outcome = try {
                installOne(update)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                ExtensionUpdateOutcome.FAILED
            }
            results += update.pkgName to outcome
            onProgress(
                ExtensionUpdateProgress(
                    current = index + 1,
                    total = total,
                    pkgName = update.pkgName,
                ),
            )
        }

        return ExtensionUpdateSummary(
            updated = results.count { it.second == ExtensionUpdateOutcome.UPDATED },
            cancelled = results.count { it.second == ExtensionUpdateOutcome.CANCELLED },
            failed = results.count { it.second == ExtensionUpdateOutcome.FAILED },
            signatureMismatch = results.count { it.second == ExtensionUpdateOutcome.SIGNATURE_MISMATCH },
            notFound = results.count { it.second == ExtensionUpdateOutcome.NOT_FOUND },
            skipped = results.count { it.second == ExtensionUpdateOutcome.SKIPPED },
            results = results.toList(),
        )
    }
}

const val EXTENSION_SIGNATURE_MISMATCH_MESSAGE = "İmza uyuşmazlığı nedeniyle engellendi"
