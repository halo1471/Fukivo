package com.example.panelceviri.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.panelceviri.R
import com.example.panelceviri.domain.library.LibraryTree
import com.example.panelceviri.domain.model.Folder

/**
 * Hem kütüphanedeki taşıma akışında hem de yakalama ekranındaki hedef klasör
 * seçiminde kullanılan ortak klasör seçici.
 */
@Composable
fun FolderPickerDialog(
    allFolders: List<Folder>,
    excludedIds: Set<Long>,
    initialTargetId: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Long?) -> Unit,
    title: String = stringResource(R.string.library_move_title),
    targetLabel: String = stringResource(R.string.library_move_target),
    confirmLabel: String = stringResource(R.string.library_move),
    onCreateFolder: ((name: String, onCreated: (Long?) -> Unit) -> Unit)? = null,
    newFolderDefaultName: String = "",
) {
    val options = remember(allFolders, excludedIds) {
        LibraryTree.flatten(allFolders).filterNot { (folder, _) -> folder.id in excludedIds }
    }
    val validInitialTarget = initialTargetId?.takeIf { id ->
        id !in excludedIds && options.any { (folder, _) -> folder.id == id }
    }
    var targetId by remember(excludedIds, initialTargetId) {
        mutableStateOf(validInitialTarget)
    }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    val createFolder = onCreateFolder

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = targetLabel,
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    item(key = "folder-picker-root") {
                        FolderTargetRow(
                            label = stringResource(R.string.library_root),
                            depth = 0,
                            selected = targetId == null,
                            onClick = { targetId = null },
                        )
                    }
                    items(
                        items = options,
                        key = { (folder, _) -> "folder-picker-${folder.id}" },
                    ) { (folder, depth) ->
                        FolderTargetRow(
                            label = folder.name,
                            depth = depth,
                            selected = targetId == folder.id,
                            onClick = { targetId = folder.id },
                        )
                    }
                }
                if (createFolder != null) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            newFolderName = newFolderDefaultName
                            showNewFolderDialog = true
                        },
                    ) {
                        Text(stringResource(R.string.library_new_folder))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(targetId) }) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )

    if (showNewFolderDialog && createFolder != null) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text(stringResource(R.string.library_new_folder)) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.library_folder_name)) },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        val name = newFolderName.trim()
                        showNewFolderDialog = false
                        createFolder(name) { id ->
                            if (id != null) targetId = id
                        }
                    },
                ) {
                    Text(stringResource(R.string.library_create))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) {
                    Text(stringResource(R.string.library_cancel))
                }
            },
        )
    }
}

@Composable
private fun FolderTargetRow(
    label: String,
    depth: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = (depth * 12).dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
