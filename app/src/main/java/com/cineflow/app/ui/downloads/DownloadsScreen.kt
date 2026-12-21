package com.cineflow.app.ui.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.R
import com.cineflow.app.ui.components.catalogue.CatalogueEmptyState
import com.cineflow.app.ui.components.catalogue.CatalogueErrorState
import com.cineflow.app.ui.components.catalogue.CatalogueLoadingState
import com.cineflow.app.ui.components.catalogue.CatalogueScreenHeader
import com.cineflow.app.ui.image.CineFlowTmdbImage
import com.cineflow.app.ui.image.TmdbImageType
import com.cineflow.app.ui.presentation.DeletionFailure
import com.cineflow.app.ui.presentation.DeletionPresentation
import com.cineflow.app.ui.presentation.DownloadsEntry
import com.cineflow.app.ui.presentation.DownloadsSort
import com.cineflow.app.ui.presentation.DownloadsUiState
import com.cineflow.app.ui.presentation.RecoveryPresentation
import com.cineflow.app.ui.presentation.DownloadsViewModel
import com.cineflow.app.ui.presentation.formatDownloadSize
import java.io.File

private val SelectedIdsSaver: Saver<Set<String>, ArrayList<String>> = Saver(
    save = { ArrayList(it) },
    restore = { it.toSet() },
)

@Composable
fun DownloadsScreen(
    onOpen: (String) -> Unit,
    onBrowseMovies: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel = downloadsViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOffline = rememberIsOffline()
    DownloadsContent(
        uiState = uiState,
        isOffline = isOffline,
        onRetry = viewModel::load,
        onRecover = viewModel::recover,
        onDismissRecoveryBanner = viewModel::dismissRecoveryBanner,
        onDismissRecoverySummary = viewModel::dismissRecoverySummary,
        onOpen = onOpen,
        onDelete = viewModel::delete,
        onDeleteSelected = viewModel::deleteSelected,
        onClearDeletion = viewModel::clearDeletion,
        onSetSort = viewModel::setSort,
        onBrowseMovies = onBrowseMovies,
        modifier = modifier,
    )
}

@Composable
private fun rememberIsOffline(): Boolean {
    val context = LocalContext.current.applicationContext
    val connectivityManager = remember(context) {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }
    var offline by remember(connectivityManager) { mutableStateOf(!connectivityManager.isOnline()) }
    DisposableEffect(connectivityManager) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                offline = !connectivityManager.isOnline()
            }

            override fun onLost(network: Network) {
                offline = true
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                offline = !connectivityManager.isOnline()
            }
        }
        connectivityManager.registerDefaultNetworkCallback(callback)
        offline = !connectivityManager.isOnline()
        onDispose { connectivityManager.unregisterNetworkCallback(callback) }
    }
    return offline
}

