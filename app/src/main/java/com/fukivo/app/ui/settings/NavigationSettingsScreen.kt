package com.fukivo.app.ui.settings

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.domain.navigation.BottomBarSlot
import com.fukivo.app.domain.navigation.MainTab
import com.fukivo.app.domain.navigation.resolveBottomBarLayout
import com.fukivo.app.domain.navigation.sanitizeNavigationOrder
import com.fukivo.app.ui.navigation.MainTabIcon
import com.fukivo.app.ui.navigation.NavigationSettingsViewModel
import com.fukivo.app.ui.navigation.FukivoDestination

/** Ayarlar > Gezinme: alt çubuk sekmelerinin sırası, görünürlüğü ve canlı önizlemesi. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavigationSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NavigationSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = state.preferences
    val orderedTabs = sanitizeNavigationOrder(prefs.order)
    val layout = resolveBottomBarLayout(prefs)
    val listState = rememberLazyListState()
    var draggingTab by remember { mutableStateOf<MainTab?>(null) }
    var dragTranslation by remember { mutableFloatStateOf(0f) }
    var confirmReset by remember { mutableStateOf(false) }

    fun finishDrag() {
        val tab = draggingTab
        if (tab != null) {
            val visible = listState.layoutInfo.visibleItemsInfo
            val dragged = visible.firstOrNull { it.key == tab }
            if (dragged != null) {
                val center = dragged.offset + dragged.size / 2 + dragTranslation.toInt()
                val target = visible.firstOrNull {
                    center in it.offset until (it.offset + it.size)
                }?.index ?: dragged.index
                if (target != dragged.index) {
                    viewModel.moveTab(tab, target)
                }
            }
        }
        draggingTab = null
        dragTranslation = 0f
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_settings_navigation)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = stringResource(R.string.nav_preview_title), style = MaterialTheme.typography.titleMedium)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        layout.slots.forEach { slot ->
                            when (slot) {
                                is BottomBarSlot.Tab -> {
                                    val destination = FukivoDestination.entries
                                        .first { it.mainTab == slot.tab }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        MainTabIcon(slot.tab)
                                        Text(
                                            text = stringResource(destination.labelRes),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }

                                is BottomBarSlot.More -> {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_more_horiz),
                                            contentDescription = null,
                                        )
                                        Text(
                                            text = stringResource(R.string.nav_more),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = { confirmReset = true }) {
                    Text(stringResource(R.string.nav_reset_default))
                }
                HorizontalDivider()
            }

            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(orderedTabs, key = { _, tab -> tab }) { index, tab ->
                    val destination = FukivoDestination.entries.first { it.mainTab == tab }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationY = if (draggingTab == tab) dragTranslation else 0f
                            }
                            .pointerInput(tab) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingTab = tab
                                        dragTranslation = 0f
                                    },
                                    onDrag = { change, amount ->
                                        dragTranslation += amount.y
                                        change.consume()
                                    },
                                    onDragEnd = { finishDrag() },
                                    onDragCancel = {
                                        draggingTab = null
                                        dragTranslation = 0f
                                    },
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = stringResource(R.string.nav_drag_to_reorder),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        MainTabIcon(tab, modifier = Modifier.padding(start = 8.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                        ) {
                            Text(
                                text = stringResource(destination.labelRes),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (tab == MainTab.SETTINGS) {
                                Text(
                                    text = stringResource(R.string.nav_always_visible),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(
                            onClick = { viewModel.moveTab(tab, index - 1) },
                            enabled = index > 0,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.nav_move_up),
                            )
                        }
                        IconButton(
                            onClick = { viewModel.moveTab(tab, index + 1) },
                            enabled = index < orderedTabs.lastIndex,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.nav_move_down),
                            )
                        }
                        Switch(
                            checked = tab in prefs.visible || tab == MainTab.SETTINGS,
                            enabled = tab != MainTab.SETTINGS,
                            onCheckedChange = { checked -> viewModel.setTabVisible(tab, checked) },
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.nav_reset_dialog_title)) },
            text = { Text(stringResource(R.string.nav_reset_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        viewModel.reset()
                    },
                ) { Text(stringResource(R.string.nav_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.settings_cancel_2)) }
            },
        )
    }
}
