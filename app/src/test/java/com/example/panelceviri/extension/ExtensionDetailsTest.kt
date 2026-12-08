package com.example.panelceviri.extension

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionDetailsTest {

    @Test
    fun `extension content warning labels`() {
        assertEquals("Güvenli", extensionContentWarningLabel(ExtensionContentWarning.SAFE))
        assertEquals("Karma", extensionContentWarningLabel(ExtensionContentWarning.MIXED))
        assertEquals("NSFW", extensionContentWarningLabel(ExtensionContentWarning.NSFW))
    }

    @Test
    fun `per source NSFW SAFE NSFW MIXED uydurulmaz`() {
        assertEquals(false, sourceNsfw(ExtensionContentWarning.SAFE))
        assertEquals(true, sourceNsfw(ExtensionContentWarning.NSFW))
        assertNull(sourceNsfw(ExtensionContentWarning.MIXED))
    }

    @Test
    fun `kaynak ad dil NSFW detaylari extension content warningtan uretilir`() {
        val details = extensionSourceDetails(
            extension(pkgName = "pkg", contentWarning = ExtensionContentWarning.MIXED).copy(
                sources = listOf(FakeSource(name = "FansubA", lang = "")),
            ),
        )

        assertEquals(listOf(ExtensionSourceDetail(name = "FansubA", lang = "all", nsfw = null)), details)
    }

    @Test
    fun `trusted unsigned untrusted ve trusted eslesmeleri`() {
        val signature = "AB CD"
        val key = SignatureHasher.normalizeKey(signature)

        assertEquals(ExtensionTrustStatus.TRUSTED, extensionTrustStatus(extension(isLoaded = true), emptySet(), emptySet()))
        assertEquals(
            ExtensionTrustStatus.UNSIGNED,
            extensionTrustStatus(
                extension(isLoaded = false, failureReason = ExtensionFailureReason.UNSIGNED),
                emptySet(),
                emptySet(),
            ),
        )
        assertEquals(
            ExtensionTrustStatus.UNTRUSTED,
            extensionTrustStatus(
                extension(isLoaded = false, failureReason = ExtensionFailureReason.UNTRUSTED, signatureHash = key),
                emptySet(),
                emptySet(),
            ),
        )
        assertEquals(
            ExtensionTrustStatus.TRUSTED,
            extensionTrustStatus(extension(signatureHash = key), setOf(key), emptySet()),
        )
        assertEquals(
            ExtensionTrustStatus.TRUSTED,
            extensionTrustStatus(extension(signatureHash = key), emptySet(), setOf(key)),
        )
    }

    @Test
    fun `ayni imzayi paylasan baska kurulu eklentiler bulunur`() {
        val signature = "AB CD"
        val current = extension(pkgName = "a", signatureHash = SignatureHasher.normalizeKey(signature))
        val other = extension(pkgName = "b", signatureHash = SignatureHasher.normalizeKey(signature))
        val otherSignature = extension(pkgName = "c", signatureHash = "other")
        val removed = extension(pkgName = "d", signatureHash = SignatureHasher.normalizeKey(signature)).copy(pkgName = "a")

        val shared = sharedInstalledExtensions(current, listOf(current, other, otherSignature, removed))

        assertEquals(listOf("b"), shared.map { it.pkgName })
        assertTrue(shared.any { it.pkgName == "b" })
        assertFalse(shared.any { it.pkgName == current.pkgName })
    }

    @Test
    fun `shared store ve manual signing key eslesir`() {
        val key = SignatureHasher.normalizeKey("A B")
        val current = extension(signatureHash = key)

        assertTrue(sharedStoreSigningKey(current, setOf(key)))
        assertTrue(sharedTrustedSigningKey(current, setOf(key)))
        assertFalse(sharedStoreSigningKey(current, setOf("other")))
    }

    private fun extension(
        pkgName: String = "pkg",
        isLoaded: Boolean = true,
        failureReason: ExtensionFailureReason? = null,
        signatureHash: String? = null,
        contentWarning: ExtensionContentWarning = ExtensionContentWarning.SAFE,
    ) = HostExtension(
        name = pkgName,
        pkgName = pkgName,
        versionName = "1.0",
        versionCode = 1,
        libVersion = LibVersion(1, 6),
        contentWarning = contentWarning,
        signatureHash = signatureHash,
        apkPath = null,
        sources = emptyList(),
        failureReason = if (isLoaded) null else failureReason,
    )

    private class FakeSource(
        override val name: String,
        override val lang: String,
        override val id: Long = 1,
    ) : eu.kanade.tachiyomi.source.Source {
        override val supportsLatest: Boolean = false
        override fun getFilterList(): FilterList = FilterList()
        override suspend fun getPopularManga(page: Int): MangasPage = MangasPage(emptyList(), false)
        override suspend fun getLatestUpdates(page: Int): MangasPage = MangasPage(emptyList(), false)
        override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
            MangasPage(emptyList(), false)
        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean,
        ): SMangaUpdate = SMangaUpdate(manga, chapters)
        override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()
    }
}
