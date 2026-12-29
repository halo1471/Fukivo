package com.fukivo.app.ui.extensions

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.extension.ExtensionContentWarning
import com.fukivo.app.extension.ExtensionFailureReason
import com.fukivo.app.extension.ExtensionLanguages
import com.fukivo.app.extension.ExtensionTrustStatus
import com.fukivo.app.extension.HostExtension
import com.fukivo.app.extension.HostEnvironment
import com.fukivo.app.extension.SignatureHasher
import com.fukivo.app.extension.UninstallOutcome
import com.fukivo.app.extension.UninstallSummary
import com.fukivo.app.extension.classifyUninstallResult
import com.fukivo.app.extension.debug.HttpDiagnosticResult
import com.fukivo.app.extension.extensionContentWarningLabel
import com.fukivo.app.extension.extensionSourceDetails
import com.fukivo.app.extension.extensionTrustStatus
import com.fukivo.app.extension.sharedInstalledExtensions
import com.fukivo.app.extension.sharedStoreSigningKey
import com.fukivo.app.extension.sharedTrustedSigningKey
import com.fukivo.app.extension.store.EXTENSION_SIGNATURE_MISMATCH_MESSAGE
import com.fukivo.app.extension.store.ExtensionUpdate
import com.fukivo.app.extension.web.HostWebViewActivity
import com.fukivo.app.ui.components.ModernIconBadge
import eu.kanade.tachiyomi.network.NetworkLogEntry
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionsScreen(
    onBack: () -> Unit,
    onOpenStore: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExtensionsViewModel = hiltViewModel(),
    updateViewModel: ExtensionUpdateViewModel = hiltViewModel(),
) {
    val extensions by viewModel.extensions.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val tests by viewModel.tests.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val selectedLanguages by viewModel.selectedLanguages.collectAsStateWithLifecycle()
    val networkLogEnabled by viewModel.networkLogEnabled.collectAsStateWithLifecycle()
    val networkLog by viewModel.networkLog.collectAsStateWithLifecycle()
    val trustedSignatures by viewModel.trustedSignatures.collectAsStateWithLifecycle()
    val storeSigningKeys by viewModel.storeSigningKeys.collectAsStateWithLifecycle()
    val uninstallState by viewModel.uninstallState.collectAsStateWithLifecycle()
    val pendingUpdates by updateViewModel.pendingUpdates.collectAsStateWithLifecycle()
    val updateChecking by updateViewModel.checking.collectAsStateWithLifecycle()
    val updateRunning by updateViewModel.updateRunning.collectAsStateWithLifecycle()
    val updateProgress by updateViewModel.updateProgress.collectAsStateWithLifecycle()
    val updateSummary by updateViewModel.updateSummary.collectAsStateWithLifecycle()
    val lastCheckedAt by updateViewModel.lastCheckedAt.collectAsStateWithLifecycle()
    val updateError by updateViewModel.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingUninstallResult by remember { mutableStateOf<CompletableDeferred<ActivityResult>?>(null) }
    val uninstallLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val pending = pendingUninstallResult
        pendingUninstallResult = null
        pending?.complete(result)
    }

    val requestSystemUninstall: suspend (String) -> UninstallOutcome = request@{ pkgName ->
        if (pendingUninstallResult != null) return@request UninstallOutcome.FAILED

        val deferred = CompletableDeferred<ActivityResult>()
        pendingUninstallResult = deferred
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkgName")).apply {
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }

        val launched = try {
            uninstallLauncher.launch(intent)
            true
        } catch (cancellation: CancellationException) {
            if (pendingUninstallResult === deferred) pendingUninstallResult = null
            throw cancellation
        } catch (_: Throwable) {
            false
        }
        if (!launched) {
            if (pendingUninstallResult === deferred) pendingUninstallResult = null
            return@request UninstallOutcome.FAILED
        }

        try {
            val result = deferred.await()
            classifyUninstallResult(
                resultCode = result.resultCode,
                packageInstalledAfter = viewModel.isPackageInstalled(pkgName),
                cancelledResultCode = Activity.RESULT_CANCELED,
            )
        } finally {
            if (pendingUninstallResult === deferred) pendingUninstallResult = null
        }
    }

    var pendingRemovePkgName by remember { mutableStateOf<String?>(null) }
    var multiRemoveConfirm by remember { mutableStateOf(false) }

    val uninstallSummary = uninstallState.summary
    LaunchedEffect(uninstallSummary) {
        val summary = uninstallSummary ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(summary.userMessage())
        viewModel.clearUninstallSummary()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.extensions_extensions)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.library_close),
                        )
                    }
                },
                actions = {
                    if (uninstallState.selectionMode) {
                        TextButton(
                            onClick = viewModel::cancelSelection,
                            enabled = !uninstallState.running,
                        ) { Text(stringResource(R.string.extensions_cancel)) }
                        TextButton(
                            onClick = viewModel::selectAllInstalled,
                            enabled = !uninstallState.running,
                        ) { Text(stringResource(R.string.extensions_select_all)) }
                        Button(
                            onClick = { multiRemoveConfirm = true },
                            enabled = uninstallState.selectedPkgNames.isNotEmpty() && !uninstallState.running,
                        ) {
                            Text(
                                stringResource(
                                    R.string.extensions_selected_remove_count,
                                    uninstallState.selectedPkgNames.size,
                                ),
                            )
                        }
                    } else {
                        TextButton(
                            onClick = viewModel::startSelection,
                            enabled = !uninstallState.running && extensions.isNotEmpty(),
                        ) { Text(stringResource(R.string.extensions_select)) }
                        TextButton(onClick = viewModel::refresh, enabled = !uninstallState.running) { Text(stringResource(R.string.extensions_refresh)) }
                        TextButton(onClick = onOpenStore, enabled = !uninstallState.running) { Text(stringResource(R.string.extensions_store)) }
                    }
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
                        text = stringResource(R.string.extensions_error, error ?: ""),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            if (!loading && extensions.isEmpty()) {
                item {
                    Text(stringResource(R.string.extensions_no_installed_extensions_found_install_an_extensi))
                }
            }

            item(key = "extension-update-check") {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = updateViewModel::checkForUpdates, enabled = !updateChecking && !updateRunning) {
                        Text(stringResource(R.string.extensions_check_for_updates))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = lastCheckedAt?.let {
                            java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
                        } ?: stringResource(R.string.extensions_not_checked_yet),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (pendingUpdates.isNotEmpty()) {
                item(key = "extension-updates-group") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(R.string.extensions_updates_count, pendingUpdates.size),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Button(
                                onClick = updateViewModel::updateAll,
                                enabled = !updateRunning && !updateChecking,
                            ) { Text(stringResource(R.string.extensions_update_all)) }
                        }
                    }
                }
            }

            if (updateRunning || updateProgress.total > 0 || updateSummary != null || updateError != null) {
                item(key = "extension-update-status") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (updateRunning || updateProgress.total > 0) {
                                val progressFraction = if (updateProgress.total > 0) {
                                    updateProgress.current.toFloat() / updateProgress.total.toFloat()
                                } else {
                                    0f
                                }
                                LinearProgressIndicator(
                                    progress = { progressFraction },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    updateProgress.label.ifBlank {
                                        stringResource(
                                            R.string.extensions_progress_fraction,
                                            0,
                                            updateProgress.total,
                                        )
                                    },
                                )
                            }
                            updateSummary?.let { summary ->
                                Text(summary.userMessage())
                                if (summary.signatureMismatch > 0) Text(EXTENSION_SIGNATURE_MISMATCH_MESSAGE)
                            }
                            updateError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }

            val updateByPkg = pendingUpdates.associateBy { it.pkgName }

            items(extensions, key = { it.pkgName }) { extension ->
                ExtensionCard(
                    extension = extension,
                    installedExtensions = extensions,
                    update = updateByPkg[extension.pkgName],
                    selectedLanguages = selectedLanguages[extension.pkgName],
                    tests = tests,
                    diagnostics = diagnostics,
                    trustedSignatures = trustedSignatures,
                    storeSigningKeys = storeSigningKeys,
                    selectionMode = uninstallState.selectionMode,
                    selected = extension.pkgName in uninstallState.selectedPkgNames,
                    actionsEnabled = !uninstallState.running,
                    onToggleSelection = { viewModel.toggleSelection(extension.pkgName) },
                    onLanguagesChange = { languages ->
                        viewModel.setSelectedLanguages(extension.pkgName, languages)
                    },
                    onTrust = viewModel::trustAndLoad,
                    onRevokeTrustedSignature = viewModel::revokeTrustedSignature,
                    onUpdate = updateViewModel::update,
                    onTest = { source -> viewModel.testPopular(extension, source) },
                    onHttpDiagnostic = { source -> viewModel.runHttpDiagnostic(extension, source) },
                    onOpenBrowser = { source -> openInBrowser(context, source) },
                    onUninstall = { pendingRemovePkgName = extension.pkgName },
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

    pendingRemovePkgName?.let { pkgName ->
        val extension = extensions.firstOrNull { it.pkgName == pkgName }
        val displayName = extension?.name ?: pkgName
        AlertDialog(
            onDismissRequest = { if (!uninstallState.running) pendingRemovePkgName = null },
            title = { Text(stringResource(R.string.extensions_remove_extension)) },
            text = {
                Text(stringResource(R.string.extensions_remove_one_message, displayName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRemovePkgName = null
                        viewModel.removeOne(pkgName, requestSystemUninstall)
                    },
                    enabled = !uninstallState.running,
                ) { Text(stringResource(R.string.extensions_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemovePkgName = null }, enabled = !uninstallState.running) {
                    Text(stringResource(R.string.extensions_cancel))
                }
            },
        )
    }

    if (multiRemoveConfirm) {
        val count = uninstallState.selectedPkgNames.size
        AlertDialog(
            onDismissRequest = { if (!uninstallState.running) multiRemoveConfirm = false },
            title = { Text(stringResource(R.string.extensions_remove_many_title, count)) },
            text = {
                Text(stringResource(R.string.extensions_remove_many_message, count))
            },
            confirmButton = {
                Button(
                    onClick = {
                        multiRemoveConfirm = false
                        viewModel.removeSelected(requestSystemUninstall)
                    },
                    enabled = count > 0 && !uninstallState.running,
                ) { Text(stringResource(R.string.extensions_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { multiRemoveConfirm = false }, enabled = !uninstallState.running) {
                    Text(stringResource(R.string.extensions_cancel))
                }
            },
        )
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
    installedExtensions: List<HostExtension>,
    update: ExtensionUpdate?,
    selectedLanguages: Set<String>?,
    tests: Map<String, SourceTestState>,
    diagnostics: Map<String, HttpDiagnosticResult>,
    trustedSignatures: Set<String>,
    storeSigningKeys: Set<String>,
    selectionMode: Boolean,
    selected: Boolean,
    actionsEnabled: Boolean,
    onToggleSelection: () -> Unit,
    onLanguagesChange: (Set<String>) -> Unit,
    onTrust: (String) -> Unit,
    onRevokeTrustedSignature: (String) -> Unit,
    onUpdate: (ExtensionUpdate) -> Unit,
    onTest: (Source) -> Unit,
    onHttpDiagnostic: (Source) -> Unit,
    onOpenBrowser: (Source) -> Unit,
    onUninstall: () -> Unit,
) {
    var expanded by rememberSaveable(extension.pkgName) { mutableStateOf(false) }
    var languageQuery by rememberSaveable(extension.pkgName) { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var showRevokeConfirm by remember { mutableStateOf(false) }

    val trustStatus = extensionTrustStatus(extension, trustedSignatures, storeSigningKeys)
    val sharedInstalled = sharedInstalledExtensions(extension, installedExtensions)
    val sharedStore = sharedStoreSigningKey(extension, storeSigningKeys)
    val sharedTrusted = sharedTrustedSigningKey(extension, trustedSignatures)
    val sharedNames = sharedInstalled.map { it.name.ifBlank { it.pkgName } }
    val sharedAnything = sharedNames.isNotEmpty() || sharedStore || sharedTrusted
    val contentWarningLabel = stringResource(
        when (extension.contentWarning) {
            ExtensionContentWarning.SAFE -> R.string.extensions_safe
            ExtensionContentWarning.MIXED -> R.string.extensions_mixed
            ExtensionContentWarning.NSFW -> R.string.extensions_nsfw
        },
    )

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

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = { onToggleSelection() })
                }
                ModernIconBadge(
                    icon = Icons.Rounded.Build,
                    containerColor = if (extension.isLoaded) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (extension.isLoaded) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = extension.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = stringResource(
                            R.string.extensions_version_sources,
                            extension.versionName,
                            extension.sources.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!selectionMode) {
                    Text(
                        text = if (expanded) stringResource(R.string.extensions_close) else stringResource(R.string.extensions_open),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Box {
                        IconButton(onClick = { menuOpen = true }, enabled = actionsEnabled) {
                            Icon(imageVector = Icons.Filled.MoreVert, contentDescription = stringResource(R.string.extensions_details_and_removal))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.extensions_details)) },
                                onClick = { menuOpen = false; showDetails = true },
                            )
                            if (extension.signatureHash != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.extensions_delete_trusted_signature)) },
                                    onClick = { menuOpen = false; showRevokeConfirm = true },
                                    enabled = actionsEnabled,
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.extensions_remove), color = MaterialTheme.colorScheme.error) },
                                onClick = { menuOpen = false; onUninstall() },
                                enabled = actionsEnabled,
                            )
                        }
                    }
                }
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
                        text = stringResource(
                            R.string.extensions_pkg_lib_warning,
                            extension.pkgName,
                            extension.libVersionText,
                            contentWarningLabel,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (update != null) {
                        Text(
                            text = stringResource(
                                R.string.extensions_update_version_pair,
                                update.currentVersionName,
                                update.currentVersionCode,
                                update.newVersionName,
                                update.newVersionCode,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = { onUpdate(update) }, enabled = actionsEnabled) { Text(stringResource(R.string.extensions_update)) }
                    }

                    if (extension.failureReason == ExtensionFailureReason.UNTRUSTED &&
                        extension.signatureHash != null
                    ) {
                        Text(stringResource(R.string.extensions_signature_sha_256))
                        SelectionContainer {
                            Text(
                                text = extension.signatureHash,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(onClick = { onTrust(extension.signatureHash) }) {
                            Text(stringResource(R.string.extensions_trust_and_load))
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
                            text = stringResource(
                                R.string.extensions_sources_count,
                                visibleSources.size,
                                extension.sources.size,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (visibleSources.size != extension.sources.size) {
                            Text(
                                text = stringResource(
                                    R.string.extensions_hidden_by_language,
                                    extension.sources.size - visibleSources.size,
                                ),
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
                }
            }
        }
    }

    if (showDetails) {
        ExtensionDetailsDialog(
            extension = extension,
            trustStatus = trustStatus,
            onDismiss = { showDetails = false },
        )
    }

    if (showRevokeConfirm && extension.signatureHash != null) {
        val signature = extension.signatureHash
        val sharedSignatureMessage = stringResource(
            R.string.extensions_shared_signature,
            sharedNames.joinToString(", "),
        )
        val sharedStoreMessage = stringResource(R.string.extensions_shared_store_manual)
        val revokeMessage = stringResource(R.string.extensions_revoke_message)
        val sharedMessage = buildList {
            if (sharedNames.isNotEmpty()) add(sharedSignatureMessage)
            if (sharedStore || sharedTrusted) add(sharedStoreMessage)
        }.joinToString(". ")
        AlertDialog(
            onDismissRequest = { showRevokeConfirm = false },
            title = { Text(stringResource(R.string.extensions_delete_trusted_signature_2)) },
            text = {
                Text(
                    buildString {
                        append(revokeMessage)
                        if (sharedAnything) {
                            append("\n\n")
                            append(sharedMessage)
                            append(".")
                        }
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRevokeConfirm = false
                        onRevokeTrustedSignature(signature)
                    },
                ) { Text(stringResource(R.string.extensions_delete)) }
            },
            dismissButton = { TextButton(onClick = { showRevokeConfirm = false }) { Text(stringResource(R.string.extensions_cancel)) } },
        )
    }
}

@Composable
private fun ExtensionDetailsDialog(
    extension: HostExtension,
    trustStatus: ExtensionTrustStatus,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var actionError by remember(extension.pkgName) { mutableStateOf<String?>(null) }

    val trustLabel = when (trustStatus) {
        ExtensionTrustStatus.TRUSTED -> stringResource(R.string.extensions_trusted_signature)
        ExtensionTrustStatus.UNTRUSTED -> stringResource(R.string.extensions_untrusted_signature)
        ExtensionTrustStatus.UNSIGNED -> stringResource(R.string.extensions_unsigned)
        ExtensionTrustStatus.UNKNOWN -> stringResource(R.string.extensions_unknown)
        ExtensionTrustStatus.NOT_AVAILABLE -> stringResource(R.string.extensions_not_available)
    }
    val signature = extension.signatureHash
    val sourceDetails = extensionSourceDetails(extension)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.extensions_extension_details)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DetailLine(stringResource(R.string.extensions_extension), extension.name.ifBlank { extension.pkgName })
                DetailLine(stringResource(R.string.extensions_package_name), extension.pkgName)
                DetailLine(stringResource(R.string.extensions_version_name), extension.versionName.ifBlank { stringResource(R.string.extensions_unknown) })
                DetailLine(stringResource(R.string.extensions_version_code), extension.versionCode.toString())
                DetailLine(stringResource(R.string.extensions_lib_version), extension.libVersionText)
                DetailLine(stringResource(R.string.extensions_content_warning), extensionContentWarningLabel(extension.contentWarning))
                DetailLine(stringResource(R.string.extensions_trust_status), trustLabel)
                extension.failureReason?.let { reason -> DetailLine(stringResource(R.string.extensions_error_2), reason.label) }
                extension.failureDetails?.takeIf { it.isNotBlank() }?.let { details ->
                    SelectionContainer { Text(details, style = MaterialTheme.typography.bodySmall) }
                }

                HorizontalDivider()
                Text(stringResource(R.string.extensions_signature_sha_256_2), style = MaterialTheme.typography.labelMedium)
                if (signature == null) {
                    Text(stringResource(R.string.extensions_no_signature_information), style = MaterialTheme.typography.bodySmall)
                } else {
                    SelectionContainer { Text(signature, style = MaterialTheme.typography.bodySmall) }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(signature)) }) { Text(stringResource(R.string.extensions_copy)) }
                }

                HorizontalDivider()
                Text(
                    stringResource(R.string.extensions_sources_count_dialog, sourceDetails.size),
                    style = MaterialTheme.typography.labelMedium,
                )
                if (sourceDetails.isEmpty()) {
                    Text(stringResource(R.string.extensions_source_list_is_empty), style = MaterialTheme.typography.bodySmall)
                } else {
                    sourceDetails.forEach { source ->
                        val nsfw = when (source.nsfw) {
                            true -> stringResource(R.string.extensions_yes)
                            false -> stringResource(R.string.extensions_no)
                            null -> stringResource(R.string.extensions_unknown)
                        }
                        val sourceName = source.name.ifBlank { stringResource(R.string.extensions_unknown) }
                        Text(
                            stringResource(R.string.extensions_source_detail, sourceName, source.lang, nsfw),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                val appSettingsError = stringResource(R.string.extensions_app_settings_error)
                val appSettingsIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", extension.pkgName, null),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                TextButton(
                    onClick = {
                        val opened = runCatching { context.startActivity(appSettingsIntent); true }.getOrDefault(false)
                        actionError = if (opened) null else appSettingsError
                    },
                ) { Text(stringResource(R.string.extensions_system_app_settings)) }
                actionError?.let { error ->
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.extensions_close)) } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        SelectionContainer { Text(value, style = MaterialTheme.typography.bodySmall) }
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
        text = stringResource(R.string.extensions_languages_count, selected.size, languages.size),
        style = MaterialTheme.typography.titleSmall,
    )
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.extensions_search_languages)) },
        singleLine = true,
    )

    val filtered = languages.filter { language ->
        query.isBlank() || language.contains(query.trim(), ignoreCase = true)
    }

    if (filtered.isEmpty()) {
        Text(
            text = stringResource(R.string.extensions_no_matching_language),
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
                        text = stringResource(R.string.extensions_source_count, sourceCounts[language] ?: 0),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    Text(
        text = stringResource(R.string.extensions_at_least_one_language_must_stay_selected),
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
        text = stringResource(
            R.string.extensions_source_title,
            source.name,
            source.lang.ifBlank { ExtensionLanguages.ALL },
        ),
        style = MaterialTheme.typography.titleSmall,
    )

    // Dar ekranda butonlar alt satira gecer; metin harf harf kirilmaz.
    FlowRowButtons(
        actions = listOf(
            stringResource(R.string.extensions_test_popular) to onTest,
            stringResource(R.string.extensions_http_diagnostics) to onHttpDiagnostic,
            stringResource(R.string.extensions_verify_in_browser) to onOpenBrowser,
        ),
    )

    when (testState) {
        null -> Unit
        SourceTestState.Loading -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
        is SourceTestState.Titles -> Column {
            Text(
                text = stringResource(R.string.extensions_test_success, testState.titles.size),
                color = MaterialTheme.colorScheme.primary,
            )
            testState.titles.forEach { title ->
                Text(
                    text = stringResource(R.string.extensions_test_title_line, title),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        is SourceTestState.Failure -> Column {
            Text(
                text = testState.missingClass ?: stringResource(R.string.extensions_test_failed),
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
                    text = stringResource(R.string.extensions_cloudflare_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onOpenBrowser) { Text(stringResource(R.string.extensions_verify_in_browser)) }
            }
            TextButton(
                onClick = { clipboard.setText(AnnotatedString(testState.text)) },
            ) { Text(stringResource(R.string.extensions_copy_stacktrace)) }
        }
    }

    diagnostic?.let {
        val yes = stringResource(R.string.extensions_yes)
        val no = stringResource(R.string.extensions_no)
        val present = stringResource(R.string.extensions_yes_present)
        val absent = stringResource(R.string.extensions_no_present)
        val text = buildString {
            appendLine(stringResource(R.string.extensions_diag_url, it.url))
            appendLine(stringResource(R.string.extensions_diag_code, it.code ?: "-"))
            appendLine(stringResource(R.string.extensions_diag_server, it.server ?: "-"))
            appendLine(stringResource(R.string.extensions_diag_cf_mitigated, it.cfMitigated ?: "-"))
            appendLine(stringResource(R.string.extensions_diag_ua_match, if (it.userAgentsMatch) yes else no))
            appendLine(stringResource(R.string.extensions_diag_okhttp_ua, it.okhttpUserAgent))
            appendLine(stringResource(R.string.extensions_diag_webview_ua, it.webViewUserAgent))
            appendLine(stringResource(R.string.extensions_diag_cf_clearance, if (it.clearancePresent) present else absent))
            if (it.error != null) {
                appendLine(stringResource(R.string.extensions_diag_error, it.error))
            } else {
                append(stringResource(R.string.extensions_diag_body, it.bodyHead.orEmpty()))
            }
        }
        SelectionContainer {
            Text(
                text = text,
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
                    Text(stringResource(R.string.extensions_network_log), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.extensions_cookies_and_bodies_are_not_saved_the_last_15_req),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }

            if (enabled) {
                if (entries.isEmpty()) {
                    Text(stringResource(R.string.extensions_no_requests_yet), style = MaterialTheme.typography.bodySmall)
                } else {
                    entries.forEach { entry ->
                        Column {
                            Text(
                                text = "${entry.code} ${entry.url}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = stringResource(
                                    R.string.extensions_network_log_line,
                                    entry.server ?: "-",
                                    entry.cfMitigated ?: "-",
                                    entry.durationMs,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(onClick = onClear) { Text(stringResource(R.string.extensions_clear)) }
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
