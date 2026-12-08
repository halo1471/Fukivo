package com.example.panelceviri.extension

import com.example.panelceviri.extension.HostExtension

/** Eklenti ayrıntıları ve trust kararları için saf yardımcılar. */
enum class ExtensionTrustStatus {
    TRUSTED,
    UNTRUSTED,
    UNSIGNED,
    UNKNOWN,
    NOT_AVAILABLE,
}

data class ExtensionSourceDetail(
    val name: String,
    val lang: String,
    val nsfw: Boolean?,
)

fun extensionTrustStatus(
    extension: HostExtension,
    trustedSignatures: Set<String>,
    storeSigningKeys: Set<String>,
): ExtensionTrustStatus {
    if (extension.failureReason == ExtensionFailureReason.UNSIGNED) return ExtensionTrustStatus.UNSIGNED
    if (extension.isUntrusted) return ExtensionTrustStatus.UNTRUSTED

    val signature = extension.signatureHash?.let(SignatureHasher::normalizeKey).orEmpty()
    if (signature.isEmpty()) {
        return if (extension.isLoaded) ExtensionTrustStatus.TRUSTED else ExtensionTrustStatus.UNKNOWN
    }

    val trusted = trustedSignatures.map(SignatureHasher::normalizeKey).toSet()
    val stores = storeSigningKeys.map(SignatureHasher::normalizeKey).toSet()
    return if (signature in trusted || signature in stores || extension.isLoaded) {
        ExtensionTrustStatus.TRUSTED
    } else {
        ExtensionTrustStatus.UNKNOWN
    }
}

/** Bu kartın imzasını paylaşan, başka kurulu eklentiler. */
fun sharedInstalledExtensions(
    extension: HostExtension,
    installedExtensions: List<HostExtension>,
): List<HostExtension> {
    val signature = extension.signatureHash?.let(SignatureHasher::normalizeKey).orEmpty()
    if (signature.isEmpty()) return emptyList()

    return installedExtensions.filter { other ->
        other.pkgName != extension.pkgName &&
            other.signatureHash?.let(SignatureHasher::normalizeKey).orEmpty() == signature
    }
}

fun sharedStoreSigningKey(
    extension: HostExtension,
    storeSigningKeys: Set<String>,
): Boolean {
    val signature = extension.signatureHash?.let(SignatureHasher::normalizeKey).orEmpty()
    if (signature.isEmpty()) return false
    return signature in storeSigningKeys.map(SignatureHasher::normalizeKey).toSet()
}

fun sharedTrustedSigningKey(
    extension: HostExtension,
    trustedSignatures: Set<String>,
): Boolean {
    val signature = extension.signatureHash?.let(SignatureHasher::normalizeKey).orEmpty()
    if (signature.isEmpty()) return false
    return signature in trustedSignatures.map(SignatureHasher::normalizeKey).toSet()
}

fun extensionContentWarningLabel(contentWarning: ExtensionContentWarning): String = when (contentWarning) {
    ExtensionContentWarning.SAFE -> "Güvenli"
    ExtensionContentWarning.MIXED -> "Karma"
    ExtensionContentWarning.NSFW -> "NSFW"
}

fun sourceNsfw(contentWarning: ExtensionContentWarning): Boolean? = when (contentWarning) {
    ExtensionContentWarning.SAFE -> false
    ExtensionContentWarning.NSFW -> true
    ExtensionContentWarning.MIXED -> null
}

fun extensionSourceDetails(extension: HostExtension): List<ExtensionSourceDetail> =
    extension.sources.map { source ->
        ExtensionSourceDetail(
            name = source.name,
            lang = source.lang.ifBlank { "all" },
            nsfw = sourceNsfw(extension.contentWarning),
        )
    }
