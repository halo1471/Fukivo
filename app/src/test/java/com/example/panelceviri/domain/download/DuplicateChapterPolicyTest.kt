package com.example.panelceviri.domain.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateChapterPolicyTest {

    @Test
    fun `warns when same sourceUrl already saved`() {
        assertTrue(DuplicateChapterPolicy.shouldWarn(existingChapterId = 42L, allowDuplicate = false))
    }

    @Test
    fun `no warning when nothing saved`() {
        assertFalse(DuplicateChapterPolicy.shouldWarn(existingChapterId = null, allowDuplicate = false))
    }

    @Test
    fun `no warning when user confirmed duplicate`() {
        assertFalse(DuplicateChapterPolicy.shouldWarn(existingChapterId = 42L, allowDuplicate = true))
    }
}
