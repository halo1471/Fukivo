package com.example.panelceviri.extension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureKeyTest {

    @Test
    fun `store signing key is normalised`() {
        assertEquals("abcdef", SignatureHasher.normalizeKey("AB:CD:EF"))
        assertEquals("abcdef", SignatureHasher.normalizeKey("  ab cd ef  "))
        assertEquals("abcdef", SignatureHasher.normalizeKey("ABCDEF"))
    }

    @Test
    fun `empty key stays empty`() {
        assertEquals("", SignatureHasher.normalizeKey(null))
        assertEquals("", SignatureHasher.normalizeKey(""))
        assertEquals("", SignatureHasher.normalizeKey("::"))
    }

    @Test
    fun `normalised keys are comparable`() {
        val storeKey = SignatureHasher.normalizeKey("AA:BB:CC")
        val signature = "aabbcc"

        assertTrue(storeKey == signature)
    }
}
