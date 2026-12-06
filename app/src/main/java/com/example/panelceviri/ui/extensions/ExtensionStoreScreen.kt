package com.example.panelceviri.ui.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.extension.ExtensionContentWarning
import com.example.panelceviri.extension.store.AvailableExtension

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionStoreScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExtensionStoreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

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
                title = { Text("Uzanti Magazasi") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.library_close),
                        )
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::refresh) { Text("Yenile") }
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

            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                label = { Text("Ara") },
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
                    label = { Text("Tumu") },
                )
                state.languages.take(6).forEach { language ->
                    AssistChip(
                        onClick = { viewModel.setLanguage(language) },
                        label = { Text(language) },
                    )
                }
                TextButton(onClick = { viewModel.setShowNsfw(!state.showNsfw) }) {
                    Text(if (state.showNsfw) "NSFW acik" else "NSFW kapali")
                }
            }

            state.storeName?.let { storeName ->
                Text(
                    text = "Magaza: $storeName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            state.error?.let { error ->
                Text(
                    text = "Hata: $error",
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

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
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

    state.pendingInstall?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingInstall,
            title = { Text("Uzanti kurulsun mu?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${pending.extension.name} - v${pending.extension.versionName}")
                    Text("Imza SHA-256:")
                    Text(
                        text = pending.signatureHashes.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = if (pending.storeKeyMatches) {
                            "Imza magaza anahtariyla eslesiyor; guvenilir listeye eklenecek."
                        } else {
                            "Imza magaza anahtariyla eslesmiyor. Kurulumdan sonra Uzantilar ekranindan guvenmeniz gerekir."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (pending.storeKeyMatches) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    Text(
                        text = "Dosya SHA-256 (butunluk): ${pending.sha256}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmInstall) { Text("Kur") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPendingInstall) { Text("Vazgec") }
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
                        text = "${extension.lang} - v${extension.versionName} - lib ${extension.libVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (extension.contentWarning == ExtensionContentWarning.NSFW) {
                    Text(
                        text = "NSFW",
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
                    Button(onClick = onUninstall) { Text("Kaldir") }
                } else {
                    Button(onClick = onInstall) { Text("Kur") }
                }
            }
        }
    }
}
