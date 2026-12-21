package com.cineflow.app.ui.player

import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.R
import com.cineflow.app.data.subtitle.SharedPreferencesSubtitleAppearanceStore
import com.cineflow.app.playback.player.LocalPlaybackController
import com.cineflow.app.playback.player.LocalSeekability
import com.cineflow.app.playback.player.PlaybackUiState
import com.cineflow.app.playback.player.VideoQualityState
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack
import com.cineflow.app.playback.subtitle.SubtitleAppearance
import com.cineflow.app.ui.presentation.resolveDownloadFile
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

/**
 * Local download playback screen. It has no WebView, no source capture, no HLS quality catalog,
 * and no subtitle discovery. The Shared [PlayerSurface] provides the same controls as streaming.
 */
@Composable
fun LocalPlayerScreen(
    recordId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val application = LocalContext.current.applicationContext as CineFlowApplication
    val records by application.downloadRepository.items.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id == recordId }
    val directory = remember { File(application.filesDir, "downloads") }
    val file = record?.let { resolveDownloadFile(directory, it.fileName, it.format) }

    BackHandler(enabled = true) { onBack() }

    LaunchedEffect(recordId) { application.downloadRepository.load() }

    if (file == null) {
        MissingLocalDownload(onBack = onBack, modifier = modifier)
        return
    }

    // App-scoped guard so the Downloads screen cannot delete a file while it is open here.
    DisposableEffect(recordId) {
        application.localPlaybackRegistration.register(recordId)
        onDispose { application.localPlaybackRegistration.release(recordId) }
    }

    LocalPlayerContent(
        recordId = recordId,
        file = file,
        title = record.title?.takeIf { it.isNotBlank() } ?: record.id,
        metadata = when (record.mediaType) {
            com.cineflow.app.domain.download.DownloadMediaType.MOVIE -> "Movie"
            com.cineflow.app.domain.download.DownloadMediaType.TV_EPISODE ->
                "S${record.seasonNumber} E${record.episodeNumber}"
        },
        application = application,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
private fun LocalPlayerContent(
    recordId: String,
    file: File,
    title: String,
    metadata: String,
    application: CineFlowApplication,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val routeActive = remember(recordId) { AtomicBoolean(true) }
    var uiState by remember(recordId) { mutableStateOf<PlaybackUiState>(PlaybackUiState.Preparing) }
    val controller = remember(recordId) {
        LocalPlaybackController(application.applicationContext) { state ->
            if (routeActive.get()) uiState = state
        }
    }

    val context = LocalContext.current
    var uploadedSubtitleTrack by remember(recordId) { mutableStateOf<ConfirmedSubtitleTrack?>(null) }
    var selectedSubtitleKey by remember(recordId) { mutableStateOf<String?>(null) }
    val subtitlePicker = rememberSubtitlePicker { result ->
        when (result) {
            is SubtitlePickResult.Picked -> {
                uploadedSubtitleTrack = result.track
                selectedSubtitleKey = result.track.dedupeKey
                controller.updateUploadedSubtitle(result.track, true)
                Toast.makeText(context, R.string.subtitle_upload_added, Toast.LENGTH_SHORT).show()
            }
            is SubtitlePickResult.Failed ->
                Toast.makeText(context, result.messageRes, Toast.LENGTH_SHORT).show()
            SubtitlePickResult.Cancelled -> Unit
        }
    }
    val subtitleTracks = listOfNotNull(uploadedSubtitleTrack)
    val appearanceStore = remember(application) { SharedPreferencesSubtitleAppearanceStore(application.applicationContext) }
    var subtitleAppearance by remember(recordId) { mutableStateOf(appearanceStore.load()) }

    val seekability by controller.seekability.collectAsStateWithLifecycle()
    val seekEnabled = seekability == LocalSeekability.SEEKABLE

    KeepScreenOnWhilePlaying(uiState is PlaybackUiState.Playing)

    // Single shared visibility state for the local route, mirroring the online policy.
    val controlsVisibleState = remember(recordId) { mutableStateOf(true) }
    val lastInteractionTickState = remember(recordId) { mutableLongStateOf(0L) }

    val controlsVisible = controlsVisibleState.value
    val lastInteractionTick = lastInteractionTickState.value

    val view = LocalView.current
    val activity = remember(view) { view.context.findActivity() }
    var isFullscreen by remember(recordId) { mutableStateOf(false) }
    val fullscreenFlag = remember(recordId) { AtomicBoolean(false) }
    var previousOrientation by remember(recordId) { mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) }

    fun markInteraction() {
        val next = PlayerControlVisibilityPolicy.markInteraction(lastInteractionTickState.value)
        controlsVisibleState.value = next.controlsVisible
        lastInteractionTickState.value = next.interactionTick
    }

    fun toggleControlsFromSurface() {
        val next = PlayerControlVisibilityPolicy.toggleFromSurface(
            controlsVisibleState.value, lastInteractionTickState.value, uiState,
        )
        controlsVisibleState.value = next.controlsVisible
        lastInteractionTickState.value = next.interactionTick
    }

    fun enterFullscreen() {
        val target = activity ?: return
        if (!fullscreenFlag.getAndSet(true)) {
            previousOrientation = target.requestedOrientation
        }
        isFullscreen = true
        target.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        markInteraction()
    }

    fun exitFullscreen() {
        isFullscreen = false
        fullscreenFlag.set(false)
        activity?.requestedOrientation = previousOrientation
        markInteraction()
    }

    DisposableEffect(controller) {
        onDispose {
            routeActive.set(false)
            controller.release()
        }
    }

    BackHandler(enabled = true) {
        if (isFullscreen) exitFullscreen() else onBack()
    }

    DisposableEffect(activity, view, isFullscreen) {
        if (activity != null) setImmersiveMode(activity, view, isFullscreen)
        onDispose {
            if (activity != null) setImmersiveMode(activity, view, fullscreen = false)
        }
    }

    DisposableEffect(recordId) {
        onDispose {
            if (fullscreenFlag.getAndSet(false)) {
                activity?.requestedOrientation = previousOrientation
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                controller.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(controller, file) { controller.start(file) }

    var positionMs by remember(recordId) { mutableLongStateOf(0L) }
    var durationMs by remember(recordId) { mutableLongStateOf(0L) }
    var bufferedMs by remember(recordId) { mutableLongStateOf(0L) }
    LaunchedEffect(controller, uiState) {
        while (routeActive.get()) {
            controller.currentPlayer()?.let { exo ->
                try {
                    positionMs = exo.currentPosition.coerceAtLeast(0L)
                    val d = exo.duration
                    durationMs = if (d > 0) d else 0L
                    val buffered = exo.bufferedPosition.coerceAtLeast(0L)
                    bufferedMs = if (d > 0) buffered.coerceAtMost(d) else 0L
                } catch (_: Throwable) {
                }
            }
            delay(500L)
        }
    }

    LaunchedEffect(controlsVisibleState.value, uiState, lastInteractionTickState.value) {
        if (!controlsVisibleState.value || uiState !is PlaybackUiState.Playing) return@LaunchedEffect
        delay(3_000L)
        controlsVisibleState.value = false
    }
    LaunchedEffect(uiState) {
        controlsVisibleState.value = PlayerControlVisibilityPolicy.revealForState(uiState, controlsVisibleState.value)
    }

    val showSurface = uiState is PlaybackUiState.Buffering ||
        uiState is PlaybackUiState.Ready ||
        uiState is PlaybackUiState.Playing ||
        uiState is PlaybackUiState.Paused ||
        uiState is PlaybackUiState.Ended
    val showLoading = uiState is PlaybackUiState.Preparing || uiState is PlaybackUiState.Buffering

    PlayerSurface(
        player = controller.currentPlayer(),
        showSurface = showSurface,
        showLoading = showLoading,
        title = title,
        metadata = metadata,
        showQualityControl = false,
        showFullscreenControl = true,
        uiState = uiState,
        positionMs = positionMs,
        durationMs = durationMs,
        bufferedMs = bufferedMs,
        subtitleTracks = subtitleTracks,
        qualityState = VideoQualityState(),
        onOpenParameters = {},
        onOpenQuality = {},
        onSelectQuality = { false },
        selectedSubtitleKey = selectedSubtitleKey,
        subtitleOffsetMs = 0L,
        subtitleAppearance = subtitleAppearance,
        onSubtitleAppearanceChange = { next ->
            subtitleAppearance = next
            appearanceStore.save(next)
        },
        isFullscreen = isFullscreen,
        controlsVisible = controlsVisible,
        onToggleControls = { toggleControlsFromSurface() },
        onPlayPause = {
            markInteraction()
            if (uiState is PlaybackUiState.Playing) controller.pause() else controller.play()
        },
        onSeek = { ms ->
            markInteraction()
            if (seekEnabled) controller.seekTo(ms)
        },
        onSeekBy = { delta ->
            markInteraction()
            if (seekEnabled) controller.seekBy(delta)
        },
        onSelectSubtitle = { key ->
            markInteraction()
            selectedSubtitleKey = key
            controller.updateUploadedSubtitle(uploadedSubtitleTrack, key != null)
        },
        onUploadSubtitles = {
            markInteraction()
            subtitlePicker.launch(subtitlePickerTypes())
        },
        onEarlier = {},
        onLater = {},
        onResetOffset = {},
        onBack = {
            markInteraction()
            if (isFullscreen) exitFullscreen() else onBack()
        },
        onToggleFullscreen = {
            markInteraction()
            if (isFullscreen) exitFullscreen() else enterFullscreen()
        },
        onRetry = onBack,
        onCancel = onBack,
        seekEnabled = seekEnabled,
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
private fun MissingLocalDownload(onBack: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.downloads_playback_unavailable),
            style = MaterialTheme.typography.titleMedium,
        )
        Button(onClick = onBack) {
            Text(stringResource(R.string.downloads_playback_back))
        }
    }
}
