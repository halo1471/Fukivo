package com.example.panelceviri.ui.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.extension.ExtensionLanguages
import eu.kanade.tachiyomi.source.Source
import java.util.Locale

/**
 * Kurulu uzantilarin kaynaklarini dile gore gruplar; arama, favori ve NSFW
 * filtreleri sunar. Liste uzantilar ekraniyla ayni veri kaynagindan gelir ve
 * ekrana her girişte yenilenir.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(
    onOpenSource: (Source) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SourcesViewModel = hiltViewModel(),
) {
    val extensions by viewModel.extensions.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val selectedLanguages by viewModel.selectedLanguages.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val showNsfw by viewModel.showNsfw.collectAsStateWithLifecycle()
    val languageFilter by viewModel.languageFilter.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }

    // Her girişte eklentileri yeniden tara.
    LaunchedEffect(Unit) { viewModel.refresh() }

    val content = remember(
        extensions,
        selectedLanguages,
        favorites,
        showNsfw,
        query,
        favoritesOnly,
        languageFilter,
    ) {
        SourceCatalog.filter(
            extensions = extensions,
            selectedLanguages = selectedLanguages,
            favorites = favorites,
            showNsfw = showNsfw,
            query = query,
            favoritesOnly = favoritesOnly,
            languageFilter = languageFilter,
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Kaynaklar") }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                label = { Text("Kaynak ara") },
                singleLine = true,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = favoritesOnly,
                    onClick = { favoritesOnly = !favoritesOnly },
                    label = { Text("Favoriler") },
                )
                Spacer(Modifier.weight(1f))
                Text("NSFW", style = MaterialTheme.typography.labelLarge)
                Switch(checked = showNsfw, onCheckedChange = viewModel::setShowNsfw)
            }

            if (content.availableLanguages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = content.selectedLanguage == null,
                        onClick = { viewModel.setLanguageFilter(null) },
                        label = { Text("Tümü") },
                    )
                    content.availableLanguages.forEach { language ->
                        FilterChip(
                            selected = content.selectedLanguage == language,
                            onClick = { viewModel.setLanguageFilter(language) },
                            label = { Text(languageLabel(language)) },
                        )
                    }
                }
            }

            if (content.isEmpty && content.hiddenByNsfw > 0) {
                Text(
                    text = "${content.hiddenByNsfw} kaynak NSFW olduğu için gizli",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (error != null) {
                Text(
                    text = "Hata: $error",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                content.groups.forEach { group ->
                    item(key = "lang-${group.language}") {
                        Text(
                            text = languageLabel(group.language),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                        )
                    }
                    items(group.sources, key = { it.key }) { entry ->
                        SourceRow(
                            entry = entry,
                            isFavorite = entry.key in favorites,
                            onOpen = { onOpenSource(entry.source) },
                            onToggleFavorite = { viewModel.toggleFavorite(entry.key) },
                        )
                    }
                }

                if (content.isEmpty && !loading) {
                    item {
                        Text(
                            text = "Kaynak bulunamadı.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(
    entry: SourceEntry,
    isFavorite: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = entry.source.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = entry.extensionName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = onToggleFavorite,
            modifier = Modifier.semantics {
                contentDescription = if (isFavorite) "Favoriden çıkar" else "Favorilere ekle"
            },
        ) {
            Text(
                text = if (isFavorite) "★" else "☆",
                style = MaterialTheme.typography.titleLarge,
                color = if (isFavorite) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

/** Dil kodu icin okunabilir etiket; bilinmeyen kod oldugu gibi gosterilir. */
private fun languageLabel(language: String): String {
    if (language == ExtensionLanguages.ALL) return "Tüm diller (all)"

    val display = runCatching { Locale.forLanguageTag(language).displayLanguage }.getOrNull()
    return if (display.isNullOrBlank() || display.equals(language, ignoreCase = true)) {
        language
    } else {
        "$display ($language)"
    }
}
