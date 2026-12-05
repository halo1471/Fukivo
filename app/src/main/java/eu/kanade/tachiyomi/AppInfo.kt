package eu.kanade.tachiyomi

import com.example.panelceviri.BuildConfig
import tachiyomi.core.common.util.system.ImageUtil

/**
 * Uzantilarin cagirdigi host bilgileri.
 */
@Suppress("UNUSED")
object AppInfo {

    fun getVersionCode(): Int = BuildConfig.VERSION_CODE

    fun getVersionName(): String = BuildConfig.VERSION_NAME

    fun getSupportedImageMimeTypes(): List<String> = ImageUtil.ImageType.entries.map { it.mime }
}
