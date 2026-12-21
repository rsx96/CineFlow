package com.cineflow.app.debug.experiment

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cineflow.app.R
import com.cineflow.app.playback.model.PlaybackRequest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DebugWvcExperimentScreen(
    viewModel: DebugWvcExperimentViewModel,
    localDownloadViewModel: DebugLocalDownloadHandoffViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val loadingItem by viewModel.loadingItem.collectAsStateWithLifecycle()
    val itemLoadError by viewModel.itemLoadError.collectAsStateWithLifecycle()
    val localState by localDownloadViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.debug_wvc_experiment_title)) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Back") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("VidCore URL handoff (existing debug flow)", style = MaterialTheme.typography.titleMedium)
            ItemSelectionCard(
                loadingItem = loadingItem,
                error = itemLoadError,
                onClearError = viewModel::clearItemLoadError,
                onLoadMovie = viewModel::loadMovie,
                onLoadTvEpisode = viewModel::loadTvEpisode,
            )

            StateCard(
                state = state,
                onRequestResolve = viewModel::requestResolveConfirmation,
                onCancelResolve = viewModel::cancelResolveConfirmation,
                onConfirmResolve = viewModel::confirmResolve,
                onLaunch = { request, label -> launchWvc(context, viewModel, request, label) },
                onReset = viewModel::reset,
            )

            HorizontalDivider()
            LocalDownloadHandoffCard(
                state = localState,
                onLoadRecords = localDownloadViewModel::loadCompletedRecords,
                onSelect = localDownloadViewModel::selectRecord,
                onRequestConfirmation = localDownloadViewModel::requestShareConfirmation,
                onCancelConfirmation = localDownloadViewModel::cancelShareConfirmation,
                onConfirmPrepare = localDownloadViewModel::confirmPrepareHandoff,
                onLaunch = { launchLocalDownloadHandoff(context, localDownloadViewModel) },
                onReset = localDownloadViewModel::reset,
                onClearWarning = localDownloadViewModel::clearArmedWarning,
            )
        }
    }
}

