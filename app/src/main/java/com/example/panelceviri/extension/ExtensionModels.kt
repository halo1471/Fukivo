package com.example.panelceviri.extension

import eu.kanade.tachiyomi.source.Source

/** Uzanti icerik uyarisi. */
enum class ExtensionContentWarning {
    SAFE,
    MIXED,
    NSFW,
}

/** Uzanti yuklenemediginde gosterilen neden. */
enum class ExtensionFailureReason(val label: String) {
    UNSUPPORTED_LIB_VERSION("Desteklenmeyen extension-lib surumu"),
    UNTRUSTED("Guvenilmemis imza"),
    UNSIGNED("Imzasiz APK"),
    MALFORMED("Bozuk uzanti metadata'si"),
    NO_SOURCES("Kaynak sinifi bulunamadi"),
    LOAD_ERROR("Sinif yukleme hatasi"),
    HASH_ERROR("APK ozeti hesaplanamadi"),
    SCAN_ERROR("Uzanti taranamadi"),
}

/** Uzantinin extension-lib surumu. Float karsilastirmasi yapilmaz. */
data class LibVersion(
    val major: Int,
    val minor: Int,
) : Comparable<LibVersion> {

    override fun compareTo(other: LibVersion): Int {
        val majorDiff = major.compareTo(other.major)
        return if (majorDiff != 0) majorDiff else minor.compareTo(other.minor)
    }

    override fun toString(): String = "$major.$minor"

    companion object {
        private val PATTERN = Regex("""^(\d+)(?:\.(\d+))?""")

        val SUPPORTED: Set<LibVersion> = setOf(LibVersion(1, 6))

        /**
         * `Float` metadata once `toString()` ile metne cevrilir; ardindan
         * `(major, minor)` tam sayilari olarak ayristirilir.
         */
        fun parse(raw: Any?): LibVersion? {
            val text = raw?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return null

            val match = PATTERN.find(text) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            return LibVersion(major, minor)
        }
    }
}

/** Cihazda bulunan bir uzantinin host tarafindaki temsili. */
data class HostExtension(
    val name: String,
    val pkgName: String,
    val versionName: String,
    val versionCode: Long,
    val libVersion: LibVersion?,
    val contentWarning: ExtensionContentWarning,
    /** Imza sertifikasi SHA-256 ozeti (guven anahtari). */
    val signatureHash: String?,
    val apkPath: String?,
    val sources: List<Source>,
    val failureReason: ExtensionFailureReason? = null,
    val failureDetails: String? = null,
) {
    val isLoaded: Boolean get() = failureReason == null

    val isUntrusted: Boolean get() = failureReason == ExtensionFailureReason.UNTRUSTED

    val libVersionText: String get() = libVersion?.toString() ?: "-"

    fun hasSource(source: Source): Boolean = sources.any { it.id == source.id }
}
