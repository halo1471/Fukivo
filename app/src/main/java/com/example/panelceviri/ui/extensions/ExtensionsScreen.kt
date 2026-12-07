package com.example.panelceviri.ui.extensions

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.extension.ExtensionFailureReason
import com.example.panelceviri.extension.ExtensionLanguages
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
    val selectedLanguages by viewModel.selectedLanguages.collectAsStateWithLifecycle()
    val networkLogEnabled by viewModel.networkLogEnabled.collectAsStateWithLifecycle()
    val networkLog by viewModel.networkLog.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Uzantılar") },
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
                    TextButton(onClick = onOpenStore) { Text("Mağaza") }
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
                    Text("Kurulu uzantı bulunamadı. Uzantı Mağazası'ndan bir uzantı kurun.")
                }
            }

            items(extensions, key = { it.pkgName }) { extension ->
                ExtensionCard(
                    extension = extension,
                    selectedLanguages = selectedLanguages[extension.pkgName],
                    tests = tests,
                    diagnostics = diagnostics,
                    onLanguagesChange = { languages ->
                        viewModel.setSelectedLanguages(extension.pkgName, languages)
                    },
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

/**
 * Tek eklenti karti. Varsayilan olarak kapalidir; basliga dokununca acilir.
 *
 * Acilan icerik ayri bir kaydirma kabi kullanmaz: tum liste dis LazyColumn
 * icinde akar, boylece ic ice iki dikey kaydirma olusmaz.
 */
@Composable
private fun ExtensionCard(
    extension: HostExtension,
    selectedLanguages: Set<String>?,
    tests: Map<String, SourceTestState>,
    diagnostics: Map<String, HttpDiagnosticResult>,
    onLanguagesChange: (Set<String>) -> Unit,
    onTrust: (String) -> Unit,
    onTest: (Source) -> Unit,
    onHttpDiagnostic: (Source) -> Unit,
    onOpenBrowser: (Source) -> Unit,
    onUninstall: () -> Unit,
) {
    var expanded by rememberSaveable(extension.pkgName) { mutableStateOf(false) }
    var languageQuery by rememberSaveable(extension.pkgName) { mutableStateOf("") }

    val languages = remember(extension.sources) {
        ExtensionLanguages.languagesOf(extension.sources)
    }
    val selection = remember(selectedLanguages, languages) {
        ExtensionLanguages.resolveSelection(selectedLanguages, languages)
    }
    val visibleSources = remember(extension.sources, selection) {
        ExtensionLanguages.filterSources(extension.sources, selection)
    }
    val sourceCounts = remember(extension.sources) {
        ExtensionLanguages.sourceCounts(extension.sources)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = extension.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "v${extension.versionName} - ${extension.sources.size} kaynak",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (expanded) "Kapat" else "Aç",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (extension.failureReason != null) {
                Text(
                    text = extension.failureReason.label,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (expanded) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${extension.pkgName} - lib ${extension.libVersionText} - " +
                            extension.contentWarning.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (extension.failureReason == ExtensionFailureReason.UNTRUSTED &&
                        extension.signatureHash != null
                    ) {
                        Text("İmza SHA-256:")
                        SelectionContainer {
                            Text(
                                text = extension.signatureHash,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(onClick = { onTrust(extension.signatureHash) }) {
                            Text("Güven ve Yükle")
                        }
                    }

                    if (extension.failureDetails != null &&
                        extension.failureReason != ExtensionFailureReason.UNTRUSTED
                    ) {
                        SelectionContainer {
                            Text(
                                text = extension.failureDetails,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 10,
                            )
                        }
                    }

                    if (extension.isLoaded) {
                        if (languages.size > 1) {
                            LanguageSelector(
                                languages = languages,
                                selected = selection,
                                sourceCounts = sourceCounts,
                                query = languageQuery,
                                onQueryChange = { languageQuery = it },
                                onToggle = { language ->
                                    onLanguagesChange(ExtensionLanguages.toggle(selection, language))
                                },
                            )
                        }

                        HorizontalDivider()
                        Text(
                            text = "Kaynaklar (${visibleSources.size}/${extension.sources.size})",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (visibleSources.size != extension.sources.size) {
                            Text(
                                text = "Dil filtresi nedeniyle gizlenen kaynak: " +
                                    (extension.sources.size - visibleSources.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        visibleSources.forEach { source ->
                            val key = "${extension.pkgName}#${source.id}"
                            SourceSection(
                                source = source,
                                testState = tests[key],
                                diagnostic = diagnostics[key],
                                onTest = { onTest(source) },
                                onHttpDiagnostic = { onHttpDiagnostic(source) },
                                onOpenBrowser = { onOpenBrowser(source) },
                            )
                        }
                    }

                    HorizontalDivider()
                    TextButton(onClick = onUninstall) { Text("Kaldır") }
                }
            }
        }
    }
}

/**
 * Cok dilli eklentilerde dil secimi. Liste kaydirilabilir bir kutu degildir;
 * dis LazyColumn ile birlikte akar. Arama kutusu listeyi daraltir.
 */
@Composable
private fun LanguageSelector(
    languages: List<String>,
    selected: Set<String>,
    sourceCounts: Map<String, Int>,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggle: (String) -> Unit,
) {
    HorizontalDivider()
    Text(
        text = "Diller (${selected.size}/${languages.size})",
        style = MaterialTheme.typography.titleSmall,
    )
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Dil ara") },
        singleLine = true,
    )

    val filtered = languages.filter { language ->
        query.isBlank() || language.contains(query.trim(), ignoreCase = true)
    }

    if (filtered.isEmpty()) {
        Text(
            text = "Eşleşen dil yok.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Column {
            filtered.forEach { language ->
                val checked = language in selected
                // Son secili dil kaldirilamaz.
                val locked = checked && selected.size == 1

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !locked) { onToggle(language) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { if (!locked) onToggle(language) },
                        enabled = !locked,
                    )
                    Text(
                        text = language,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${sourceCounts[language] ?: 0} kaynak",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    Text(
        text = "En az bir dil seçili kalmalı.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SourceSection(
    source: Source,
    testState: SourceTestState?,
    diagnostic: HttpDiagnosticResult?,
    onTest: () -> Unit,
    onHttpDiagnostic: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    HorizontalDivider()
    Text(
        text = "${source.name} (${source.lang.ifBlank { ExtensionLanguages.ALL }})",
        style = MaterialTheme.typography.titleSmall,
    )

    // Dar ekranda butonlar alt satira gecer; metin harf harf kirilmaz.
    FlowRowButtons(
        actions = listOf(
            "Test: Popüler" to onTest,
            "HTTP Tanılama" to onHttpDiagnostic,
            "Tarayıcıda doğrula" to onOpenBrowser,
        ),
    )

    when (testState) {
        null -> Unit
        SourceTestState.Loading -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
        is SourceTestState.Titles -> Column {
            Text(
                text = "Başarılı: ${testState.titles.size} başlık",
                color = MaterialTheme.colorScheme.primary,
            )
            testState.titles.forEach { title ->
                Text(text = "- $title", style = MaterialTheme.typography.bodySmall)
            }
        }

        is SourceTestState.Failure -> Column {
            Text(
                text = testState.missingClass ?: "Test başarısız",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            SelectionContainer {
                Text(
                    text = testState.text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 12,
                )
            }
            if (testState.cloudflare) {
                Text(
                    text = "Site Cloudflare doğrulaması istiyor. Sayfayı açıp doğrulamayı " +
                        "elle tamamlayın, sonra testi yeniden çalıştırın.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onOpenBrowser) { Text("Tarayıcıda doğrula") }
            }
            TextButton(
                onClick = { clipboard.setText(AnnotatedString(testState.text)) },
            ) { Text("Stacktrace kopyala") }
        }
    }

    diagnostic?.let {
        SelectionContainer {
            Text(
                text = buildString {
                    appendLine("URL: ${it.url}")
                    appendLine("Kod: ${it.code ?: "-"}")
                    appendLine("Server: ${it.server ?: "-"}")
                    appendLine("cf-mitigated: ${it.cfMitigated ?: "-"}")
                    appendLine("UA eşleşiyor: ${if (it.userAgentsMatch) "evet" else "hayır"}")
                    appendLine("OkHttp UA: ${it.okhttpUserAgent}")
                    appendLine("WebView UA: ${it.webViewUserAgent}")
                    appendLine("cf_clearance: ${if (it.clearancePresent) "var" else "yok"}")
                    if (it.error != null) {
                        appendLine("Hata: ${it.error}")
                    } else {
                        append("Gövde: ${it.bodyHead.orEmpty()}")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowButtons(actions: List<Pair<String, () -> Unit>>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        actions.forEach { (label, action) ->
            TextButton(onClick = action) {
                Text(
                    text = label,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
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
                    Text("Ağ günlüğü", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Çerez ve gövde kaydedilmez; son 15 istek tutulur.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }

            if (enabled) {
                if (entries.isEmpty()) {
                    Text("Henüz istek yok.", style = MaterialTheme.typography.bodySmall)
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