@Composable
private fun ItemSelectionCard(
    loadingItem: Boolean,
    error: String?,
    onClearError: () -> Unit,
    onLoadMovie: (Int) -> Unit,
    onLoadTvEpisode: (Int, Int, Int) -> Unit,
) {
    var isMovie by rememberSaveable { mutableStateOf(true) }
    var movieId by rememberSaveable { mutableStateOf("") }
    var tvId by rememberSaveable { mutableStateOf("") }
    var season by rememberSaveable { mutableStateOf("") }
    var episode by rememberSaveable { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.debug_wvc_select_item), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = isMovie,
                    onClick = { isMovie = true; onClearError() },
                    label = { Text(stringResource(R.string.debug_wvc_type_movie)) },
                )
                FilterChip(
                    selected = !isMovie,
                    onClick = { isMovie = false; onClearError() },
                    label = { Text(stringResource(R.string.debug_wvc_type_tv)) },
                )
            }

            if (isMovie) {
                OutlinedTextField(
                    value = movieId,
                    onValueChange = { movieId = it.filter(Char::isDigit); onClearError() },
                    label = { Text(stringResource(R.string.debug_wvc_movie_id)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    value = tvId,
                    onValueChange = { tvId = it.filter(Char::isDigit); onClearError() },
                    label = { Text(stringResource(R.string.debug_wvc_tv_id)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = season,
                    onValueChange = { season = it.filter(Char::isDigit); onClearError() },
                    label = { Text(stringResource(R.string.debug_wvc_season_number)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = episode,
                    onValueChange = { episode = it.filter(Char::isDigit); onClearError() },
                    label = { Text(stringResource(R.string.debug_wvc_episode_number)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (error != null) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Button(
                onClick = {
                    if (isMovie) {
                        onLoadMovie(movieId.toIntOrNull() ?: -1)
                    } else {
                        onLoadTvEpisode(
                            tvId.toIntOrNull() ?: -1,
                            season.toIntOrNull() ?: -1,
                            episode.toIntOrNull() ?: -1,
                        )
                    }
                },
                enabled = !loadingItem,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (loadingItem) {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp))
                } else {
                    Text(stringResource(R.string.debug_wvc_load_item))
                }
            }
        }
    }
}

@Composable
private fun StateCard(
    state: DebugWvcExperimentState,
    onRequestResolve: () -> Unit,
    onCancelResolve: () -> Unit,
    onConfirmResolve: () -> Unit,
    onLaunch: (PlaybackRequest, String) -> Unit,
    onReset: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (state) {
                DebugWvcExperimentState.Idle -> {
                    Text("Load one catalog-backed movie or TV episode to begin.")
                }
                is DebugWvcExperimentState.ItemSelected -> {
                    Text(stringResource(R.string.debug_wvc_item_loaded), style = MaterialTheme.typography.titleMedium)
                    Text(state.label, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onRequestResolve, modifier = Modifier.fillMaxWidth()) {
                        Text("Continue to disclosure")
                    }
                }
                is DebugWvcExperimentState.AwaitingResolveConfirmation -> {
                    DisclosureDialog(
                        onConfirm = onConfirmResolve,
                        onDismiss = onCancelResolve,
                    )
                    Text(state.label, style = MaterialTheme.typography.bodyMedium)
                }
                is DebugWvcExperimentState.Resolving -> {
                    Text(stringResource(R.string.debug_wvc_resolving), style = MaterialTheme.typography.titleMedium)
                    Text(state.label, style = MaterialTheme.typography.bodySmall)
                    CircularProgressIndicator()
                }
                is DebugWvcExperimentState.ReadyToLaunch -> {
                    Text(stringResource(R.string.debug_wvc_ready_title), style = MaterialTheme.typography.titleMedium)
                    Text(state.label, style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.debug_wvc_ready_body), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { onLaunch(state.request, state.label) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.debug_wvc_launch_wvc))
                    }
                }
                is DebugWvcExperimentState.Launched -> {
                    Text(stringResource(R.string.debug_wvc_launched), style = MaterialTheme.typography.bodyMedium)
                }
                is DebugWvcExperimentState.WvcNotInstalled -> {
                    Text(stringResource(R.string.debug_wvc_wvc_missing), color = MaterialTheme.colorScheme.error)
                }
                is DebugWvcExperimentState.LaunchFailed -> {
                    Text(stringResource(R.string.debug_wvc_launch_failed), color = MaterialTheme.colorScheme.error)
                }
                is DebugWvcExperimentState.ResolutionFailed -> {
                    Text(stringResource(R.string.debug_wvc_resolve_failed), color = MaterialTheme.colorScheme.error)
                }
                is DebugWvcExperimentState.ResolutionCancelled -> {
                    Text(stringResource(R.string.debug_wvc_resolve_cancelled))
                }
            }

            if (state !is DebugWvcExperimentState.Idle) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.debug_wvc_reset))
                }
            }
        }
    }
}

@Composable
private fun DisclosureDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.debug_wvc_disclosure_title)) },
        text = { Text(stringResource(R.string.debug_wvc_disclosure_body)) },
        confirmButton = {
            Button(onClick = onConfirm) { Text(stringResource(R.string.debug_wvc_confirm_resolve)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.debug_wvc_cancel)) }
        },
    )
}

private fun launchWvc(
    context: Context,
    viewModel: DebugWvcExperimentViewModel,
    request: PlaybackRequest,
    label: String,
) {
    val intent = viewModel.consumeLaunchIntent() ?: return
    try {
        context.startActivity(intent)
        viewModel.onLaunchSuccess(request, label)
    } catch (_: ActivityNotFoundException) {
        viewModel.onLaunchMissingApp(request, label)
    } catch (_: Throwable) {
        viewModel.onLaunchFailure(request, label)
    }
}

