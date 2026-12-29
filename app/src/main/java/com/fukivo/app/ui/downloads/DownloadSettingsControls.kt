package com.fukivo.app.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fukivo.app.R
import com.fukivo.app.data.settings.DownloadSettingsStore

/** Wi-Fi ve eşzamanlılık kontrolleri; İndirmeler ekranı ve Ayarlar'da paylaşılır. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadSettingsControls(
    wifiOnly: Boolean,
    maxConcurrentChapters: Int,
    onWifiOnlyChange: (Boolean) -> Unit,
    onMaxConcurrentChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.download_settings_wifi_only),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.download_settings_wifi_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = wifiOnly, onCheckedChange = onWifiOnlyChange)
        }
        Text(
            text = stringResource(R.string.download_settings_max_concurrent),
            style = MaterialTheme.typography.bodyLarge,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (DownloadSettingsStore.MIN_CONCURRENT_CHAPTERS..
                DownloadSettingsStore.MAX_CONCURRENT_CHAPTERS).forEach { count ->
                FilterChip(
                    selected = maxConcurrentChapters == count,
                    onClick = { onMaxConcurrentChange(count) },
                    label = { Text(count.toString()) },
                )
            }
        }
    }
}
