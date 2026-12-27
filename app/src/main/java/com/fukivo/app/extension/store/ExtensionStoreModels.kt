@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.fukivo.app.extension.store

import com.fukivo.app.extension.ExtensionContentWarning
import com.fukivo.app.extension.LibVersion
import java.net.URI
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

val DEFAULT_STORE_URLS: List<String> = emptyList()

fun validateStoreRepositoryUrl(rawUrl: String): String? {
    val url = rawUrl.trim()
    if (url.isEmpty()) return "Depo URL'si boş olamaz."
    val uri = try {
        URI(url)
    } catch (_: Exception) {
        return "Geçerli bir HTTPS URL'si girin (https://...)."
    }
    if (!uri.scheme.equals("https", ignoreCase = true)) {
        return "Yalnızca HTTPS URL'leri kullanılabilir."
    }
    if (uri.host.isNullOrBlank()) {
        return "Geçerli bir HTTPS URL'si girin (https://...)."
    }
    val path = uri.path.orEmpty()
    if (!path.endsWith("/index.pb") && !path.endsWith("/index.min.json")) {
        return "URL /index.pb veya /index.min.json ile bitmelidir."
    }
    return null
}

fun normalizeStoreRepositoryUrl(rawUrl: String): String? =
    rawUrl.trim().takeIf { validateStoreRepositoryUrl(it) == null }

data class AvailableSource(
    val id: Long,
    val name: String,
    val lang: String,
    val baseUrl: String,
)

data class AvailableExtension(
    val name: String,
    val pkgName: String,
    val apkUrl: String,
    val iconUrl: String?,
    val libVersion: String,
    val versionCode: Long,
    val versionName: String,
    val lang: String,
    val contentWarning: ExtensionContentWarning,
    val sources: List<AvailableSource>,
    val storeName: String,
    val storeSigningKey: String,
)

data class StoreIndex(
    val storeName: String,
    val signingKey: String,
    val indexUrl: String,
    val extensions: List<AvailableExtension>,
)

@Serializable
data class NetworkExtensionStore(
    @ProtoNumber(1) val name: String = "",
    @ProtoNumber(2) val badgeLabel: String = "",
    @ProtoNumber(3) val signingKey: String = "",
    @ProtoNumber(4) val contact: Contact = Contact(),
    @ProtoNumber(5) val iconUrl: String? = null,
    @ProtoNumber(101) val extensionList: ExtensionList? = null,
    @ProtoNumber(102) val extensionListUrl: String? = null,
) {
    @Serializable
    data class Contact(
        @ProtoNumber(1) val website: String = "",
        @ProtoNumber(2) val discord: String? = null,
    )

    @Serializable
    data class ExtensionList(
        @ProtoNumber(1) val extensions: List<Extension> = emptyList(),
    )

    @Serializable
    data class Extension(
        @ProtoNumber(1) val name: String = "",
        @ProtoNumber(2) val packageName: String = "",
        @ProtoNumber(3) val resources: Resources = Resources(),
        @ProtoNumber(4) val extensionLib: String = "",
        @ProtoNumber(5) val versionCode: Long = 0,
        @ProtoNumber(6) val versionName: String = "",
        @ProtoNumber(7) val contentWarning: ContentWarning = ContentWarning.UNSPECIFIED,
        @ProtoNumber(8) val sources: List<Source> = emptyList(),
    )

    @Serializable
    data class Resources(
        @ProtoNumber(1) val apkUrl: String = "",
        @ProtoNumber(2) val iconUrl: String = "",
    )

    @Serializable
    data class Source(
        @ProtoNumber(1) val id: Long = 0,
        @ProtoNumber(2) val name: String = "",
        @ProtoNumber(3) val language: String = "",
        @ProtoNumber(4) val homeUrl: String = "",
        @ProtoNumber(5) val mirrorUrls: List<String> = emptyList(),
        @ProtoNumber(7) val message: String? = null,
    )

    @Serializable
    enum class ContentWarning {
        @ProtoNumber(0)
        @SerialName("CONTENT_WARNING_UNSPECIFIED")
        UNSPECIFIED,

        @ProtoNumber(1)
        @SerialName("CONTENT_WARNING_SAFE")
        SAFE,

        @ProtoNumber(2)
        @SerialName("CONTENT_WARNING_MIXED")
        MIXED,

        @ProtoNumber(3)
        @SerialName("CONTENT_WARNING_NSFW")
        NSFW,
    }
}