private fun ConnectivityManager.isOnline(): Boolean {
    val network = activeNetwork ?: return false
    val caps = getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

@Composable
private fun downloadsViewModel(): DownloadsViewModel {
    val application = LocalContext.current.applicationContext as CineFlowApplication
    val directory = remember(application) { File(application.filesDir, "downloads") }
    val prefs = remember(application) {
        application.getSharedPreferences("com.cineflow.app.downloads.ui", Context.MODE_PRIVATE)
    }
    val factory = remember(application, directory, prefs) {
        val dismissed = prefs.getBoolean("recovery_banner_dismissed", false)
        DownloadsViewModel.factory(
            repository = application.downloadRepository,
            directory = directory,
            activeDownloads = application.downloadLaunchCoordinator,
            playbackRegistration = application.localPlaybackRegistration,
            initialRecoveryBannerDismissed = dismissed,
            persistRecoveryBannerDismissed = { value ->
                prefs.edit().putBoolean("recovery_banner_dismissed", value).apply()
            },
        )
    }
    return viewModel(factory = factory)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsContent(
    uiState: DownloadsUiState,
    isOffline: Boolean = false,
    onRetry: () -> Unit,
    onRecover: () -> Unit,
    onDismissRecoveryBanner: () -> Unit = {},
    onDismissRecoverySummary: () -> Unit = {},
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDeleteSelected: (Set<String>) -> Unit = {},
    onClearDeletion: () -> Unit,
    onSetSort: (DownloadsSort) -> Unit = {},
    onBrowseMovies: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectionModeActive by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable(stateSaver = SelectedIdsSaver) { mutableStateOf(emptySet()) }
    var pendingDeleteIds by remember { mutableStateOf(setOf<String>()) }
    val busy = uiState.deletion is DeletionPresentation.Running
    val selectionMode = selectionModeActive || selectedIds.isNotEmpty()

    BackHandler(enabled = selectionMode) {
        selectedIds = emptySet()
        selectionModeActive = false
    }

    val validIds = remember(uiState.entries) { uiState.entries.map { it.id }.toSet() }
    LaunchedEffect(validIds) {
        selectedIds = selectedIds.intersect(validIds)
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            if (selectionMode) {
                SelectionHeader(
                    selectedCount = selectedIds.size,
                    onClose = {
                        selectedIds = emptySet()
                        selectionModeActive = false
                    },
                    onSelectAll = { selectedIds = uiState.entries.map { it.id }.toSet() },
                    onDelete = { pendingDeleteIds = selectedIds },
                    deleteEnabled = !busy && selectedIds.isNotEmpty(),
                )
            } else {
                val totalBytes = uiState.entries.mapNotNull { it.sizeBytes }.sum()
                val subtitle = if (uiState.entries.isNotEmpty()) {
                    pluralStringResource(
                        R.plurals.downloads_items_used,
                        uiState.entries.size,
                        uiState.entries.size,
                        formatDownloadSize(totalBytes),
                    )
                } else {
                    stringResource(R.string.downloads_subtitle)
                }
                DownloadsHeader(
                    subtitle = subtitle,
                    sort = uiState.sort,
                    showActions = !uiState.isLoading && uiState.entries.isNotEmpty(),
                    onSetSort = onSetSort,
                    onRecover = onRecover,
                    onEdit = { selectionModeActive = true },
                )
            }
        }

        if (isOffline) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(R.string.downloads_offline_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val showRecovery = when (uiState.recovery) {
            RecoveryPresentation.Idle -> !uiState.recoveryBannerDismissed
            RecoveryPresentation.Running,
            is RecoveryPresentation.Failed -> true
            is RecoveryPresentation.Completed,
            RecoveryPresentation.AlreadyCompleted -> !uiState.recoverySummaryDismissed
        }
        if (showRecovery) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                RecoverySection(
                    state = uiState.recovery,
                    dismissed = uiState.recoveryBannerDismissed,
                    onRecover = onRecover,
                    onDismissBanner = onDismissRecoveryBanner,
                    onDismissSummary = onDismissRecoverySummary,
                )
            }
        }

        if (uiState.deletion !is DeletionPresentation.Idle) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                DeletionFeedback(state = uiState.deletion, onDismiss = onClearDeletion)
            }
        }

        when {
            uiState.isLoading -> item(span = { GridItemSpan(maxLineSpan) }) {
                CatalogueLoadingState()
            }

            uiState.error != null && uiState.entries.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                CatalogueErrorState(
                    title = stringResource(R.string.downloads_error_title),
                    message = stringResource(R.string.downloads_error_message),
                    onRetry = onRetry,
                )
            }

            uiState.isEmpty -> item(span = { GridItemSpan(maxLineSpan) }) {
                CatalogueEmptyState(
                    title = stringResource(R.string.downloads_empty_title),
                    message = stringResource(R.string.downloads_empty_message),
                    actionLabel = stringResource(R.string.downloads_browse),
                    onAction = onBrowseMovies,
                )
            }

            else -> items(items = uiState.entries, key = { it.id }) { entry ->
                DownloadCard(
                    entry = entry,
                    selectionMode = selectionMode,
                    selected = entry.id in selectedIds,
                    onOpen = {
                        if (selectionMode) {
                            selectedIds = if (entry.id in selectedIds) selectedIds - entry.id else selectedIds + entry.id
                        } else if (entry.available) {
                            onOpen(entry.id)
                        }
                    },
                    onLongPress = {
                        selectionModeActive = true
                        selectedIds = if (entry.id in selectedIds) selectedIds else selectedIds + entry.id
                    },
                    onDelete = { pendingDeleteIds = setOf(entry.id) },
                    deleteEnabled = !busy,
                )
            }
        }
    }

    val pendingEntries = uiState.entries.filter { it.id in pendingDeleteIds }
    if (pendingEntries.isNotEmpty()) {
        val single = pendingEntries.singleOrNull()
        val totalFreed = pendingEntries.mapNotNull { it.sizeBytes }.sum()
        val hasKnownSize = pendingEntries.any { it.sizeBytes != null }
        AlertDialog(
            onDismissRequest = { pendingDeleteIds = emptySet() },
            title = { Text(stringResource(R.string.downloads_delete_confirm_title)) },
            text = {
                Text(
                    if (single != null) {
                        if (single.sizeBytes != null) {
                            stringResource(R.string.downloads_delete_confirm_single, single.sizeLabel ?: formatDownloadSize(0))
                        } else {
                            stringResource(R.string.downloads_delete_confirm_message, single.title)
                        }
                    } else if (hasKnownSize) {
                        stringResource(
                            R.string.downloads_delete_confirm_multi_with_size,
                            pendingEntries.size,
                            formatDownloadSize(totalFreed),
                        )
                    } else {
                        stringResource(R.string.downloads_delete_confirm_multi, pendingEntries.size)
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ids = pendingDeleteIds
                        pendingDeleteIds = emptySet()
                        selectedIds = selectedIds - ids
                        selectionModeActive = false
                        if (ids.size == 1) onDelete(ids.first()) else onDeleteSelected(ids)
                    },
                    enabled = !busy,
                ) { Text(stringResource(R.string.downloads_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteIds = emptySet() }) {
                    Text(stringResource(R.string.downloads_delete_cancel))
                }
            },
        )
    }
}