@Composable
private fun LocalDownloadHandoffCard(
    state: DebugLocalDownloadHandoffState,
    onLoadRecords: () -> Unit,
    onSelect: (String) -> Unit,
    onRequestConfirmation: () -> Unit,
    onCancelConfirmation: () -> Unit,
    onConfirmPrepare: () -> Unit,
    onLaunch: () -> Unit,
    onReset: () -> Unit,
    onClearWarning: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.debug_wvc_local_section_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.debug_wvc_local_section_body), style = MaterialTheme.typography.bodySmall)

            when (state) {
                DebugLocalDownloadHandoffState.Idle -> {
                    Button(onClick = onLoadRecords, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.debug_wvc_local_load_records))
                    }
                }
                is DebugLocalDownloadHandoffState.Loading -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.height(20.dp))
                        Text(state.message)
                    }
                }
                is DebugLocalDownloadHandoffState.RecordsLoaded -> {
                    if (state.records.isEmpty()) {
                        Text(stringResource(R.string.debug_wvc_local_no_records))
                    } else {
                        state.records.forEach { record ->
                            RecordRow(record = record, onSelect = { onSelect(record.id) })
                        }
                    }
                    OutlinedButton(onClick = onLoadRecords, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.debug_wvc_local_load_records))
                    }
                }
                is DebugLocalDownloadHandoffState.Selected -> {
                    SelectedRecordSummary(state.selection)
                    Button(onClick = onRequestConfirmation, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.debug_wvc_local_prepare))
                    }
                }
                is DebugLocalDownloadHandoffState.AwaitingShareConfirmation -> {
                    SelectedRecordSummary(state.selection)
                    LocalShareDisclosureDialog(onConfirm = onConfirmPrepare, onDismiss = onCancelConfirmation)
                }
                is DebugLocalDownloadHandoffState.Preparing -> {
                    SelectedRecordSummary(state.selection)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.height(20.dp))
                        Text(stringResource(R.string.debug_wvc_local_preparing))
                    }
                }
                is DebugLocalDownloadHandoffState.ReadyToLaunch -> {
                    SelectedRecordSummary(state.selection)
                    Text(stringResource(R.string.debug_wvc_local_ready_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.debug_wvc_local_ready_body), style = MaterialTheme.typography.bodySmall)
                    ArmedWarning(state.handoffArmed, onClearWarning)
                    Button(onClick = onLaunch, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.debug_wvc_local_launch))
                    }
                }
                is DebugLocalDownloadHandoffState.Launched -> {
                    SelectedRecordSummary(state.selection)
                    Text(stringResource(R.string.debug_wvc_local_launched), style = MaterialTheme.typography.bodyMedium)
                    ArmedWarning(state.handoffArmed, onClearWarning)
                }
                is DebugLocalDownloadHandoffState.WvcNotInstalled -> {
                    SelectedRecordSummary(state.selection)
                    Text(stringResource(R.string.debug_wvc_local_missing_wvc), color = MaterialTheme.colorScheme.error)
                    ArmedWarning(state.handoffArmed, onClearWarning)
                }
                is DebugLocalDownloadHandoffState.LaunchFailed -> {
                    SelectedRecordSummary(state.selection)
                    Text(stringResource(R.string.debug_wvc_local_launch_failed), color = MaterialTheme.colorScheme.error)
                    ArmedWarning(state.handoffArmed, onClearWarning)
                }
                is DebugLocalDownloadHandoffState.Failed -> {
                    state.selection?.let { SelectedRecordSummary(it) }
                    Text(
                        text = stringResource(R.string.debug_wvc_local_failed, state.reason),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (state !is DebugLocalDownloadHandoffState.Idle) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.debug_wvc_local_reset))
                }
            }
        }
    }
}

@Composable
private fun RecordRow(
    record: DebugLocalDownloadSelection,
    onSelect: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(record.title, style = MaterialTheme.typography.bodyMedium)
            Text(
                listOfNotNull(record.format, record.sizeLabel).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onSelect) { Text(stringResource(R.string.debug_wvc_local_select)) }
    }
}

@Composable
private fun SelectedRecordSummary(selection: DebugLocalDownloadSelection) {
    Text(
        text = stringResource(R.string.debug_wvc_local_selected, selection.title),
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text = listOfNotNull(selection.format, selection.sizeLabel, "id=${selection.id}").joinToString(" • "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ArmedWarning(armed: Boolean, onClearWarning: () -> Unit) {
    if (!armed) return
    Text(
        text = stringResource(R.string.debug_wvc_local_armed_warning),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
    TextButton(onClick = onClearWarning) {
        Text(stringResource(R.string.debug_wvc_local_clear_warning))
    }
}

@Composable
private fun LocalShareDisclosureDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.debug_wvc_local_disclosure_title)) },
        text = { Text(stringResource(R.string.debug_wvc_local_disclosure_body)) },
        confirmButton = {
            Button(onClick = onConfirm) { Text(stringResource(R.string.debug_wvc_local_confirm_prepare)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.debug_wvc_cancel)) }
        },
    )
}

private fun launchLocalDownloadHandoff(
    context: Context,
    viewModel: DebugLocalDownloadHandoffViewModel,
) {
    val intent = viewModel.consumeLaunchIntent() ?: return
    try {
        context.startActivity(intent)
        viewModel.onLaunchSuccess()
    } catch (_: ActivityNotFoundException) {
        viewModel.onLaunchMissingApp()
    } catch (_: Throwable) {
        viewModel.onLaunchFailure()
    }
}
