package com.example.panelceviri.extension

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import dalvik.system.PathClassLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * `tachiyomi.extension` feature'i tasiyan kurulu paketleri tarar ve yukler.
 */
@Singleton
class HostExtensionLoader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trustStore: ExtensionTrustStore,
) {

    suspend fun loadAll(): List<HostExtension> = withContext(Dispatchers.IO) {
        val trusted = runCatching { trustStore.trustedHashes.first() }.getOrDefault(emptySet())
        val packageManager = context.packageManager

        val packages = runCatching { installedPackages(packageManager) }
            .getOrElse { return@withContext emptyList() }

        packages
            .asSequence()
            .filter { it.isExtensionPackage() }
            .map { loadPackage(packageManager, it, trusted) }
            .sortedBy { it.name.lowercase() }
            .toList()
    }

    private fun loadPackage(
        packageManager: PackageManager,
        packageInfo: PackageInfo,
        trustedHashes: Set<String>,
    ): HostExtension {
        val pkgName = packageInfo.packageName
        val appInfo = packageInfo.applicationInfo
        val versionName = packageInfo.versionName.orEmpty()
        val versionCode = packageInfo.longVersionCodeCompat()
        val metaData = appInfo?.metaData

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
            hash: String? = null,
            path: String? = appInfo?.sourceDir,
            details: String? = null,
        ) = HostExtension(
            name = extensionName,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            contentWarning = readContentWarning(metaData),
            apkHash = hash,
            apkPath = path,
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

        val rawLibVersion = runCatching { metaData.get(METADATA_EXTENSION_LIB) }.getOrNull()
            ?: fallbackLibVersionText(versionName)
        val libVersion = LibVersion.parse(rawLibVersion)

        if (libVersion == null || libVersion !in LibVersion.SUPPORTED) {
            return failure(
                ExtensionFailureReason.UNSUPPORTED_LIB_VERSION,
                libVersion = libVersion,
                details = "Beklenen: ${LibVersion.SUPPORTED.joinToString()} - bulunan: ${libVersion ?: rawLibVersion}",
            )
        }

        val apkPath = appInfo.sourceDir ?: return failure(
            ExtensionFailureReason.HASH_ERROR,
            libVersion = libVersion,
            details = "APK yolu okunamadi",
        )

        val hash = runCatching { ApkHasher.sha256(File(apkPath)) }
            .getOrElse {
                return failure(
                    ExtensionFailureReason.HASH_ERROR,
                    libVersion = libVersion,
                    path = apkPath,
                    details = it.stackTraceToString(),
                )
            }

        if (!trustedHashes.contains(hash)) {
            return failure(
                ExtensionFailureReason.UNTRUSTED,
                libVersion = libVersion,
                hash = hash,
                path = apkPath,
            )
        }

        val sourceClasses = runCatching { metaData.getString(METADATA_SOURCE_CLASS) }.getOrNull()
        val sourceFactory = runCatching { metaData.getString(METADATA_SOURCE_FACTORY) }.getOrNull()

        if (sourceClasses.isNullOrBlank() && sourceFactory.isNullOrBlank()) {
            return failure(
                ExtensionFailureReason.MALFORMED,
                libVersion = libVersion,
                hash = hash,
                path = apkPath,
                details = "Kaynak sinifi veya factory tanimli degil",
            )
        }

        val classLoader = runCatching {
            PathClassLoader(apkPath, context.classLoader)
        }.getOrElse {
            return failure(
                ExtensionFailureReason.LOAD_ERROR,
                libVersion = libVersion,
                hash = hash,
                path = apkPath,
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
                hash = hash,
                path = apkPath,
                details = throwable.stackTraceToString(),
            )
        }

        if (sources.isEmpty()) {
            return failure(
                ExtensionFailureReason.NO_SOURCES,
                libVersion = libVersion,
                hash = hash,
                path = apkPath,
            )
        }

        return HostExtension(
            name = extensionName,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            contentWarning = readContentWarning(metaData),
            apkHash = hash,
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
                val instance = Class.forName(className, true, classLoader)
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
        val instance = Class.forName(factoryClass, true, classLoader)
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

    private fun fallbackLibVersionText(versionName: String): String =
        if (versionName.count { it == '.' } >= 2) versionName.substringBeforeLast('.') else versionName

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

    private fun ApplicationInfo.unusedGuard() = Unit

    private companion object {
        const val EXTENSION_FEATURE = "tachiyomi.extension"
        const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
        const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
        const val METADATA_NSFW = "tachiyomi.extension.nsfw"

        const val METADATA_NAME = "tachiyomix.name"
        const val METADATA_EXTENSION_LIB = "tachiyomix.extensionLib"
        const val METADATA_CONTENT_WARNING = "tachiyomix.contentWarning"

        const val PACKAGE_FLAGS = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
    }
}
