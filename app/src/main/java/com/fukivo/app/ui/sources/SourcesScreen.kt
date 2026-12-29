package com.fukivo.app.ui.sources

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.extension.ExtensionLanguages
import com.fukivo.app.ui.components.ModernEmptyState
import com.fukivo.app.ui.components.ModernIconBadge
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
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sources_sources)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        },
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
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                label = { Text(stringResource(R.string.sources_search_sources)) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                ),
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = favoritesOnly,
                        onClick = { favoritesOnly = !favoritesOnly },
                        label = { Text(stringResource(R.string.sources_favorites)) },
                    )
                    Spacer(Modifier.weight(1f))
                    Text("NSFW", style = MaterialTheme.typography.labelLarge)
                    Switch(checked = showNsfw, onCheckedChange = viewModel::setShowNsfw)
                }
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
                        label = { Text(stringResource(R.string.sources_all)) },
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
                    text = stringResource(R.string.sources_hidden_nsfw, content.hiddenByNsfw),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            error?.let { errorText ->
                Text(
                    text = stringResource(R.string.sources_error, errorText),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            val hasActiveFilters = query.isNotBlank() || favoritesOnly ||
                content.selectedLanguage != null
            if (content.isEmpty && !loading) {
                ModernEmptyState(
                    icon = Icons.Rounded.Search,
                    title = stringResource(R.string.sources_no_sources_found),
                    description = if (hasActiveFilters) {
                        stringResource(R.string.sources_change_your_search_or_filters)
                    } else {
                        stringResource(R.string.sources_sources_from_installed_extensions_appear_here)
                    },
                    actionLabel = if (hasActiveFilters) stringResource(R.string.sources_clear_filters) else null,
                    onAction = if (hasActiveFilters) {
                        {
                            query = ""
                            favoritesOnly = false
                            viewModel.setLanguageFilter(null)
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content.groups.forEach { group ->
                        item(key = "lang-${group.language}") {
                            Text(
                                text = languageLabel(group.language),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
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
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModernIconBadge(
                icon = Icons.Rounded.Build,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.source.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.extensionName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val favoriteDescription = if (isFavorite) {
                stringResource(R.string.sources_remove_from_favorites)
            } else {
                stringResource(R.string.sources_add_to_favorites)
            }
            TextButton(
                onClick = onToggleFavorite,
                shape = RoundedCornerShape(50),
                modifier = Modifier.semantics {
                    contentDescription = favoriteDescription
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
}

/** Dil kodu icin okunabilir etiket; bilinmeyen kod oldugu gibi gosterilir. */
@Composable
private fun languageLabel(language: String): String {
    if (language == ExtensionLanguages.ALL) {
        return stringResource(R.string.sources_all_languages)
    }

    val display = runCatching { Locale.forLanguageTag(language).displayLanguage }.getOrNull()
    return if (display.isNullOrBlank() || display.equals(language, ignoreCase = true)) {
        language
    } else {
        "$display ($language)"
    }
}