@Serializable
data class NetworkLegacyExtensionRepo(
    @SerialName("index_v2") val indexV2: String? = null,
    val meta: Meta = Meta(),
) {
    @Serializable
    data class Meta(
        val name: String = "",
        val shortName: String? = null,
        val website: String = "",
        val signingKeyFingerprint: String = "",
    )
}

@Serializable
data class NetworkLegacyExtension(
    val name: String,
    val pkg: String,
    val apk: String,
    val lang: String,
    val code: Long = 0,
    val version: String,
    val nsfw: Int = 0,
    val sources: List<Source>? = null,
) {
    @Serializable
    data class Source(
        val id: Long = 0,
        val lang: String = "",
        val name: String = "",
        val baseUrl: String = "",
    )
}

fun NetworkExtensionStore.toAvailableExtensions(): List<AvailableExtension> {
    val list = extensionList ?: return emptyList()
    return list.extensions.map { extension ->
        val languages = extension.sources.map { it.language }.toSet()
        AvailableExtension(
            name = extension.name,
            pkgName = extension.packageName,
            apkUrl = extension.resources.apkUrl,
            iconUrl = extension.resources.iconUrl.takeIf { it.isNotBlank() },
            libVersion = LibVersion.parse(extension.extensionLib)?.toString() ?: extension.extensionLib,
            versionCode = extension.versionCode,
            versionName = extension.versionName,
            lang = if (languages.size == 1) languages.first() else "all",
            contentWarning = extension.contentWarning.toExtensionContentWarning(),
            sources = extension.sources.map { source ->
                AvailableSource(
                    id = source.id,
                    name = source.name,
                    lang = source.language,
                    baseUrl = source.homeUrl,
                )
            },
            storeName = name,
            storeSigningKey = signingKey,
        )
    }
}

fun NetworkLegacyExtension.toAvailable(baseUrl: String, storeName: String, signingKey: String): AvailableExtension {
    val languages = sources?.map { it.lang }?.filter { it.isNotBlank() }?.toSet().orEmpty()
    return AvailableExtension(
        name = name.substringAfter("Tachiyomi: "),
        pkgName = pkg,
        apkUrl = "$baseUrl/apk/$apk",
        iconUrl = "$baseUrl/icon/$pkg.png",
        libVersion = LibVersion.parse(version.substringBeforeLast('.'))?.toString() ?: version,
        versionCode = code,
        versionName = version,
        lang = when {
            languages.isEmpty() -> lang
            languages.size == 1 -> languages.first()
            else -> "all"
        },
        contentWarning = if (nsfw == 1) ExtensionContentWarning.NSFW else ExtensionContentWarning.SAFE,
        sources = sources.orEmpty().map { source ->
            AvailableSource(
                id = source.id,
                name = source.name,
                lang = source.lang,
                baseUrl = source.baseUrl,
            )
        },
        storeName = storeName,
        storeSigningKey = signingKey,
    )
}

private fun NetworkExtensionStore.ContentWarning.toExtensionContentWarning(): ExtensionContentWarning =
    when (this) {
        NetworkExtensionStore.ContentWarning.MIXED -> ExtensionContentWarning.MIXED
        NetworkExtensionStore.ContentWarning.NSFW -> ExtensionContentWarning.NSFW
        else -> ExtensionContentWarning.SAFE
    }