@Composable
private fun DownloadsHeader(
    subtitle: String,
    sort: DownloadsSort,
    showActions: Boolean,
    onSetSort: (DownloadsSort) -> Unit,
    onRecover: () -> Unit,
    onEdit: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                CatalogueScreenHeader(title = stringResource(R.string.downloads_title), subtitle = subtitle)
            }
            if (showActions) {
                TextButton(onClick = onEdit) {
                    Text(stringResource(R.string.downloads_edit))
                }
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.downloads_more_options))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.downloads_recover_action)) },
                            onClick = {
                                menuOpen = false
                                onRecover()
                            },
                        )
                    }
                }
            }
        }
        if (showActions) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = sort == DownloadsSort.RECENT,
                    onClick = { onSetSort(DownloadsSort.RECENT) },
                    label = { Text(stringResource(R.string.downloads_sort_recent)) },
                )
                FilterChip(
                    selected = sort == DownloadsSort.SIZE,
                    onClick = { onSetSort(DownloadsSort.SIZE) },
                    label = { Text(stringResource(R.string.downloads_sort_size)) },
                )
                FilterChip(
                    selected = sort == DownloadsSort.NAME,
                    onClick = { onSetSort(DownloadsSort.NAME) },
                    label = { Text(stringResource(R.string.downloads_sort_name)) },
                )
            }
        }
    }
}

@Composable
private fun SelectionHeader(
    selectedCount: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onDelete: () -> Unit,
    deleteEnabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.downloads_close_selection))
        }
        Text(
            text = pluralStringResource(R.plurals.downloads_selected_count, selectedCount, selectedCount),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSelectAll) { Text(stringResource(R.string.downloads_select_all)) }
        IconButton(onClick = onDelete, enabled = deleteEnabled) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = stringResource(R.string.downloads_delete),
                tint = if (deleteEnabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecoverySection(
    state: RecoveryPresentation,
    dismissed: Boolean,
    onRecover: () -> Unit,
    onDismissBanner: () -> Unit,
    onDismissSummary: () -> Unit,
) {
    when (state) {
        RecoveryPresentation.Idle -> {
            if (dismissed) return
            Surface(
                tonalElevation = 1.dp,
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.downloads_recovery_banner),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRecover) { Text(stringResource(R.string.downloads_recover_short)) }
                    IconButton(onClick = onDismissBanner, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.downloads_recovery_dismiss))
                    }
                }
            }
        }

        RecoveryPresentation.Running -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
        }

        is RecoveryPresentation.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onRecover) {
                    Text(stringResource(R.string.downloads_recover_action))
                }
            }
        }

        is RecoveryPresentation.Completed -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        R.string.downloads_recovery_summary,
                        state.discovered,
                        state.imported,
                        state.skipped,
                        state.alreadyPresent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismissSummary) { Text(stringResource(R.string.downloads_delete_dismiss)) }
            }
        }

        RecoveryPresentation.AlreadyCompleted -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.downloads_recovery_already),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismissSummary) { Text(stringResource(R.string.downloads_delete_dismiss)) }
            }
        }
    }
}

