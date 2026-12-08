package com.example.panelceviri.extension

import kotlin.coroutines.cancellation.CancellationException

/** Tek paketin sistem kaldırma akışının sonucu. */
enum class UninstallOutcome {
    REMOVED,
    CANCELLED,
    FAILED,
    NOT_FOUND,
}

data class UninstallResult(
    val pkgName: String,
    val outcome: UninstallOutcome,
    val message: String? = null,
)

data class UninstallSummary(
    val removed: Int,
    val cancelled: Int,
    val failed: Int,
    val notFound: Int = 0,
    val results: List<UninstallResult> = emptyList(),
) {
    fun userMessage(): String = buildList {
        add("$removed kaldırıldı")
        add("$cancelled iptal edildi")
        if (failed > 0) add("$failed başarısız")
        if (notFound > 0) add("$notFound zaten kurulu değil")
    }.joinToString(", ")
}

/**
 * Paket başına sıralı kaldırma kuyruğu.
 *
 * Bir paket iptal edilirse/reddedilirse/başarısızsa sıradaki pakete geçilir.
 * Kullanıcının tek bir sistem onayını iptal etmesi kuyruğun kendi [CancellationException]'ı değildir.
 */
object SequentialUninstaller {

    suspend fun run(
        pkgNames: List<String>,
        uninstallOne: suspend (String) -> UninstallOutcome,
    ): UninstallSummary {
        val packages = pkgNames
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (packages.isEmpty()) {
            return UninstallSummary(removed = 0, cancelled = 0, failed = 0)
        }

        val results = mutableListOf<UninstallResult>()
        for (pkgName in packages) {
            val outcome = try {
                uninstallOne(pkgName)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                UninstallOutcome.FAILED
            }
            results += UninstallResult(pkgName = pkgName, outcome = outcome)
        }

        return UninstallSummary(
            removed = results.count { it.outcome == UninstallOutcome.REMOVED },
            cancelled = results.count { it.outcome == UninstallOutcome.CANCELLED },
            failed = results.count { it.outcome == UninstallOutcome.FAILED },
            notFound = results.count { it.outcome == UninstallOutcome.NOT_FOUND },
            results = results.toList(),
        )
    }
}

/** `ACTION_DELETE + ActivityResult` sonucu + PackageManager kontrolü eşlemesi. */
fun classifyUninstallResult(
    resultCode: Int,
    packageInstalledAfter: Boolean,
    cancelledResultCode: Int = 0,
): UninstallOutcome {
    if (!packageInstalledAfter) return UninstallOutcome.REMOVED
    if (resultCode == cancelledResultCode) return UninstallOutcome.CANCELLED
    return UninstallOutcome.FAILED
}
