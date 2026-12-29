package com.fukivo.app.ui.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.extension.ExtensionContentWarning
import com.fukivo.app.extension.store.AvailableExtension
import com.fukivo.app.extension.store.validateStoreRepositoryUrl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionStoreScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExtensionStoreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var newRepoUrl by remember { mutableStateOf("") }
    var newRepoError by remember { mutableStateOf<String?>(null) }
    val alreadyAddedMessage = stringResource(R.string.store_this_repository_is_already_added)

    fun openAddDialog() {
        newRepoUrl = ""
        newRepoError = null
        showAddDialog = true
    }

    fun closeAddDialog() {
        showAddDialog = false
        newRepoUrl = ""
        newRepoError = null
    }

    // Bilinmeyen kaynaklar ayarindan donunce kurulumu otomatik dene.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.store_extension_store)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.library_close),
                        )
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::refresh) { Text(stringResource(R.string.store_refresh)) }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            if (state.loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            state.error?.let { error ->
                Text(
                    text = stringResource(R.string.store_error, error),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            state.message?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            if (state.storeUrls.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.store_no_extension_repository_added_yet),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { openAddDialog() }) {
                        Text(stringResource(R.string.store_add_repository_url))
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.store_repositories),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { openAddDialog() }) { Text(stringResource(R.string.store_add_repository)) }
                }
                state.storeUrls.forEach { repoUrl ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = repoUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { viewModel.removeRepository(repoUrl) }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.store_delete_repository),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    label = { Text(stringResource(R.string.store_search)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AssistChip(
                        onClick = { viewModel.setLanguage(null) },
                        label = { Text(stringResource(R.string.store_all)) },
                    )
                    state.languages.take(6).forEach { language ->
                        AssistChip(
                            onClick = { viewModel.setLanguage(language) },
                            label = { Text(language) },
                        )
                    }
                    TextButton(onClick = { viewModel.setShowNsfw(!state.showNsfw) }) {
                        Text(if (state.showNsfw) stringResource(R.string.store_nsfw_on) else stringResource(R.string.store_nsfw_off))
                    }
                }

                state.storeName?.let { storeName ->
                    Text(
                        text = stringResource(R.string.store_name, storeName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.filtered, key = { it.pkgName }) { extension ->
                        StoreExtensionCard(
                            extension = extension,
                            installed = extension.pkgName in state.installedPackages,
                            installing = state.installingPkg == extension.pkgName,
                            onInstall = { viewModel.install(extension) },
                            onUninstall = { viewModel.uninstall(extension.pkgName) },
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { closeAddDialog() },
            title = { Text(stringResource(R.string.store_add_repository)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.store_enter_a_url_starting_with_https_and_ending_with))
                    OutlinedTextField(
                        value = newRepoUrl,
                        onValueChange = { value ->
                            newRepoUrl = value
                            newRepoError = null
                        },
                        label = { Text(stringResource(R.string.store_repository_url)) },
                        placeholder = { Text("https://example.com/extensions/index.pb") },
                        singleLine = true,
                        isError = newRepoError != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    newRepoError?.let { error ->
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newRepoUrl.trim()
                        val error = validateStoreRepositoryUrl(trimmed)
                            ?: if (trimmed in state.storeUrls) alreadyAddedMessage else null
                        if (error != null) {
                            newRepoError = error
                        } else {
                            viewModel.addRepository(trimmed)
                            closeAddDialog()
                        }
                    },
                ) { Text(stringResource(R.string.store_add)) }
            },
            dismissButton = {
                TextButton(onClick = { closeAddDialog() }) { Text(stringResource(R.string.store_cancel)) }
            },
        )
    }

    state.pendingInstall?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingInstall,
            title = { Text(stringResource(R.string.store_install_extension)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            R.string.store_pending_name,
                            pending.extension.name,
                            pending.extension.versionName,
                        ),
                    )
                    Text(stringResource(R.string.store_signature_sha_256))
                    Text(
                        text = pending.signatureHashes.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = if (pending.storeKeyMatches) {
                            stringResource(R.string.store_the_signature_matches_the_store_key_it_will_be_a)
                        } else {
                            stringResource(R.string.store_the_signature_does_not_match_the_store_key_you_m)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (pending.storeKeyMatches) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    Text(
                        text = stringResource(R.string.store_file_sha, pending.sha256),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmInstall) { Text(stringResource(R.string.store_install)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPendingInstall) { Text(stringResource(R.string.store_cancel_2)) }
            },
        )
    }
}

@Composable
private fun StoreExtensionCard(
    extension: AvailableExtension,
    installed: Boolean,
    installing: Boolean,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = extension.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            R.string.store_ext_meta,
                            extension.lang,
                            extension.versionName,
                            extension.libVersion,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (extension.contentWarning == ExtensionContentWarning.NSFW) {
                    Text(
                        text = stringResource(R.string.store_nsfw),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            if (extension.sources.isNotEmpty()) {
                Text(
                    text = extension.sources.take(3).joinToString { it.name },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (installing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                } else if (installed) {
                    Button(onClick = onUninstall) { Text(stringResource(R.string.store_remove)) }
                } else {
                    Button(onClick = onInstall) { Text(stringResource(R.string.store_install)) }
                }
            }
        }
    }
}
