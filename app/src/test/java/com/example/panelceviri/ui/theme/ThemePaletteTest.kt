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

    private fun relativeLuminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val lumA = relativeLuminance(foreground)
        val lumB = relativeLuminance(background)
        val lighter = maxOf(lumA, lumB)
        val darker = minOf(lumA, lumB)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun `AMOLED koyu semada yuzey siyah kalir, container katmanlari hiyerarsiyi korur`() {
        for (palette in AppPalette.entries) {
            val scheme = darkSchemeFor(palette).withAmoledBlack()
            assertEquals(Color.Black, scheme.background)
            assertEquals(Color.Black, scheme.surface)
            assertEquals(Color(0xFF000000), scheme.surfaceContainerLowest)
            assertEquals(Color(0xFF0F1014), scheme.surfaceContainerLow)
            assertEquals(Color(0xFF16171C), scheme.surfaceContainer)
            assertEquals(Color(0xFF1E2027), scheme.surfaceContainerHigh)
            assertEquals(Color(0xFF262932), scheme.surfaceContainerHighest)
            assertEquals(Color(0xFF1C1E24), scheme.surfaceVariant)
            assertEquals(Color(0xFF2E313B), scheme.outlineVariant)
            assertNotEquals(
                "$palette AMOLED kart yuzeyi arka plandan ayrilmali",
                scheme.background,
                scheme.surfaceContainerLow,
            )
            // Seçili haplar (secondaryContainer) da siyaha yakın olmalı.
            val container = scheme.secondaryContainer
            assertTrue(
                "$palette AMOLED secondaryContainer siyaha yakin olmali: $container",
                container.red < 0.25f && container.green < 0.25f && container.blue < 0.25f,
            )
        }
    }

    @Test
    fun `acik semada ana aksan tonlari beyaz metinle en az 4_5 kontrast verir`() {
        for (palette in AppPalette.entries) {
            val scheme = lightSchemeFor(palette)
            assertTrue(
                "$palette primary kontrasti: ${contrastRatio(scheme.primary, scheme.onPrimary)}",
                contrastRatio(scheme.primary, scheme.onPrimary) >= 4.5,
            )
            assertTrue(
                "$palette secondary kontrasti: ${contrastRatio(scheme.secondary, scheme.onSecondary)}",
                contrastRatio(scheme.secondary, scheme.onSecondary) >= 4.5,
            )
            assertTrue(
                "$palette tertiary kontrasti: ${contrastRatio(scheme.tertiary, scheme.onTertiary)}",
                contrastRatio(scheme.tertiary, scheme.onTertiary) >= 4.5,
            )
        }
    }
}
