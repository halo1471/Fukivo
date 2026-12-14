package com.example.panelceviri.data.archive

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Arşiv adlarını doğal sıraya dizer. `1, 2, 10` ve `01, 2, 10` beklenen
 * biçimde sıralanır; `ch2` her zaman `ch10`dan önce gelir.
 *
 * Saf Kotlin'dir; Android framework'üne bağımlı değildir.
 */
object NaturalSortComparator : Comparator<String> {

    private data class Token(val text: String, val numeric: Boolean)

    override fun compare(left: String, right: String): Int {
        val leftTokens = tokenize(left)
        val rightTokens = tokenize(right)
        val common = minOf(leftTokens.size, rightTokens.size)
        for (index in 0 until common) {
            val a = leftTokens[index]
            val b = rightTokens[index]
            if (a.numeric && b.numeric) {
                val numeric = BigInteger(a.text).compareTo(BigInteger(b.text))
                if (numeric != 0) return numeric
                // Aynı sayısal değerde daha kısa rakam dizisi önce gelir (01 < 001).
                val lengthCompare = a.text.length.compareTo(b.text.length)
                if (lengthCompare != 0) return lengthCompare
            } else {
                if (a.numeric != b.numeric) {
                    // Rakamla başlayan parça, metin parçasından önce gelir.
                    return if (a.numeric) -1 else 1
                }
                val textCompare = a.text.compareTo(b.text, ignoreCase = true)
                if (textCompare != 0) return textCompare
                val exactCompare = a.text.compareTo(b.text)
                if (exactCompare != 0) return exactCompare
            }
        }
        val tokenCountCompare = leftTokens.size.compareTo(rightTokens.size)
        if (tokenCountCompare != 0) return tokenCountCompare
        return left.compareTo(right)
    }

    private fun tokenize(value: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var index = 0
        while (index < value.length) {
            val digit = value[index].isDigit()
            val start = index
            while (index < value.length && value[index].isDigit() == digit) index++
            tokens += Token(value.substring(start, index), numeric = digit)
        }
        return tokens
    }
}

/**
 * Arşiv içindeki çöp/yardımcı dosyaları belirler. Bu öğeler hata değildir;
 * içe aktarma sırasında sessizce atlanır.
 */
object ArchiveJunkFilter {

    private val EXACT_NAMES = setOf(".DS_Store", "Thumbs.db", "desktop.ini")

    fun isJunk(entryName: String): Boolean {
        val normalized = entryName.replace('\\', '/')
        val segments = normalized.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return true
        if (segments.any { it == "__MACOSX" }) return true
        return segments.any { segment ->
            segment in EXACT_NAMES ||
                segment.startsWith("._") ||
                // "." ve ".." çöp değildir; Zip-Slip denetiminde açıkça reddedilir.
                (segment.startsWith(".") && segment != "." && segment != "..")
        }
    }
}

/**
 * Zip entry adını güvenli biçimde hedef kök altındaki dosyaya çözer.
 *
 * Reddedilenler: mutlak yol, sürücü harfi, `..`/`.` segmentleri, ters bölü,
 * NUL/kontrol karakterleri, kök dışına çıkan canonical yol.
 */
