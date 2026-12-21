package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Kalıcı sayfa işaretçileri: aşama ayrımı, dosya değişince otomatik geçersizleşme
 * ve temizleme davranışı.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalStageProgressStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `markDone isDone ve dosya degisince gecersizlesme calisir`() {
        val store = LocalStageProgressStore(context)
        store.clearAll()
        val file = File(context.cacheDir, "stage-marker-${System.nanoTime()}.png")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            val path = file.absolutePath
            assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))

            store.markDone(path, LocalStageProgressStore.STAGE_ANALYZE)
            assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
            assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))

            // Dosya içeriği/boyutu değişince eski işaret geçersiz olur.
            file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
            assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))

            store.markDone(path, LocalStageProgressStore.STAGE_ANALYZE)
            assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
        } finally {
            file.delete()
            store.clearAll()
        }
    }

    @Test
    fun `clear tek asama veya tum asamalari siler`() {
        val store = LocalStageProgressStore(context)
        store.clearAll()
        val file = File(context.cacheDir, "stage-clear-${System.nanoTime()}.png")
        try {
            file.writeBytes(byteArrayOf(7, 8, 9))
            val path = file.absolutePath
            store.markDone(path, LocalStageProgressStore.STAGE_ANALYZE)
            store.markDone(path, LocalStageProgressStore.STAGE_TRANSLATE)

            store.clear(listOf(path), LocalStageProgressStore.STAGE_ANALYZE)
            assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
            assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))

            store.markDone(path, LocalStageProgressStore.STAGE_ANALYZE)
            store.clear(listOf(path))
            assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
            assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))
        } finally {
            file.delete()
            store.clearAll()
        }
    }
}
