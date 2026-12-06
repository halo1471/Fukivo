package com.example.panelceviri.extension

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import dalvik.system.PathClassLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * `tachiyomi.extension` feature'i tasiyan kurulu paketleri tarar ve yukler.
 *
 * Mihon `ExtensionLoader` ile ayni kurallar:
 * - lib surumu `tachiyomix.extensionLib` metadata'sindan okunur, yalnizca 1.6 desteklenir
 * - guven, imza sertifikasi SHA-256 ozeti uzerinden yapilir
 * - siniflar `PathClassLoader` (parent = uygulama ClassLoader'i) ile yuklenir
 */
@Singleton
class HostExtensionLoader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trustStore: ExtensionTrustStore,
) {

    suspend fun loadAll(): List<HostExtension> = withContext(Dispatchers.IO) {
        val trustedSignatures = runCatching { trustStore.trustedSignatures.first() }
            .getOrDefault(emptySet())
        val storeSigningKeys = runCatching { trustStore.storeSigningKeys.first() }
            .getOrDefault(emptySet())
        val packageManager = context.packageManager

        val packages = runCatching { installedPackages(packageManager) }
            .getOrElse { return@withContext emptyList() }

        packages
            .asSequence()
            .filter { it.isExtensionPackage() }
            .map { loadPackage(packageManager, it, trustedSignatures, storeSigningKeys) }
            .sortedBy { it.name.lowercase() }
            .toList()
    }

    private fun loadPackage(
        packageManager: PackageManager,
        packageInfo: PackageInfo,
        trustedSignatures: Set<String>,
        storeSigningKeys: Set<String>,
    ): HostExtension {
        val pkgName = packageInfo.packageName
        val appInfo = packageInfo.applicationInfo
        val versionName = packageInfo.versionName.orEmpty()
        val versionCode = packageInfo.longVersionCodeCompat()
        val metaData = appInfo?.metaData
        val apkPath = appInfo?.sourceDir

        val displayName = runCatching { packageManager.getApplicationLabel(appInfo!!).toString() }
            .getOrDefault(pkgName)
            .substringAfter("Tachiyomi: ")

        val extensionName = runCatching { metaData?.getString(METADATA_NAME) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: displayName

        fun failure(
            reason: ExtensionFailureReason,
            libVersion: LibVersion? = null,
            signatureHash: String? = null,
            details: String? = null,
        ) = HostExtension(
            name = extensionName,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            contentWarning = readContentWarning(metaData),
            signatureHash = signatureHash,
            apkPath = apkPath,
            sources = emptyList(),
            failureReason = reason,
            failureDetails = details,
        )

        if (appInfo == null || metaData == null) {
            return failure(ExtensionFailureReason.MALFORMED, details = "Uygulama bilgisi veya metadata yok")
        }
        if (versionName.isBlank()) {
            return failure(ExtensionFailureReason.MALFORMED, details = "versionName bos")
        }

        // Lib surumu: metadata metne cevrilir, (major, minor) tam sayi olarak karsilastirilir.
        // Float karsilastirmasi yapilmaz. Metadata yoksa tahmin edilmez (Mihon gibi reddedilir).
        val rawLibVersion = runCatching { metaData.get(METADATA_EXTENSION_LIB) }.getOrNull()
        if (rawLibVersion == null) {
            return failure(
                ExtensionFailureReason.UNSUPPORTED_LIB_VERSION,
                details = "$METADATA_EXTENSION_LIB metadata yok - beklenen: ${LibVersion.SUPPORTED.joinToString()}",
            )
        }

        val libVersion = LibVersion.parse(rawLibVersion)
        if (libVersion == null || libVersion !in LibVersion.SUPPORTED) {
            return failure(
                ExtensionFailureReason.UNSUPPORTED_LIB_VERSION,
                libVersion = libVersion,
                details = "Beklenen: ${LibVersion.SUPPORTED.joinToString()} - bulunan: $rawLibVersion",
            )
        }

        val signatures = SignatureHasher.fromPackageInfo(packageInfo)
        if (signatures.isEmpty()) {
            return failure(ExtensionFailureReason.UNSIGNED, libVersion = libVersion, details = "APK imzalanmamis")
        }

        val signatureHash = signatures.first()
        val isTrusted = signatures.any { it in trustedSignatures || it in storeSigningKeys }
        if (!isTrusted) {
            return failure(
                ExtensionFailureReason.UNTRUSTED,
                libVersion = libVersion,
                signatureHash = signatureHash,
            )
        }

        val sourceClasses = runCatching { metaData.getString(METADATA_SOURCE_CLASS) }.getOrNull()
        val sourceFactory = runCatching { metaData.getString(METADATA_SOURCE_FACTORY) }.getOrNull()

        if (sourceClasses.isNullOrBlank() && sourceFactory.isNullOrBlank()) {
            return failure(
                ExtensionFailureReason.MALFORMED,
                libVersion = libVersion,
                signatureHash = signatureHash,
                details = "Kaynak sinifi veya factory tanimli degil",
            )
        }

        if (apkPath.isNullOrBlank()) {
            return failure(
                ExtensionFailureReason.LOAD_ERROR,
                libVersion = libVersion,
                signatureHash = signatureHash,
                details = "APK yolu okunamadi",
            )
        }

        val classLoader = runCatching {
            PathClassLoader(apkPath, context.classLoader)
        }.getOrElse {
            return failure(
                ExtensionFailureReason.LOAD_ERROR,
                libVersion = libVersion,
                signatureHash = signatureHash,
                details = it.stackTraceToString(),
            )
        }

        val sources = try {
            if (!sourceClasses.isNullOrBlank()) {
                instantiateSources(classLoader, sourceClasses, pkgName)
            } else {
                instantiateFactory(classLoader, sourceFactory!!)
            }
        } catch (throwable: Throwable) {
            return failure(
                ExtensionFailureReason.LOAD_ERROR,
                libVersion = libVersion,
                signatureHash = signatureHash,
                details = throwable.stackTraceToString(),
            )
        }

        if (sources.isEmpty()) {
            return failure(
                ExtensionFailureReason.NO_SOURCES,
                libVersion = libVersion,
                signatureHash = signatureHash,
            )
        }

        return HostExtension(
            name = extensionName,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            contentWarning = readContentWarning(metaData),
            signatureHash = signatureHash,
            apkPath = apkPath,
            sources = sources,
        )
    }

    private fun instantiateSources(
        classLoader: ClassLoader,
        sourceClasses: String,
        pkgName: String,
    ): List<Source> {
        val sources = mutableListOf<Source>()

        sourceClasses.split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { rawName ->
                val className = if (rawName.startsWith(".")) pkgName + rawName else rawName
                val instance = Class.forName(className, false, classLoader)
                    .getDeclaredConstructor()
                    .newInstance()

                when (instance) {
                    is Source -> sources += instance
                    is SourceFactory -> sources += instance.createSources()
                    else -> throw IllegalArgumentException("Bilinmeyen kaynak sinifi: ${instance.javaClass.name}")
                }
            }

        return sources
    }

    private fun instantiateFactory(classLoader: ClassLoader, factoryClass: String): List<Source> {
        val instance = Class.forName(factoryClass, false, classLoader)
            .getDeclaredConstructor()
            .newInstance()

        return when (instance) {
            is SourceFactory -> instance.createSources()
            is Source -> listOf(instance)
            else -> throw IllegalArgumentException("Bilinmeyen factory sinifi: ${instance.javaClass.name}")
        }
    }

    private fun readContentWarning(metaData: Bundle?): ExtensionContentWarning {
        if (metaData == null) return ExtensionContentWarning.SAFE

        val modern = runCatching { metaData.getInt(METADATA_CONTENT_WARNING) }.getOrDefault(0)
        return when (modern) {
            1 -> ExtensionContentWarning.MIXED
            2 -> ExtensionContentWarning.NSFW
            else -> {
                val legacyNsfw = runCatching { metaData.getInt(METADATA_NSFW) }.getOrDefault(0)
                if (legacyNsfw == 1) ExtensionContentWarning.NSFW else ExtensionContentWarning.SAFE
            }
        }
    }

    private fun PackageInfo.isExtensionPackage(): Boolean =
        reqFeatures.orEmpty().any { it.name == EXTENSION_FEATURE }

    @Suppress("DEPRECATION")
    private fun installedPackages(packageManager: PackageManager): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(PACKAGE_FLAGS.toLong()))
        } else {
            packageManager.getInstalledPackages(PACKAGE_FLAGS)
        }

    private fun PackageInfo.longVersionCodeCompat(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            longVersionCode
        } else {
            @Suppress("DEPRECATION")
            versionCode.toLong()
        }

    private companion object {
        const val EXTENSION_FEATURE = "tachiyomi.extension"
        const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
        const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
        const val METADATA_NSFW = "tachiyomi.extension.nsfw"

        const val METADATA_NAME = "tachiyomix.name"
        const val METADATA_EXTENSION_LIB = "tachiyomix.extensionLib"
        const val METADATA_CONTENT_WARNING = "tachiyomix.contentWarning"

        const val PACKAGE_FLAGS = PackageManager.GET_CONFIGURATIONS or
            PackageManager.GET_META_DATA or
            PackageManager.GET_SIGNATURES or
            PackageManager.GET_SIGNING_CERTIFICATES
    }
}