@Composable
private fun DeletionFeedback(state: DeletionPresentation, onDismiss: () -> Unit) {
    when (state) {
        DeletionPresentation.Idle -> Unit
        is DeletionPresentation.Running -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                Text(stringResource(R.string.downloads_delete_running))
            }
        }

        is DeletionPresentation.Success -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.downloads_delete_success), modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.downloads_delete_dismiss)) }
            }
        }

        is DeletionPresentation.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = deletionFailureMessage(state.failure),
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.downloads_delete_dismiss)) }
            }
        }

        is DeletionPresentation.Summary -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (state.failed == 0) {
                        pluralStringResource(
                            R.plurals.downloads_delete_bulk_success,
                            state.deleted,
                            state.deleted,
                        )
                    } else {
                        stringResource(R.string.downloads_delete_summary, state.deleted, state.failed)
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.downloads_delete_dismiss)) }
            }
        }
    }
}

@Composable
private fun deletionFailureMessage(failure: DeletionFailure): String = stringResource(
    when (failure) {
        DeletionFailure.UNKNOWN_ID -> R.string.downloads_delete_failed_unknown_id
        DeletionFailure.ACTIVE_DOWNLOAD -> R.string.downloads_delete_failed_active_download
        DeletionFailure.ACTIVE_PLAYBACK -> R.string.downloads_delete_failed_active_playback
        DeletionFailure.UNSAFE_TARGET -> R.string.downloads_delete_failed_unsafe_target
        DeletionFailure.FILE_DELETION -> R.string.downloads_delete_failed_file
        DeletionFailure.REPOSITORY -> R.string.downloads_delete_failed_repository
        DeletionFailure.UNEXPECTED -> R.string.downloads_delete_failed_unexpected
    },
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadCard(
    entry: DownloadsEntry,
    selectionMode: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onDelete: () -> Unit,
    deleteEnabled: Boolean,
) {
    Column(
        modifier = Modifier
            .testTag("download-card-${entry.id}")
            .semantics { this.selected = selected }
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onLongPress,
                onClickLabel = if (selectionMode) stringResource(R.string.downloads_toggle_selection) else stringResource(R.string.downloads_open),
                onLongClickLabel = stringResource(R.string.downloads_select),
            ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val posterShape = MaterialTheme.shapes.medium
        val border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(posterShape)
                .then(if (border != null) Modifier.border(border, posterShape) else Modifier),
        ) {
            CineFlowTmdbImage(
                imagePath = entry.posterPath,
                type = TmdbImageType.Poster,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )

            if (selected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                )
            }

            if (entry.available && !selectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(48.dp)
                        .background(
                            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            if (selectionMode) {
                Icon(
                    imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = if (selected) stringResource(R.string.downloads_selected) else stringResource(R.string.downloads_not_selected),
                    tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(24.dp),
                )
            }

            if (!selectionMode) {
                IconButton(
                    onClick = onDelete,
                    enabled = deleteEnabled,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(48.dp)
                        .background(
                            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f),
                            shape = CircleShape,
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.downloads_delete),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                entry.designation.takeIf { it.isNotBlank() },
                entry.sizeLabel?.takeIf { it.isNotBlank() },
            ).joinToString(" \u00b7 ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!entry.available) {
                Text(
                    text = stringResource(R.string.downloads_missing_file),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
