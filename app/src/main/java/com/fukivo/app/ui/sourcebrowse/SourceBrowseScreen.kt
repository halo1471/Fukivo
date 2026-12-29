package com.fukivo.app.ui.sourcebrowse

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.fukivo.app.R
import com.fukivo.app.extension.HostEnvironment
import com.fukivo.app.extension.cloudflare.CloudflareActivity
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import okhttp3.Headers

/**
 * Kaynak tarama ekrani: Populer / Guncel / Arama sekmeleri,
 * sonsuz kaydirma, hata/retry ve dinamik filtre arayuzu.
 *
 * Seri karti Faz D'ye kadar yalnizca bilgi mesaji gosterir; cokme yoktur.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceBrowseScreen(
    onBack: () -> Unit,
    onOpenManga: (MangaCard) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SourceBrowseViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val imageLoader by viewModel.imageLoader.collectAsStateWithLifecycle()
    val coverHeaders by viewModel.coverHeaders.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var filterRequest by remember { mutableStateOf<FilterList?>(null) }

    val manualVerifyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.retry()
    }

    val cloudflareUnavailableMessage = stringResource(R.string.sourcebrowse_browser_verification_cannot_be_opened_for_this_s)
    val launchManualVerification: () -> Unit = {
        val url = viewModel.manualVerificationUrl()
        if (url == null) {
            scope.launch {
                snackbarHostState.showSnackbar(cloudflareUnavailableMessage)
            }
        } else {
            manualVerifyLauncher.launch(
                Intent(context, CloudflareActivity::class.java).apply {
                    putExtra(CloudflareActivity.EXTRA_URL, url)
                    putExtra(CloudflareActivity.EXTRA_USER_AGENT, HostEnvironment.webViewUserAgent)
                },
            )
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.sourceName.ifBlank { stringResource(R.string.sourcebrowse_source) }) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.sourcebrowse_back),
                        )
                    }
                },
                actions = {
                    if (state.status == SourceBrowseStatus.READY) {
                        TextButton(onClick = { filterRequest = viewModel.currentFilters() }) {
                            Text(stringResource(R.string.sourcebrowse_filters))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        when (state.status) {
            SourceBrowseStatus.LOADING -> LoadingContent(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )

            SourceBrowseStatus.NOT_FOUND -> MessageContent(
                message = stringResource(R.string.sourcebrowse_source_not_found),
                onBack = onBack,
                onRetry = viewModel::refresh,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )

            SourceBrowseStatus.NOT_CATALOGUE -> MessageContent(
                message = stringResource(R.string.sourcebrowse_this_source_does_not_support_browsing),
                onBack = onBack,
                onRetry = null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )

            SourceBrowseStatus.READY -> SourceBrowseContent(
                state = state,
                imageLoader = imageLoader,
                coverHeaders = coverHeaders,
                onSelectTab = viewModel::selectTab,
                onSearchDraftChange = viewModel::onSearchDraftChanged,
                onSearch = viewModel::submitSearch,
                onRetry = viewModel::retry,
                onVerify = launchManualVerification,
                onLoadMore = viewModel::loadMore,
                onOpenManga = onOpenManga,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    val filters = filterRequest
    if (filters != null) {
        FilterSheet(
            filters = filters,
            onDismiss = { filterRequest = null },
            onApply = { items ->
                viewModel.applyFilters(items)
                filterRequest = null
            },
            onReset = {
                viewModel.resetFilters()
                filterRequest = null
            },
        )
    }
}

@Composable
private fun LoadingContent(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.sourcebrowse_loading_source), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun MessageContent(
    message: String,
    onBack: () -> Unit,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Text(message, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.sourcebrowse_back)) }
                if (onRetry != null) {
                    Button(onClick = onRetry) { Text(stringResource(R.string.sourcebrowse_refresh)) }
                }
            }
        }
    }
}

@Composable
private fun SourceBrowseContent(
    state: SourceBrowseState,
    imageLoader: ImageLoader?,
    coverHeaders: Headers,
    onSelectTab: (SourceTab) -> Unit,
    onSearchDraftChange: (String) -> Unit,
    onSearch: () -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenManga: (MangaCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val pageState = state.page(state.selectedTab)

    LaunchedEffect(listState, state.selectedTab) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible to layout.totalItemsCount
        }.collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - 3) onLoadMore()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = state.tabs.indexOf(state.selectedTab).coerceAtLeast(0)) {
            state.tabs.forEach { tab ->
                Tab(
                    selected = state.selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    text = {
                        Text(
                            text = stringResource(tab.labelRes),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }

        if (state.selectedTab == SourceTab.SEARCH) {
            SearchRow(
                draft = state.searchDraft,
                onDraftChange = onSearchDraftChange,
                onSearch = onSearch,
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                pageState.isLoading && pageState.items.isEmpty() -> {
                    item { LoadingItem() }
                }

                pageState.error != null && pageState.items.isEmpty() -> {
                    item {
                        ErrorCard(
                            error = pageState.error,
                            onRetry = onRetry,
                            onVerify = onVerify,
                        )
                    }
                }

                pageState.items.isEmpty() -> {
                    item { EmptyItem() }
                }

                else -> {
                    items(pageState.items, key = { it.url }) { card ->
                        MangaRow(
                            card = card,
                            imageLoader = imageLoader,
                            headers = coverHeaders,
                            onClick = { onOpenManga(card) },
                        )
                    }
                    if (pageState.isLoadingMore) {
                        item { LoadingFooter() }
                    }
                    if (pageState.error != null) {
                        item {
                            ErrorCard(
                                error = pageState.error,
                                onRetry = onRetry,
                                onVerify = onVerify,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchRow(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSearch: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(R.string.sourcebrowse_search)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )
        Spacer(Modifier.width(8.dp))
        Button(onClick = onSearch) { Text(stringResource(R.string.sourcebrowse_search)) }
    }
}

@Composable
private fun MangaRow(
    card: MangaCard,
    imageLoader: ImageLoader?,
    headers: Headers,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(card = card, imageLoader = imageLoader, headers = headers)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = card.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            card.author?.takeIf { it.isNotBlank() }?.let { author ->
                Text(
                    text = author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Cover(
    card: MangaCard,
    imageLoader: ImageLoader?,
    headers: Headers,
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .width(72.dp)
            .height(100.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val thumbnail = card.thumbnailUrl
        if (thumbnail != null) {
            val request = remember(thumbnail, headers) {
                ImageRequest.Builder(context)
                    .data(thumbnail)
                    .headers(headers)
                    .crossfade(true)
                    .build()
            }
            if (imageLoader != null) {
                AsyncImage(
                    model = request,
                    contentDescription = card.title,
                    imageLoader = imageLoader,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AsyncImage(
                    model = request,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            Text(
                text = card.title.take(1).uppercase(),
                style = MaterialTheme.typography.titleLarge,
            )
        }
    }
}

@Composable
private fun ErrorCard(
    error: SourceBrowseError,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = error.message,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (error.isCloudflare) {
                Text(
                    text = stringResource(R.string.sourcebrowse_the_site_requires_verification_verify_in_the_bro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRetry) { Text(stringResource(R.string.sourcebrowse_retry)) }
                if (error.isCloudflare) {
                    OutlinedButton(onClick = onVerify) { Text(stringResource(R.string.sourcebrowse_verify_in_browser)) }
                }
            }
        }
    }
}

@Composable
private fun LoadingItem() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun LoadingFooter() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun EmptyItem() {
    Text(
        text = stringResource(R.string.sourcebrowse_no_results_found_in_this_source),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(24.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(
    filters: FilterList,
    onDismiss: () -> Unit,
    onApply: (List<FilterUiItem>) -> Unit,
    onReset: () -> Unit,
) {
    var uiItems by remember { mutableStateOf(FilterUiMapper.toUi(filters)) }
    val rows = remember(uiItems) { FilterUiMapper.flatten(uiItems) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.sourcebrowse_filters),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onReset) { Text(stringResource(R.string.sourcebrowse_reset)) }
                TextButton(onClick = { onApply(uiItems) }) { Text(stringResource(R.string.sourcebrowse_apply)) }
            }
            HorizontalDivider()

            if (rows.isEmpty()) {
                Text(
                    text = stringResource(R.string.sourcebrowse_this_source_has_no_filters),
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                ) {
                    items(rows, key = { it.key }) { row ->
                        FilterRowContent(row = row) { newItem ->
                            uiItems = FilterUiMapper.update(uiItems, row.path) { newItem }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterRowContent(
    row: FilterRow,
    onChange: (FilterUiItem) -> Unit,
) {
    val item = row.item
    val base = Modifier
        .fillMaxWidth()
        .padding(start = (row.depth * 12).dp, top = 4.dp, bottom = 4.dp)

    when (item) {
        is FilterUiItem.Header -> Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = base.padding(top = 8.dp),
        )

        is FilterUiItem.Separator -> HorizontalDivider(modifier = base)

        is FilterUiItem.Select -> DropdownField(
            label = item.title,
            values = item.values,
            selectedIndex = item.selectedIndex,
            modifier = base,
        ) { index ->
            onChange(item.copy(selectedIndex = index))
        }

        is FilterUiItem.CheckBox -> Row(
            modifier = base.clickable {
                onChange(item.copy(checked = !item.checked))
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = item.checked,
                onCheckedChange = { onChange(item.copy(checked = it)) },
            )
            Text(item.title)
        }

        is FilterUiItem.TriState -> Column(modifier = base) {
            Text(item.title, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = item.state == Filter.TriState.STATE_IGNORE,
                    onClick = { onChange(item.copy(state = Filter.TriState.STATE_IGNORE)) },
                    label = { Text(stringResource(R.string.sourcebrowse_ignore)) },
                )
                FilterChip(
                    selected = item.state == Filter.TriState.STATE_INCLUDE,
                    onClick = { onChange(item.copy(state = Filter.TriState.STATE_INCLUDE)) },
                    label = { Text(stringResource(R.string.sourcebrowse_include)) },
                )
                FilterChip(
                    selected = item.state == Filter.TriState.STATE_EXCLUDE,
                    onClick = { onChange(item.copy(state = Filter.TriState.STATE_EXCLUDE)) },
                    label = { Text(stringResource(R.string.sourcebrowse_exclude)) },
                )
            }
        }

        is FilterUiItem.Text -> OutlinedTextField(
            value = item.value,
            onValueChange = { onChange(item.copy(value = it)) },
            label = { Text(item.title) },
            singleLine = true,
            modifier = base,
        )

        is FilterUiItem.Sort -> Column(modifier = base) {
            DropdownField(
                label = item.title,
                values = item.values,
                selectedIndex = item.selectedIndex,
                modifier = Modifier.fillMaxWidth(),
            ) { index ->
                onChange(item.copy(selectedIndex = index))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = item.ascending,
                    onClick = { onChange(item.copy(ascending = true)) },
                    label = { Text(stringResource(R.string.sourcebrowse_ascending)) },
                )
                FilterChip(
                    selected = !item.ascending,
                    onClick = { onChange(item.copy(ascending = false)) },
                    label = { Text(stringResource(R.string.sourcebrowse_descending)) },
                )
            }
        }

        is FilterUiItem.Group -> Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            modifier = base.padding(top = 8.dp),
        )
    }
}

@Composable
private fun DropdownField(
    label: String,
    values: List<String>,
    selectedIndex: Int?,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = selectedIndex?.let { values.getOrNull(it) } ?: stringResource(R.string.sourcebrowse_not_selected),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                values.forEachIndexed { index, value ->
                    DropdownMenuItem(
                        text = { Text(value.ifBlank { stringResource(R.string.sourcebrowse_empty) }) },
                        onClick = {
                            expanded = false
                            onSelect(index)
                        },
                    )
                }
            }
        }
    }
}
