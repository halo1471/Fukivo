package com.example.panelceviri.data.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Aşama 13.1+13.2 izolasyon: eski `filesDir/models/` köküne inmiş geçerli
 * model dosyaları alt klasörlere (ascon/paddle) SHA koruyarak taşınır;
 * kullanıcı yeniden indirme yapmaz. Manifest kayıtları dosya adıyla eşleştiği
 * için doğrulama durumu (recClassCount dahil) korunur.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModelStoreMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun legacyRoot(): File = File(context.filesDir, ModelStore.DIR_NAME)

    private fun legacyFile(fileName: String): File = File(legacyRoot(), fileName)

    @Test
    fun `eski kok dosyalari alt klasore tasinir ve kurulu kalir`() = runBlocking {
        val store = ModelStore(context)
        val ascon = DetectionModelRegistry.ASCON_BUBBLE
        val legacy = legacyFile(ascon.fileName)
        legacy.parentFile?.mkdirs()
        val payload = ByteArray(ascon.sizeBytes.toInt()) { (it % 251).toByte() }
        legacy.writeBytes(payload)
        // Eski kurulumda manifest kaydı zaten vardı (aynı dosya adı anahtarı).
        store.registerInstalled(ascon, ascon.sha256, ascon.sizeBytes)

        assertTrue(legacy.isFile) // kökte: eski layout (taşıma öncesi)
        store.ensureMigrated()

        val target = store.fileFor(ascon)
        assertTrue(target.isFile)
        assertEquals(ascon.sizeBytes, target.length())
        assertTrue(!legacy.exists())
        assertTrue(store.isInstalled(ascon))
        assertEquals(ascon.sizeBytes, store.installedBytes())
    }

    @Test
    fun `hedef zaten varsa eski kopya temizlenir`() = runBlocking {
        val store = ModelStore(context)
        val det = DetectionModelRegistry.PADDLE_DET
        val targetParent = store.fileFor(det).parentFile!!
        targetParent.mkdirs()
        val target = store.fileFor(det)
        target.writeBytes(ByteArray(det.sizeBytes.toInt()) { 7 })
        val legacy = legacyFile(det.fileName)
        legacy.writeBytes(ByteArray(det.sizeBytes.toInt()) { 9 })

        store.ensureMigrated()

        assertTrue(target.isFile)
        assertTrue(!legacy.exists())
        assertEquals(det.sizeBytes, store.installedBytes())
    }

    @Test
    fun `eski part dosyasi silinir`() = runBlocking {
        val store = ModelStore(context)
        val legacyPart = legacyFile(DetectionModelRegistry.PADDLE_REC.fileName + ".part")
        legacyPart.parentFile?.mkdirs()
        legacyPart.writeBytes(byteArrayOf(1, 2, 3))

        store.ensureMigrated()

        assertTrue(!legacyPart.exists())
        assertFalse(store.fileFor(DetectionModelRegistry.PADDLE_REC).exists())
    }

    @Test
    fun `rec dogrulama durumu manifestte korunur`() = runBlocking {
        val store = ModelStore(context)
        assertTrue(!store.isRecVerified())
        store.registerRecVerification(18_710)
        assertTrue(store.isRecVerified())
        assertEquals(18_710, store.recVerifiedClassCount())
        store.registerRecVerification(0)
        assertTrue(!store.isRecVerified())
    }
}
