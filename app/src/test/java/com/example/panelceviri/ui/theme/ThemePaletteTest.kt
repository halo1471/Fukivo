package com.example.panelceviri.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.example.panelceviri.domain.theme.AppPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePaletteTest {

    /** Baskın kanal indeksi (0=R, 1=G, 2=B); palet tonu container'da korunmalı. */
    private fun dominantChannel(color: Color): Int =
        listOf(color.red, color.green, color.blue).indices.maxByOrNull { listOf(color.red, color.green, color.blue)[it] } ?: 0

    @Test
    fun `acik semada container rolleri paletten turetilir, baseline lavanta degil`() {
        val baseline = lightColorScheme()
        for (palette in AppPalette.entries) {
            val scheme = lightSchemeFor(palette)
            assertNotEquals("$palette secondaryContainer baseline olmamali", baseline.secondaryContainer, scheme.secondaryContainer)
            assertNotEquals("$palette primaryContainer baseline olmamali", baseline.primaryContainer, scheme.primaryContainer)
            assertNotEquals("$palette tertiaryContainer baseline olmamali", baseline.tertiaryContainer, scheme.tertiaryContainer)
            assertNotEquals("$palette onSecondaryContainer baseline olmamali", baseline.onSecondaryContainer, scheme.onSecondaryContainer)
            assertEquals("$palette surfaceTint primary olmali", scheme.primary, scheme.surfaceTint)
            // Container'ın baskın kanalı palet tonuyla aynı olmalı (hue korunuyor).
            assertEquals(
                "$palette secondaryContainer baskin kanali secondary ile ayni olmali",
                dominantChannel(scheme.secondary),
                dominantChannel(scheme.secondaryContainer),
            )
        }
    }

    @Test
    fun `koyu semada container rolleri paletten turetilir, baseline lavanta degil`() {
        val baseline = darkColorScheme()
        for (palette in AppPalette.entries) {
            val scheme = darkSchemeFor(palette)
            assertNotEquals("$palette secondaryContainer baseline olmamali", baseline.secondaryContainer, scheme.secondaryContainer)
            assertNotEquals("$palette primaryContainer baseline olmamali", baseline.primaryContainer, scheme.primaryContainer)
            assertNotEquals("$palette onPrimaryContainer baseline olmamali", baseline.onPrimaryContainer, scheme.onPrimaryContainer)
            assertEquals("$palette surfaceTint primary olmali", scheme.primary, scheme.surfaceTint)
            assertEquals(
                "$palette secondaryContainer baskin kanali secondary ile ayni olmali",
                dominantChannel(scheme.secondary),
                dominantChannel(scheme.secondaryContainer),
            )
        }
    }

    @Test
    fun `AMOLED koyu semada yuzey ve containerlari siyaha ceker`() {
        for (palette in AppPalette.entries) {
            val scheme = darkSchemeFor(palette).withAmoledBlack()
            assertEquals(Color.Black, scheme.background)
            assertEquals(Color.Black, scheme.surface)
            assertEquals(Color.Black, scheme.surfaceContainer)
            // Seçili haplar (secondaryContainer) da siyaha yakın olmalı.
            val container = scheme.secondaryContainer
            assertTrue(
                "$palette AMOLED secondaryContainer siyaha yakin olmali: $container",
                container.red < 0.25f && container.green < 0.25f && container.blue < 0.25f,
            )
        }
    }
}
