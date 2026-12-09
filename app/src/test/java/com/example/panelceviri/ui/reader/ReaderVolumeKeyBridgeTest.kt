package com.example.panelceviri.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderVolumeKeyBridgeTest {

    @Test
    fun `handler down ve up aksiyonlarini tuketir kayit silinince sistem davranisi doner`() {
        val calls = mutableListOf<Pair<Boolean, Boolean>>()
        val handler: (Boolean, Boolean, Int) -> Boolean = { isUp, actionDown, _ ->
            calls.add(isUp to actionDown)
            true
        }
        try {
            assertFalse(ReaderVolumeKeyBridge.dispatch(true, true, 0))
            ReaderVolumeKeyBridge.register(handler)
            assertTrue(ReaderVolumeKeyBridge.hasHandler())
            assertTrue(ReaderVolumeKeyBridge.dispatch(true, true, 0))
            assertTrue(ReaderVolumeKeyBridge.dispatch(true, false, 0))
            assertEquals(listOf(true to true, true to false), calls.toList())

            ReaderVolumeKeyBridge.unregister(handler)
            assertFalse(ReaderVolumeKeyBridge.hasHandler())
            assertFalse(ReaderVolumeKeyBridge.dispatch(false, true, 0))
        } finally {
            ReaderVolumeKeyBridge.unregister(handler)
        }
    }

    @Test
    fun `farkli handler kaydi silmek mevcut kaydi kaldirmaz`() {
        val first: (Boolean, Boolean, Int) -> Boolean = { _, _, _ -> true }
        val other: (Boolean, Boolean, Int) -> Boolean = { _, _, _ -> true }
        try {
            ReaderVolumeKeyBridge.register(first)
            ReaderVolumeKeyBridge.unregister(other)
            assertTrue(ReaderVolumeKeyBridge.hasHandler())
            assertTrue(ReaderVolumeKeyBridge.dispatch(false, true, 0))
        } finally {
            ReaderVolumeKeyBridge.unregister(first)
            ReaderVolumeKeyBridge.unregister(other)
        }
        assertFalse(ReaderVolumeKeyBridge.hasHandler())
    }
}
