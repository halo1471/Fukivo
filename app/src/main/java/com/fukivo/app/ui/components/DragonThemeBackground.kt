package com.fukivo.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.fukivo.app.R
import com.fukivo.app.domain.theme.ThemePreferences
import com.fukivo.app.domain.theme.resolvesToDark
import com.fukivo.app.ui.theme.resolvedDragonAccentColor

/**
 * Tema uyumlu katmanlı ejderha arka planı.
 *
 * Taban katmanı açık temada kâğıt dokulu, koyu/AMOLED temada dış kâğıdı
 * kesilmiş doğal fildişi ejderhadır. Vurgu katmanı aynı ölçek ve kaydırmayla
 * hizalanır ve seçili tema rengiyle [BlendMode.Modulate] kullanılarak boyanır.
 * Okuyucu ekranında kullanılmaz.
 */
@Composable
fun DragonThemeBackground(
    preferences: ThemePreferences,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    if (!preferences.dragonBackgroundEnabled) {
        Box(modifier = modifier.fillMaxSize().background(scheme.background))
        return
    }
    val darkTheme = preferences.resolvesToDark(isSystemInDarkTheme())
    val amoled = preferences.amoledBlack && darkTheme
    val background = if (amoled) androidx.compose.ui.graphics.Color.Black else scheme.background
    val accent = resolvedDragonAccentColor(
        accentMode = preferences.dragonAccentMode,
        darkTheme = darkTheme,
        amoled = amoled,
        themePrimary = scheme.primary,
        background = scheme.background,
    )

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().background(background),
    ) {
        // Okuyucu hariç tüm sekmelerde ejderha alt gezinme çubuğunun üstünde
        // dursun. Katmanlar aynı kaydırmayı paylaşır; maske 1 px kaymaz.
        val upwardOffset = maxHeight * 0.12f
        val layerModifier = Modifier
            .fillMaxSize()
            .offset(y = -upwardOffset)
        Image(
            painter = painterResource(
                if (darkTheme) R.drawable.dragon_base_dark else R.drawable.dragon_base_light,
            ),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.BottomEnd,
            modifier = layerModifier.alpha(if (darkTheme) 0.50f else 0.90f),
        )
        Image(
            painter = painterResource(R.drawable.dragon_accent_mask),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.BottomEnd,
            colorFilter = ColorFilter.tint(accent, BlendMode.Modulate),
            modifier = layerModifier.alpha(if (darkTheme) 0.94f else 0.96f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(background.copy(alpha = if (darkTheme) 0.12f else 0.10f)),
        )
    }
}
