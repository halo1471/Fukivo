package com.fukivo.app.ui.translation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.domain.translation.EngineProfileSummary
import com.fukivo.app.ui.components.ModernIconBadge
import com.fukivo.app.ui.components.ModernStatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationEnginesScreen(
    onBack: () -> Unit,
    onOpenEditor: (String?) -> Unit,
    viewModel: TranslationEnginesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<EngineProfileSummary?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Çeviri Motorları") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onOpenEditor(null) }) {
                Icon(Icons.Filled.Add, contentDescription = "Motor ekle")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.message?.let { message ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearMessage) { Text("Tamam") }
                }
            }

            if (state.profiles.isEmpty()) {
                Text(
                    text = "Henüz motor eklenmedi. Sağ alttaki + ile ilk çeviri motorunu ekleyin.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.profiles.forEach { profile ->
                val active = state.settings.activeProfileId == profile.id ||
                    (state.settings.activeProfileId.isNullOrBlank() && profile.id == state.profiles.firstOrNull()?.id)
                ProfileRow(
                    profile = profile,
                    active = active,
                    onActivate = { viewModel.activate(profile.id) },
                    onToggleEnabled = { viewModel.setEnabled(profile.id, it) },
                    onEdit = { onOpenEditor(profile.id) },
                    onDelete = { pendingDelete = profile },
                )
            }

            TranslationPreferencesSection(
                settings = state.settings,
                onUpdate = { updated -> viewModel.updateSettings { updated } },
                visionSupported = state.activeProfile?.supportsVision,
                activeEngineType = state.activeProfile?.type,
            )

            if (state.profiles.any { it.type.name == "MLKIT_OFFLINE" }) {
                Text(
                    text = "ML Kit dil paketleri: ${state.mlKitDownloaded.ifEmpty { emptySet() }.size} indirilmiş.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    pendingDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Profili sil") },
            text = { Text("'${profile.name}' profili silinecek. API anahtarı da güvenli depodan kaldırılır.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.delete(profile.id)
                    pendingDelete = null
                }) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("İptal") }
            },
        )
    }
}

@Composable
private fun ProfileRow(
    profile: EngineProfileSummary,
    active: Boolean,
    onActivate: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = active, role = Role.RadioButton, onClick = onActivate)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModernIconBadge(
                    icon = Icons.Rounded.Send,
                    containerColor = if (active) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (active) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (active) {
                            Spacer(modifier = Modifier.width(8.dp))
                            ModernStatusPill(
                                text = "Aktif",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Text(
                        text = profile.type.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val detail = listOf(profile.model, profile.baseUrl)
                        .filter { it.isNotBlank() }
                        .joinToString(" | ")
                    if (detail.isNotBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (profile.hasApiKey) {
                        Text(
                            text = "API anahtarı kayıtlı",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(checked = profile.enabled, onCheckedChange = onToggleEnabled)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onEdit) { Text("Düzenle") }
                TextButton(onClick = onDelete) { Text("Sil") }
            }
        }
    }
}
