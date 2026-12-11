package com.example.panelceviri.ml.detection

import com.example.panelceviri.data.analysis.DetectionSettingsStore
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionPolicy
import com.example.panelceviri.domain.analysis.SourceLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionPolicyTest {

    @Test
    fun `yedek dedektor zorlama anahtari varsayilan false`() {
        assertFalse(DetectionSettingsStore.DEFAULT_USE_FALLBACK)
    }

    @Test
    fun `cift esik 0_40 primary 0_20 rescue`() {
        assertEquals(DetectionPolicy.Acceptance.PRIMARY, DetectionPolicy.acceptanceForScore(0.40f))
        assertEquals(DetectionPolicy.Acceptance.PRIMARY, DetectionPolicy.acceptanceForScore(0.90f))
        assertEquals(DetectionPolicy.Acceptance.RESCUE, DetectionPolicy.acceptanceForScore(0.20f))
        assertEquals(DetectionPolicy.Acceptance.RESCUE, DetectionPolicy.acceptanceForScore(0.39f))
        assertEquals(DetectionPolicy.Acceptance.REJECT, DetectionPolicy.acceptanceForScore(0.19f))
    }

    @Test
    fun `kurtarma kapsama yuzde55 veya IoA 0_40 ise gereksiz`() {
        val candidate = BubbleBox(0, 0, 100, 100)
        // Kapsama %60
        assertTrue(
            DetectionPolicy.isRescueRedundantWithExisting(
                candidate,
                listOf(BubbleBox(0, 0, 60, 100)),
            ),
        )
        // IoA 0.45 (kapsama %45 < %55 ama IoA eşiği aşılır)
        assertTrue(
            DetectionPolicy.isRescueRedundantWithExisting(
                candidate,
                listOf(BubbleBox(55, 0, 155, 100)),
            ),
        )
        // Örtüşme %30: kurtarma gerekli
        assertFalse(
            DetectionPolicy.isRescueRedundantWithExisting(
                candidate,
                listOf(BubbleBox(70, 0, 170, 100)),
            ),
        )
    }

    @Test
    fun `latin harf orani esigi`() {
        assertEquals(0.5f, DetectionPolicy.latinLetterRatio("abc123"), 0.001f)
        assertTrue(DetectionPolicy.isRescueTextPlausible("abcd", SourceLang.LATIN))
        assertFalse(DetectionPolicy.isRescueTextPlausible("1234", SourceLang.LATIN))
        assertFalse(DetectionPolicy.isRescueTextPlausible("", SourceLang.LATIN))
        assertTrue(DetectionPolicy.isRescueTextPlausible("한글텍스트", SourceLang.KOREAN))
    }
}