fun resolveSafeZipEntry(
    root: File,
    entryName: String,
    maxDepth: Int = ArchiveLimits.DEFAULT.maxPathDepth,
): File {
    if (entryName.isBlank()) throw ArchiveSecurityException("Boş arşiv yolu")
    if (entryName.any { it == '\u0000' || it.isISOControl() }) {
        throw ArchiveSecurityException("Kontrol karakteri içeren arşiv yolu: $entryName")
    }
    if (entryName.contains('\\')) {
        throw ArchiveSecurityException("Ters bölü içeren arşiv yolu reddedildi: $entryName")
    }
    if (entryName.startsWith('/')) {
        throw ArchiveSecurityException("Mutlak arşiv yolu reddedildi: $entryName")
    }
    if (Regex("^[A-Za-z]:").containsMatchIn(entryName)) {
        throw ArchiveSecurityException("Sürücü harfli arşiv yolu reddedildi: $entryName")
    }

    val withoutTrailing = entryName.trimEnd('/')
    if (withoutTrailing.isEmpty()) throw ArchiveSecurityException("Kök dizin yolu reddedildi")
    val segments = withoutTrailing.split('/')
    if (segments.size > maxDepth) {
        throw ArchiveSecurityException("Arşiv yolu çok derin: $entryName")
    }
    segments.forEach { segment ->
        if (segment.isEmpty() || segment == "." || segment == "..") {
            throw ArchiveSecurityException("Güvensiz arşiv yolu: $entryName")
        }
        if (segment.contains(':')) {
            throw ArchiveSecurityException("Güvensiz arşiv yolu: $entryName")
        }
    }

    val canonicalRoot = root.canonicalFile
    val target = File(canonicalRoot, withoutTrailing).canonicalFile
    val rootPrefix = canonicalRoot.path + File.separator
    if (target.path != canonicalRoot.path && !target.path.startsWith(rootPrefix)) {
        throw ArchiveSecurityException("Arşiv yolu kök dışına çıkıyor: $entryName")
    }
    if (target == canonicalRoot) throw ArchiveSecurityException("Arşiv yolu kök dizini hedefliyor")
    return target
}

/**
 * Akışı sabit tamponla kopyalar, SHA-256'yı günceller ve entry/toplam boyut
 * sınırlarını uygular. Tüm dosya belleğe alınmaz.
 *
 * @param totalCounter birden çok entry arasında paylaşılan toplam sayaç.
 * @return kopyalanan bayt sayısı.
 */
fun copyBoundedStream(
    input: InputStream,
    output: OutputStream,
    maxEntryBytes: Long = Long.MAX_VALUE,
    totalCounter: AtomicLong? = null,
    maxTotalBytes: Long = Long.MAX_VALUE,
    digest: MessageDigest? = null,
    bufferSize: Int = DEFAULT_BUFFER_SIZE,
): Long {
    val buffer = ByteArray(bufferSize.coerceAtLeast(1024))
    var copied = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        copied += read
        if (copied > maxEntryBytes) {
            throw ArchiveLimitExceededException(
                "Entry boyutu sınırı aşıldı: $copied > $maxEntryBytes",
            )
        }
        val total = totalCounter?.addAndGet(read.toLong())
        if (total != null && total > maxTotalBytes) {
            throw ArchiveLimitExceededException(
                "Toplam arşiv boyutu sınırı aşıldı: $total > $maxTotalBytes",
            )
        }
        digest?.update(buffer, 0, read)
        output.write(buffer, 0, read)
    }
    return copied
}

/** Dosyanın SHA-256 özetini akışlı hesaplar (Android'siz). */
fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** Güvenli biçimde geçici klasörü siler; hata fırlatmaz. */
fun deleteQuietly(file: File?) {
    if (file == null || !file.exists()) return
    runCatching { file.deleteRecursively() }
}

/**
 * Göreli yol parçalarını `/` ayraçlı tek bir arşiv yoluna çevirir.
 * Boş/tehlikeli parçalar güvenli adlara dönüştürülür.
 */
fun archivePath(segments: List<String>): String =
    segments.filter { it.isNotBlank() }.joinToString("/")

/**
 * Aynı arşiv içinde benzersiz bir yol parçası üretir. Karşılaştırma
 * büyük/küçük harf duyarsızdır (Android dosya sistemi için güvenli).
 */
class ArchiveNameAllocator {
    private val used = mutableSetOf<String>()

    fun allocate(desired: String): String {
        val base = desired.ifBlank { "Adsız" }
        var candidate = base
        var index = 2
        while (!used.add(candidate.lowercase())) {
            candidate = "$base ($index)"
            index++
        }
        return candidate
    }

    fun mark(desired: String) {
        used.add(desired.lowercase())
    }
}

/** Bir dosya adının uzantısını koruyarak güvenli ad üretir. */
fun sanitizeArchiveFileName(name: String): String {
    val sanitized = com.example.panelceviri.domain.library.LibraryNaming.sanitizeName(name)
    return sanitized.ifBlank { "dosya" }
}

/** IO hatasını arşiv biçim hatasına sarmalar. */
fun archiveIoError(message: String, cause: Throwable): ArchiveFormatException =
    ArchiveFormatException("$message: ${cause.message ?: cause.javaClass.simpleName}")
