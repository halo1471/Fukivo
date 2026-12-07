package com.example.panelceviri.ui.extensions

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.extension.ExtensionFailureReason
import com.example.panelceviri.extension.HostExtension
import com.example.panelceviri.extension.HostEnvironment
import com.example.panelceviri.extension.debug.HttpDiagnosticResult
import com.example.panelceviri.extension.web.HostWebViewActivity
import eu.kanade.tachiyomi.network.NetworkLogEntry
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionsScreen(
    onBack: () -> Unit,
    onOpenStore: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExtensionsViewModel = hiltViewModel(),
) {
    val extensions by viewModel.extensions.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val tests by viewModel.tests.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val networkLogEnabled by viewModel.networkLogEnabled.collectAsStateWithLifecycle()
    val networkLog by viewModel.networkLog.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Uzantilar") },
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
                    TextButton(onClick = onOpenStore) { Text("Magaza") }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loading) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }

            if (error != null) {
                item {
                    Text(
                        text = "Hata: $error",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            if (!loading && extensions.isEmpty()) {
                item {
                    Text("Kurulu uzanti bulunamadi. Uzanti Magazasi'ndan bir uzanti kurun.")
                }
            }

            items(extensions, key = { it.pkgName }) { extension ->
                ExtensionCard(
                    extension = extension,
                    tests = tests,
                    diagnostics = diagnostics,
                    onTrust = viewModel::trustAndLoad,
                    onTest = { source -> viewModel.testPopular(extension, source) },
                    onHttpDiagnostic = { source -> viewModel.runHttpDiagnostic(extension, source) },
                    onOpenBrowser = { source -> openInBrowser(context, source) },
                    onUninstall = { viewModel.uninstall(extension.pkgName) },
                )
            }

            item {
                NetworkLogCard(
                    enabled = networkLogEnabled,
                    entries = networkLog,
                    onEnabledChange = viewModel::setNetworkLogEnabled,
                    onClear = viewModel::clearNetworkLog,
                )
            }
        }
    }
}

@Composable
private fun ExtensionCard(
    extension: HostExtension,
    tests: Map<String, SourceTestState>,
    diagnostics: Map<String, HttpDiagnosticResult>,
    onTrust: (String) -> Unit,
    onTest: (Source) -> Unit,
    onHttpDiagnostic: (Source) -> Unit,
    onOpenBrowser: (Source) -> Unit,
    onUninstall: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = extension.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${extension.pkgName} - v${extension.versionName} - lib ${extension.libVersionText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = extension.contentWarning.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            if (extension.failureReason != null) {
                Text(
                    text = extension.failureReason.label,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (extension.failureReason == ExtensionFailureReason.UNTRUSTED && extension.signatureHash != null) {
                Text("Imza SHA-256:")
                SelectionContainer {
                    Text(
                        text = extension.signatureHash,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(onClick = { onTrust(extension.signatureHash) }) {
                    Text("Guven ve Yukle")
                }
            }

            if (extension.failureDetails != null && extension.failureReason != ExtensionFailureReason.UNTRUSTED) {
                SelectionContainer {
                    Text(
                        text = extension.failureDetails,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 10,
                    )
                }
            }

            if (extension.isLoaded) {
                extension.sources.forEach { source ->
                    val key = "${extension.pkgName}#${source.id}"

                    HorizontalDivider()
                    Text(
                        text = "${source.name} (${source.lang})",
                        style = MaterialTheme.typography.titleSmall,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { onTest(source) }) { Text("Test: Populer") }
                        TextButton(onClick = { onHttpDiagnostic(source) }) { Text("HTTP Tanilama") }
                        TextButton(onClick = { onOpenBrowser(source) }) { Text("Tarayicida dogrula") }
                    }

                    when (val result = tests[key]) {
                        null -> Unit
                        SourceTestState.Loading -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        is SourceTestState.Titles -> Column {
                            Text(
                                text = "Basarili: ${result.titles.size} baslik",
                                color = MaterialTheme.colorScheme.primary,
                            )
                            result.titles.forEach { title ->
                                Text(text = "- $title", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        is SourceTestState.Failure -> Column {
                            Text(
                                text = result.missingClass ?: "Test basarisiz",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            SelectionContainer {
                                Text(
                                    text = result.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 12,
                                )
                            }
                            if (result.cloudflare) {
                                Text(
                                    text = "Site Cloudflare dogrulamasi istiyor. Sayfayi acip " +
                                        "dogrulamayi elle tamamlayin, sonra testi yeniden calistirin.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(onClick = { onOpenBrowser(source) }) {
                                    Text("Tarayicida dogrula")
                                }
                            }
                            TextButton(
                                onClick = { clipboard.setText(AnnotatedString(result.text)) },
                            ) { Text("Stacktrace kopyala") }
                        }
                    }

                    diagnostics[key]?.let { diagnostic ->
                        SelectionContainer {
                            Text(
                                text = buildString {
                                    appendLine("URL: ${diagnostic.url}")
                                    appendLine("Kod: ${diagnostic.code ?: "-"}")
                                    appendLine("Server: ${diagnostic.server ?: "-"}")
                                    appendLine("cf-mitigated: ${diagnostic.cfMitigated ?: "-"}")
                                    appendLine("UA eslesiyor: ${if (diagnostic.userAgentsMatch) "evet" else "hayir"}")
                                    appendLine("OkHttp UA: ${diagnostic.okhttpUserAgent}")
                                    appendLine("WebView UA: ${diagnostic.webViewUserAgent}")
                                    appendLine("cf_clearance: ${if (diagnostic.clearancePresent) "var" else "yok"}")
                                    if (diagnostic.error != null) {
                                        appendLine("Hata: ${diagnostic.error}")
                                    } else {
                                        append("Govde: ${diagnostic.bodyHead.orEmpty()}")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onUninstall) { Text("Kaldir") }
            }
        }
    }
}

@Composable
private fun NetworkLogCard(
    enabled: Boolean,
    entries: List<NetworkLogEntry>,
    onEnabledChange: (Boolean) -> Unit,
    onClear: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ag gunlugu", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Cerez ve govde kaydedilmez; son 15 istek tutulur.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }

            if (enabled) {
                if (entries.isEmpty()) {
                    Text("Henuz istek yok.", style = MaterialTheme.typography.bodySmall)
                } else {
                    entries.forEach { entry ->
                        Column {
                            Text(
                                text = "${entry.code} ${entry.url}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = "Server: ${entry.server ?: "-"} - cf: ${entry.cfMitigated ?: "-"} - ${entry.durationMs} ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(onClick = onClear) { Text("Temizle") }
                }
            }
        }
    }
}

private fun openInBrowser(context: Context, source: Source) {
    val baseUrl = (source as? HttpSource)?.baseUrl ?: return
    val userAgent = HostEnvironment.networkHelper.defaultUserAgentProvider()

    context.startActivity(
        Intent(context, HostWebViewActivity::class.java).apply {
            putExtra(HostWebViewActivity.EXTRA_URL, baseUrl)
            putExtra(HostWebViewActivity.EXTRA_USER_AGENT, userAgent)
        },
    )
}
