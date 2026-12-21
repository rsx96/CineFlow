@file:Suppress("UnsafeOptInUsageError")

package com.cineflow.app.ui.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.cineflow.app.R
import com.cineflow.app.data.subtitle.SharedPreferencesSubtitleAppearanceStore
import com.cineflow.app.playback.cast.OnlineCastHandoffCoordinator
import com.cineflow.app.playback.cast.OnlineCastHandoffState
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.player.PlaybackUiState
import com.cineflow.app.playback.player.RoutePlaybackController
import com.cineflow.app.playback.player.RouteScopedExoPlayerSession
import com.cineflow.app.playback.player.VideoQualityState
import com.cineflow.app.playback.source.PlaybackResolutionError
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.VidcorePlaybackSourceResolver
import com.cineflow.app.playback.source.VidcoreSourcePageUrlBuilder
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack
import com.cineflow.app.playback.subtitle.SubtitleAppearance
import com.cineflow.app.playback.subtitle.SubtitleSourceKind
import com.cineflow.app.playback.subtitle.SubtitleSync
import com.cineflow.app.ui.presentation.PresentationFormatting
import com.cineflow.app.ui.theme.CineFlowAccent
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun playbackRequestTitle(request: PlaybackRequest): String = when (request) {
    is PlaybackRequest.Movie -> request.request.movieTitle
    is PlaybackRequest.TvEpisode -> {
        val ep = request.episode
        "${ep.tvShowName} — S${ep.seasonNumber}E${ep.episodeNumber} ${ep.episodeTitle}"
    }
}

internal fun playbackRequestMetadata(request: PlaybackRequest): String = when (request) {
    is PlaybackRequest.Movie -> listOfNotNull(
        PresentationFormatting.displayYear(request.request.releaseDate),
        request.request.runtimeMinutes?.let(PresentationFormatting::runtime),
    ).joinToString(" • ")
    is PlaybackRequest.TvEpisode -> listOfNotNull(
        PresentationFormatting.displayYear(request.episode.episodeAirDate),
        request.episode.episodeRuntimeMinutes?.let(PresentationFormatting::runtime),
    ).joinToString(" • ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerPlaceholderScreen(
    request: PlaybackRequest,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val pageUri = remember(request) { VidcoreSourcePageUrlBuilder.build(request) }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = LocalView.current
    val activity = remember(view) { context.findActivity() }

    // Route-scoped UI/playback state (in-memory only; never exposes resolved URI/headers/URLs).
    var uiState: PlaybackUiState by remember(request) { mutableStateOf(PlaybackUiState.ResolvingSource) }
    var captureRunToken by remember(request) { mutableIntStateOf(0) }
    var masterResolvedHandled by remember(request) { mutableStateOf(false) }
    var autoStarted by remember(request) { mutableStateOf(false) }
    val routeActive = remember(request) { AtomicBoolean(true) }
    var playbackController by remember(request) { mutableStateOf<RoutePlaybackController?>(null) }
    var playerForView by remember(request) { mutableStateOf<Player?>(null) }
    val videoQualityState = videoQualityStateFor(playbackController)
    var isFullscreen by remember(request) { mutableStateOf(false) }
    var discoveredSubtitleTracks by remember(request) { mutableStateOf<List<ConfirmedSubtitleTrack>>(emptyList()) }
    var uploadedSubtitleTrack by remember(request) { mutableStateOf<ConfirmedSubtitleTrack?>(null) }
    val subtitleTracks = remember(discoveredSubtitleTracks, uploadedSubtitleTrack) {
        discoveredSubtitleTracks + listOfNotNull(uploadedSubtitleTrack)
    }
    var selectedSubtitleKey by remember(request) { mutableStateOf<String?>(null) }
    var subtitleOffsetMs by remember(request) { mutableLongStateOf(SubtitleSync.initialOffsetMs()) }
    val appearanceStore = remember(appContext) { SharedPreferencesSubtitleAppearanceStore(appContext) }
    var subtitleAppearance by remember(request) { mutableStateOf(appearanceStore.load()) }
    val subtitlePicker = rememberSubtitlePicker { result ->
        when (result) {
            is SubtitlePickResult.Picked -> {
                uploadedSubtitleTrack = result.track
                selectedSubtitleKey = result.track.dedupeKey
                Toast.makeText(appContext, R.string.subtitle_upload_added, Toast.LENGTH_SHORT).show()
            }
            is SubtitlePickResult.Failed ->
                Toast.makeText(appContext, result.messageRes, Toast.LENGTH_SHORT).show()
            SubtitlePickResult.Cancelled -> Unit
        }
    }

    // Online-only cast handoff (D6.5). Uses existing resolver; never logs/persists URL or headers.
    val castCoordinator = remember(request) {
        OnlineCastHandoffCoordinator(resolver = VidcorePlaybackSourceResolver(appContext))
    }
    val castState by castCoordinator.state.collectAsStateWithLifecycle()
    val castScope = rememberCoroutineScope()
    var castResolveJob by remember(request) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var hasCastSource by remember(request) { mutableStateOf(false) }

    var controlsVisible by remember(request) { mutableStateOf(true) }
    var lastInteractionTick by remember(request) { mutableLongStateOf(0L) }

    KeepScreenOnWhilePlaying(uiState is PlaybackUiState.Playing)
    var previousOrientation by remember(request) {
        mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
    }
    val fullscreenFlag = remember(request) { AtomicBoolean(false) }

    fun markInteraction() {
        val next = PlayerControlVisibilityPolicy.markInteraction(lastInteractionTick)
        controlsVisible = next.controlsVisible
        lastInteractionTick = next.interactionTick
    }

    // A tap on the video surface toggles controls through the shared policy. Hiding is only valid
    // where auto-hide applies (actively playing); paused/buffering/error states keep controls visible.
    fun toggleControlsFromSurface() {
        val next = PlayerControlVisibilityPolicy.toggleFromSurface(
            controlsVisible, lastInteractionTick, uiState,
        )
        controlsVisible = next.controlsVisible
        lastInteractionTick = next.interactionTick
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

    fun ensureController(): RoutePlaybackController {
        val existing = playbackController
        if (existing != null) return existing
        val created = RoutePlaybackController(
            appContext = appContext,
            playerSession = RouteScopedExoPlayerSession(appContext),
            onStateChanged = { state ->
                if (routeActive.get()) {
                    uiState = state
                    playbackController?.currentPlayer()?.let { playerForView = it }
                }
            },
        )
        playbackController = created
        // Apply any already-discovered tracks (discovery may continue after master handoff).
        created.updateSubtitleTracks(subtitleTracks)
        created.selectSubtitle(selectedSubtitleKey)
        return created
    }

    fun releasePlayback() {
        playbackController?.release()
        playbackController = null
        playerForView = null
    }

    fun resetSubtitleState() {
        discoveredSubtitleTracks = emptyList()
        uploadedSubtitleTrack = null
        selectedSubtitleKey = null
        subtitleOffsetMs = SubtitleSync.resetOffsetMs()
    }

    // Update the displayed offset only when the controller confirms the native player update.
    fun adjustSubtitleOffset(deltaMs: Long) {
        val controller = playbackController ?: return
        if (controller.adjustSubtitleOffset(deltaMs)) {
            subtitleOffsetMs = controller.currentSubtitleOffsetMs()
        }
    }

    fun resetSubtitleOffset() {
        val controller = playbackController ?: return
        if (controller.resetSubtitleOffset()) {
            subtitleOffsetMs = controller.currentSubtitleOffsetMs()
        }
    }

    fun stopCapture() {
        captureRunToken = 0
    }

    fun startResolution(forceRestart: Boolean = false) {
        if (captureRunToken > 0 && !forceRestart) return
        val uri = pageUri
        if (uri == null) {
            stopCapture()
            hasCastSource = false
            castResolveJob?.cancel()
            castCoordinator.invalidatePrimedSourceForPlaybackChange()
            uiState = PlaybackUiState.ResolutionFailed(safeResolutionErrorText(PlaybackResolutionError.InvalidRequest))
            return
        }
        masterResolvedHandled = false
        hasCastSource = false
        castResolveJob?.cancel()
        castCoordinator.invalidatePrimedSourceForPlaybackChange()
        resetSubtitleState()
        uiState = PlaybackUiState.ResolvingSource
        captureRunToken = if (captureRunToken <= 0) 1 else captureRunToken + 1
    }

    fun exitRoute() {
        exitFullscreen()
        stopCapture()
        releasePlayback()
        onBack()
    }

    // Cancels the current playback attempt only; it deliberately does not exit the player route.
    // Route exit is handled exclusively by exitRoute() (back arrow / system Back).
    fun cancelAll() {
        stopCapture()
        releasePlayback()
        resetSubtitleState()
        hasCastSource = false
        castResolveJob?.cancel()
        castCoordinator.invalidatePrimedSourceForPlaybackChange()
        uiState = PlaybackUiState.Cancelled
    }

    fun retry() {
        releasePlayback()
        // Force a fresh capture/discovery run.
        startResolution(forceRestart = true)
    }

    fun launchCastIfReady() {
        val intent = castCoordinator.consumeLaunchIntent() ?: return
        castCoordinator.markLaunching()
        try {
            context.startActivity(intent)
            castCoordinator.onLaunchSuccess()
        } catch (_: android.content.ActivityNotFoundException) {
            castCoordinator.onLaunchMissingApp()
        } catch (_: Throwable) {
            castCoordinator.onLaunchFailure()
        }
    }

    BackHandler(enabled = true) {
        if (isFullscreen) {
            exitFullscreen()
        } else {
            exitRoute()
        }
    }

    DisposableEffect(activity, view, isFullscreen) {
        if (activity != null) {
            setImmersiveMode(activity, view, isFullscreen)
        }
        onDispose {
            if (activity != null) {
                setImmersiveMode(activity, view, fullscreen = false)
            }
        }
    }

    // Pause (never resume automatically) when the owning activity leaves the foreground.
    // Configuration changes do not recreate the activity (configChanges in the manifest), and
    // the route-scoped session/player is untouched here, so position and play/pause intent are kept.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, playbackController) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                playbackController?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Hide the overlay after inactivity while actually playing; never hide while paused/buffering.
    // Any control interaction bumps the tick and cancels/restarts this timer.
    LaunchedEffect(controlsVisible, uiState, lastInteractionTick) {
        if (!controlsVisible || uiState !is PlaybackUiState.Playing) return@LaunchedEffect
        delay(3_000L)
        controlsVisible = false
    }

    // Any non-playing state (paused, buffering, error, ended) must reveal the controls again —
    // including when they had already auto-hidden during playback. Playing re-arms the 3 s timer.
    LaunchedEffect(uiState) {
        controlsVisible = PlayerControlVisibilityPolicy.revealForState(uiState, controlsVisible)
    }

    // Auto-start resolution once per route entry (uses existing production capture flow).
    LaunchedEffect(request) {
        if (!autoStarted) {
            autoStarted = true
            startResolution()
        }
    }

    // Release on route/session disposal; stale results must not start playback.
    DisposableEffect(request) {
        routeActive.set(true)
        onDispose {
            routeActive.set(false)
            stopCapture()
            // The route may be disposed while fullscreen is active; restore orientation first.
            if (fullscreenFlag.getAndSet(false)) {
                activity?.requestedOrientation = previousOrientation
            }
            castResolveJob?.cancel()
            castCoordinator.reset()
            releasePlayback()
        }
    }

    // Propagate discovered subtitle tracks to playback controller (no discovery triggered by UI).
    // A short quiet period avoids rebuilding the media source for each quickly-arriving entry;
    // the initial set at master handoff is applied synchronously above.
    LaunchedEffect(subtitleTracks, playbackController) {
        val controller = playbackController ?: return@LaunchedEffect
        if (subtitleTracks.isNotEmpty()) delay(350)
        controller.updateSubtitleTracks(subtitleTracks)
        // If selection is no longer present, controller resets to Off; keep UI in sync.
        if (selectedSubtitleKey != null && subtitleTracks.none { it.dedupeKey == selectedSubtitleKey }) {
            selectedSubtitleKey = null
        }
    }

    // Playback consumes the single shared capture result; no route-local WebView is created.
    // Attached, invisible WebView host owned by the player route (capture + continued discovery).
    AttachedVidcoreCaptureHost(
        pageUri = pageUri,
        runToken = captureRunToken,
        onResult = { result ->
            if (!routeActive.get()) return@AttachedVidcoreCaptureHost
            when (result) {
                is PlaybackSourceResolutionResult.Resolved -> {
                    if (masterResolvedHandled) return@AttachedVidcoreCaptureHost
                    masterResolvedHandled = true
                    // Transient in-memory only; enables cast without a second capture session.
                    castCoordinator.primeResolvedSource(result.sourceUri)
                    hasCastSource = true
                    val controller = ensureController()
                    uiState = PlaybackUiState.Preparing
                    controller.startPlayback(result.sourceUri)
                    controller.updateSubtitleTracks(subtitleTracks)
                    controller.selectSubtitle(selectedSubtitleKey)
                    controller.currentPlayer()?.let { playerForView = it }
                }

                is PlaybackSourceResolutionResult.Failed -> {
                    stopCapture()
                    releasePlayback()
                    resetSubtitleState()
                    hasCastSource = false
                    castResolveJob?.cancel()
                    castCoordinator.invalidatePrimedSourceForPlaybackChange()
                    uiState = PlaybackUiState.ResolutionFailed(safeResolutionErrorText(result.error))
                }

                PlaybackSourceResolutionResult.Cancelled -> {
                    stopCapture()
                    releasePlayback()
                    resetSubtitleState()
                    hasCastSource = false
                    castResolveJob?.cancel()
                    castCoordinator.invalidatePrimedSourceForPlaybackChange()
                    uiState = PlaybackUiState.Cancelled
                }
            }
        },
        onSubtitlesUpdated = { tracks ->
            if (!routeActive.get()) return@AttachedVidcoreCaptureHost
            discoveredSubtitleTracks = tracks
        },
    )

    // Keep surface bound if/when controller/player becomes active.
    LaunchedEffect(uiState, playbackController) {
        playbackController?.currentPlayer()?.let { playerForView = it }
    }

    // Poll lightweight progress for the minimal seek UI while active (no sensitive data).
    // Buffered position is read truthfully from Media3's Player.getBufferedPosition(); when the
    // player has no reliable duration/buffer yet it stays 0 and the seek bar draws no buffer segment.
    var positionMs by remember(request) { mutableLongStateOf(0L) }
    var durationMs by remember(request) { mutableLongStateOf(0L) }
    var bufferedMs by remember(request) { mutableLongStateOf(0L) }
    LaunchedEffect(playerForView, uiState) {
        while (routeActive.get()) {
            val p = playerForView
            if (p != null) {
                try {
                    positionMs = p.currentPosition.coerceAtLeast(0L)
                    val d = p.duration
                    durationMs = if (d > 0) d else 0L
                    val buffered = p.bufferedPosition.coerceAtLeast(0L)
                    bufferedMs = if (d > 0) buffered.coerceAtMost(d) else 0L
                } catch (_: Throwable) {
                }
            }
            delay(500)
        }
    }

    val canShowSurface = playerForView != null && (
        uiState is PlaybackUiState.Buffering ||
            uiState is PlaybackUiState.Ready ||
            uiState is PlaybackUiState.Playing ||
            uiState is PlaybackUiState.Paused ||
            uiState is PlaybackUiState.Ended
        )
    val showLoading = uiState is PlaybackUiState.ResolvingSource ||
        uiState is PlaybackUiState.Preparing ||
        uiState is PlaybackUiState.Buffering

    val playerStage: @Composable (Modifier) -> Unit = { stageModifier ->
        PlayerSurface(
            player = playerForView,
            showSurface = canShowSurface,
            showLoading = showLoading,
            title = playbackRequestTitle(request),
            metadata = playbackRequestMetadata(request),
            uiState = uiState,
            positionMs = positionMs,
            durationMs = durationMs,
            bufferedMs = bufferedMs,
            subtitleTracks = subtitleTracks,
            qualityState = videoQualityState,
            onOpenParameters = { markInteraction() },
            selectedSubtitleKey = selectedSubtitleKey,
            subtitleOffsetMs = subtitleOffsetMs,
            subtitleAppearance = subtitleAppearance,
            onSubtitleAppearanceChange = { next ->
                subtitleAppearance = next
                appearanceStore.save(next)
            },
            isFullscreen = isFullscreen,
            controlsVisible = controlsVisible,
            castState = castState,
            castSourceReady = hasCastSource,
            onToggleControls = { toggleControlsFromSurface() },
            onPlayPause = { markInteraction(); togglePlayPause(uiState, playbackController) },
            onSeek = { ms -> markInteraction(); playbackController?.seekTo(ms) },
            onSeekBy = { delta -> markInteraction(); playbackController?.seekBy(delta) },
            onSelectSubtitle = { key ->
                markInteraction()
                selectedSubtitleKey = key
                playbackController?.selectSubtitle(key)
            },
            onUploadSubtitles = {
                markInteraction()
                subtitlePicker.launch(subtitlePickerTypes())
            },
            onOpenQuality = { markInteraction() },
            onSelectQuality = { key ->
                markInteraction()
                playbackController?.selectVideoQuality(key) ?: false
            },
            onEarlier = { markInteraction(); adjustSubtitleOffset(-SubtitleSync.STEP_MS) },
            onLater = { markInteraction(); adjustSubtitleOffset(SubtitleSync.STEP_MS) },
            onResetOffset = { markInteraction(); resetSubtitleOffset() },
            onCast = { markInteraction(); castCoordinator.requestCast() },
            onBack = { markInteraction(); if (isFullscreen) exitFullscreen() else exitRoute() },
            onToggleFullscreen = { markInteraction(); if (isFullscreen) exitFullscreen() else enterFullscreen() },
            onRetry = { markInteraction(); retry() },
            onCancel = { markInteraction(); cancelAll() },
            modifier = stageModifier,
        )
    }

    if (isFullscreen) {
        // Fullscreen: the video surface owns the entire window. No extra black wrapper or rounded
        // frame is added — any visible pillarboxing comes from the source aspect ratio, which
        // PlayerView preserves (RESIZE_MODE_FIT); video proportions are never distorted to fill.
        playerStage(modifier.fillMaxSize())
    } else {
        // The player owns its navigation and playback controls. No redundant app bar, title or
        // second fullscreen button is rendered here; only the container layout differs by orientation.
        if (isLandscape) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout),
            ) {
                playerStage(Modifier.fillMaxSize())
            }
        } else {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout),
            ) {
                // Portrait keeps the video presentation's aspect ratio so the overlay aligns with
                // the actual video rectangle rather than the surrounding black letterbox area.
                // PlayerView still uses RESIZE_MODE_FIT and preserves the source aspect ratio.
                Surface(
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    color = Color.Black,
                ) { playerStage(Modifier.fillMaxSize()) }
            }
        }
    }

    CastHandoffDialogs(
        state = castState,
        onDismissDisclosure = { castCoordinator.dismissDisclosure() },
        onConfirmDisclosure = {
            // D3: single-flight/idempotent. Do not cancel/replace an active resolution.
            if (castResolveJob?.isActive == true) return@CastHandoffDialogs
            val title = playbackRequestTitle(request)
            castResolveJob = castScope.launch {
                castCoordinator.confirmAndResolve(request, title)
            }
        },
        onCancelResolving = {
            castResolveJob?.cancel()
            castCoordinator.cancel()
        },
        onConfirmLaunch = { launchCastIfReady() },
        onDismiss = {
            castResolveJob?.cancel()
            castCoordinator.reset()
        },
    )

}

@Composable
private fun CastHandoffDialogs(
    state: OnlineCastHandoffState,
    onDismissDisclosure: () -> Unit,
    onConfirmDisclosure: () -> Unit,
    onCancelResolving: () -> Unit,
    onConfirmLaunch: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (state) {
        OnlineCastHandoffState.Idle -> Unit

        OnlineCastHandoffState.AwaitingDisclosure -> {
            AlertDialog(
                onDismissRequest = onDismissDisclosure,
                title = { Text(stringResource(R.string.cast_disclosure_title)) },
                text = { Text(stringResource(R.string.cast_disclosure_body)) },
                confirmButton = {
                    TextButton(onClick = onConfirmDisclosure) {
                        Text(stringResource(R.string.cast_disclosure_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDisclosure) {
                        Text(stringResource(R.string.cast_disclosure_cancel))
                    }
                },
            )
        }

        OnlineCastHandoffState.Resolving -> {
            AlertDialog(
                onDismissRequest = onCancelResolving,
                title = { Text(stringResource(R.string.cast_resolving_title)) },
                text = {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.cast_resolving_body))
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = onCancelResolving) {
                        Text(stringResource(R.string.cast_disclosure_cancel))
                    }
                },
            )
        }

        is OnlineCastHandoffState.ReadyToLaunch -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.cast_ready_title)) },
                text = { Text(stringResource(R.string.cast_ready_body)) },
                confirmButton = {
                    TextButton(onClick = onConfirmLaunch) {
                        Text(stringResource(R.string.cast_ready_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cast_disclosure_cancel))
                    }
                },
            )
        }

        OnlineCastHandoffState.Launching -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.cast_resolving_title)) },
                text = {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.cast_resolving_body))
                    }
                },
                confirmButton = {},
            )
        }

        OnlineCastHandoffState.Launched -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.cast_ready_title)) },
                text = { Text(stringResource(R.string.cast_launched_body)) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cast_ok)) }
                },
            )
        }

        OnlineCastHandoffState.WvcNotInstalled -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.cast_not_installed_title)) },
                text = { Text(stringResource(R.string.cast_not_installed_body)) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cast_ok)) }
                },
            )
        }

        OnlineCastHandoffState.Cancelled -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.player_control_cast)) },
                text = { Text(stringResource(R.string.cast_cancelled_body)) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cast_ok)) }
                },
            )
        }

        is OnlineCastHandoffState.Failed -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.cast_failed_title)) },
                text = { Text(state.reason) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cast_ok)) }
                },
            )
        }
    }
}

@Composable
internal fun PlayerSurface(
    player: Player?,
    showSurface: Boolean,
    showLoading: Boolean,
    title: String,
    metadata: String,
    modifier: Modifier = Modifier,
    showQualityControl: Boolean = true,
    showFullscreenControl: Boolean = true,
    uiState: PlaybackUiState,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    subtitleTracks: List<ConfirmedSubtitleTrack>,
    qualityState: VideoQualityState,
    onOpenParameters: () -> Unit = {},
    onOpenQuality: () -> Unit,
    onSelectQuality: (String?) -> Boolean,
    selectedSubtitleKey: String?,
    subtitleOffsetMs: Long,
    subtitleAppearance: SubtitleAppearance = SubtitleAppearance.DEFAULT,
    onSubtitleAppearanceChange: (SubtitleAppearance) -> Unit = {},
    isFullscreen: Boolean,
    controlsVisible: Boolean,
    castState: OnlineCastHandoffState = OnlineCastHandoffState.Idle,
    castSourceReady: Boolean = false,
    onToggleControls: () -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSelectSubtitle: (String?) -> Unit,
    onUploadSubtitles: () -> Unit = {},
    onEarlier: () -> Unit,
    onLater: () -> Unit,
    onResetOffset: () -> Unit,
    onCast: () -> Unit = {},
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    seekEnabled: Boolean = true,
) {
    Box(modifier = modifier.background(Color.Black)) {
        // Drawn behind all controls: when there is no video surface, consume touches across the
        // whole player area so they cannot leak to the TV detail screen underneath. With a surface
        // present, the dedicated tap-to-toggle layer below handles and consumes taps instead.
        if (shouldConsumeSurfaceTouches(showSurface, player != null)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false).consume()
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                    },
            )
        }
        if (showSurface && player != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        this.player = player
                        SubtitleStyling.apply(subtitleView, subtitleAppearance)
                    }
                },
                update = { view ->
                    view.player = player
                    SubtitleStyling.apply(view.subtitleView, subtitleAppearance)
                },
                onRelease = { view -> view.player = null },
            )
            // Tap layer behind the overlay: tapping the video toggles controls. Control clicks are
            // consumed by the controls themselves, so they never reach this layer.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { onToggleControls() } },
            )
        }
        // Gradient scrims over the video only, behind all controls and text.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(96.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(160.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)),
                    ),
                ),
        )
        // Loading indicator (the "circle" from the earlier UI). It is now shown only for genuine
        // loading/buffering states and placed above the transport row so it never overlaps controls.
        if (showLoading) {
            val loadingText = if (uiState is PlaybackUiState.Buffering) {
                stringResource(R.string.player_control_buffering)
            } else {
                stringResource(R.string.player_control_finding_source)
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 76.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                Text(
                    text = loadingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
        }
        // 200 ms control visibility fade. AnimatedVisibility removes the overlay when hidden, so
        // invisible controls cannot intercept taps meant for the video surface.
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(animationSpec = tween(200)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            // The overlay stays available even before a video surface exists so error handling is
            // never lost. Fullscreen is edge-to-edge (safeDrawing); non-fullscreen containers are
            // already inset by the parent Scaffold, so only display-cutout padding is added here.
            PlayerOverlay(
                title = title,
                metadata = metadata,
                showQualityControl = showQualityControl,
                showFullscreenControl = showFullscreenControl,
                uiState = uiState,
                positionMs = positionMs,
                durationMs = durationMs,
                bufferedMs = bufferedMs,
                subtitleTracks = subtitleTracks,
                qualityState = qualityState,
                onOpenParameters = onOpenParameters,
                onOpenQuality = onOpenQuality,
                onSelectQuality = onSelectQuality,
                selectedSubtitleKey = selectedSubtitleKey,
                subtitleOffsetMs = subtitleOffsetMs,
                subtitleAppearance = subtitleAppearance,
                onSubtitleAppearanceChange = onSubtitleAppearanceChange,
                isFullscreen = isFullscreen,
                castState = castState,
                castSourceReady = castSourceReady,
                onPlayPause = onPlayPause,
                onSeek = onSeek,
                onSeekBy = onSeekBy,
                onSelectSubtitle = onSelectSubtitle,
                onUploadSubtitles = onUploadSubtitles,
                onEarlier = onEarlier,
                onLater = onLater,
                onResetOffset = onResetOffset,
                onCast = onCast,
                onBack = onBack,
                onToggleFullscreen = onToggleFullscreen,
                onRetry = onRetry,
                onCancel = onCancel,
                seekEnabled = seekEnabled,
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        if (isFullscreen) WindowInsets.safeDrawing else WindowInsets.displayCutout,
                    ),
            )
        }
    }
}

@Composable
internal fun PlayerOverlay(
    title: String,
    metadata: String,
    modifier: Modifier = Modifier,
    showQualityControl: Boolean = true,
    showFullscreenControl: Boolean = true,
    uiState: PlaybackUiState,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    subtitleTracks: List<ConfirmedSubtitleTrack>,
    qualityState: VideoQualityState,
    onOpenParameters: () -> Unit = {},
    onOpenQuality: () -> Unit,
    onSelectQuality: (String?) -> Boolean,
    selectedSubtitleKey: String?,
    subtitleOffsetMs: Long,
    subtitleAppearance: SubtitleAppearance = SubtitleAppearance.DEFAULT,
    onSubtitleAppearanceChange: (SubtitleAppearance) -> Unit = {},
    isFullscreen: Boolean,
    castState: OnlineCastHandoffState = OnlineCastHandoffState.Idle,
    castSourceReady: Boolean = false,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSelectSubtitle: (String?) -> Unit,
    onUploadSubtitles: () -> Unit = {},
    onEarlier: () -> Unit,
    onLater: () -> Unit,
    onResetOffset: () -> Unit,
    onCast: () -> Unit = {},
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    seekEnabled: Boolean = true,
) {
    var parametersMenuExpanded by remember { mutableStateOf(false) }
    var subtitleMenuExpanded by remember { mutableStateOf(false) }
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    var customizeSubtitlesVisible by remember { mutableStateOf(false) }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activeQualityLabel = qualityState.options
        .firstOrNull { it.key == qualityState.selectedKey }?.label ?: "Auto"
    val activeSubtitleLabel = subtitleTracks
        .firstOrNull { it.dedupeKey == selectedSubtitleKey }
        ?.displayLabel
        ?: "Off"
    val showParametersControl = subtitleTracks.isNotEmpty() || showQualityControl

    // Parameters, Subtitle and Quality are focusable popups. Close them on Back before the
    // screen-level BackHandler can exit fullscreen or leave the playback route.
    BackHandler(enabled = parametersMenuExpanded || subtitleMenuExpanded || qualityMenuExpanded) {
        parametersMenuExpanded = false
        subtitleMenuExpanded = false
        qualityMenuExpanded = false
    }

    @Composable
    fun CastAction() {
        IconButton(
            onClick = onCast,
            enabled = castSourceReady &&
                castState !is OnlineCastHandoffState.Resolving &&
                castState !is OnlineCastHandoffState.Launching,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Cast,
                contentDescription = stringResource(R.string.player_control_cast),
                tint = Color.White.copy(alpha = if (castSourceReady) 1f else 0.38f),
            )
        }
    }

    @Composable
    fun FullscreenAction() {
        IconButton(
            onClick = onToggleFullscreen,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                contentDescription = if (isFullscreen) {
                    stringResource(R.string.player_control_exit_fullscreen)
                } else {
                    stringResource(R.string.player_control_enter_fullscreen)
                },
                tint = Color.White,
            )
        }
    }

    @Composable
    fun QualityMenu() {
        DropdownMenu(
            expanded = qualityMenuExpanded,
            onDismissRequest = { qualityMenuExpanded = false },
            modifier = Modifier.widthIn(min = 220.dp, max = 320.dp),
        ) {
            DropdownMenuItem(
                text = { Text("Auto") },
                leadingIcon = {
                    if (qualityState.selectedKey == null) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                    }
                },
                onClick = {
                    if (onSelectQuality(null)) qualityMenuExpanded = false
                },
            )
            qualityState.options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(option.label)
                            option.detail?.let { detail ->
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        if (qualityState.selectedKey == option.key) {
                            Icon(Icons.Filled.Check, contentDescription = null)
                        }
                    },
                    onClick = {
                        if (onSelectQuality(option.key)) qualityMenuExpanded = false
                    },
                )
            }
        }
    }

    @Composable
    fun SubtitleMenu() {
        // Same Material 3 dropdown surface, width and item layout as QualityMenu. Long track
        // lists scroll inside the bounded menu instead of clipping.
        DropdownMenu(
            expanded = subtitleMenuExpanded,
            onDismissRequest = { subtitleMenuExpanded = false },
            modifier = Modifier
                .widthIn(min = 220.dp, max = 320.dp)
                .heightIn(max = 320.dp),
        ) {
            DropdownMenuItem(
                text = { Text("Off") },
                leadingIcon = {
                    if (selectedSubtitleKey == null) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                    }
                },
                onClick = {
                    onSelectSubtitle(null)
                    subtitleMenuExpanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.subtitle_menu_upload)) },
                leadingIcon = { Icon(Icons.Filled.Upload, contentDescription = null) },
                onClick = {
                    onUploadSubtitles()
                    subtitleMenuExpanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.subtitle_menu_customize)) },
                leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                onClick = {
                    customizeSubtitlesVisible = true
                    subtitleMenuExpanded = false
                },
            )
            subtitleTracks.forEach { track ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(track.displayLabel)
                            if (track.sourceKind == SubtitleSourceKind.WYZIE &&
                                !track.languageTag.equals(track.displayLabel, ignoreCase = true)
                            ) {
                                Text(
                                    text = track.languageTag,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        if (selectedSubtitleKey == track.dedupeKey) {
                            Icon(Icons.Filled.Check, contentDescription = null)
                        }
                    },
                    onClick = {
                        onSelectSubtitle(track.dedupeKey)
                        subtitleMenuExpanded = false
                    },
                )
            }
        }
    }

    @Composable
    fun ParametersAction() {
        Box {
            IconButton(
                onClick = {
                    onOpenParameters()
                    parametersMenuExpanded = true
                },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.player_control_parameters),
                    tint = Color.White,
                )
            }
            DropdownMenu(
                expanded = parametersMenuExpanded,
                onDismissRequest = { parametersMenuExpanded = false },
                modifier = Modifier.widthIn(min = 200.dp, max = 280.dp),
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.player_control_subtitles)) },
                    trailingIcon = {
                        Text(
                            text = activeSubtitleLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    enabled = subtitleTracks.isNotEmpty(),
                    onClick = {
                        onOpenParameters()
                        parametersMenuExpanded = false
                        subtitleMenuExpanded = true
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.player_control_quality_label)) },
                    trailingIcon = {
                        Text(
                            text = activeQualityLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    enabled = showQualityControl && qualityState.isAvailable,
                    onClick = {
                        parametersMenuExpanded = false
                        onOpenQuality()
                        qualityMenuExpanded = true
                    },
                )
            }
            SubtitleMenu()
            QualityMenu()
        }
    }

    @Composable
    fun UtilityActionsRow(modifier: Modifier, arrangement: Arrangement.Horizontal) {
        Row(
            modifier = modifier,
            horizontalArrangement = arrangement,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CastAction()
            if (showParametersControl) {
                ParametersAction()
            }
            if (showFullscreenControl) {
                FullscreenAction()
            }
        }
    }

    Box(modifier = modifier) {
        val hasError = uiState is PlaybackUiState.ResolutionFailed ||
            uiState is PlaybackUiState.PlaybackFailed ||
            uiState is PlaybackUiState.Cancelled
        // ---- Zone 1: top bar with back navigation, title and already-known metadata ----
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.player_control_back),
                    tint = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (metadata.isNotBlank()) {
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Utility actions stay grouped and directly accessible in both orientations:
        // [Cast] [Parameters] [Fullscreen]. Portrait keeps them in the top-right so the bottom
        // seek area stays uncluttered; landscape uses the bottom utility row.
        if (!isLandscape) {
            UtilityActionsRow(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                arrangement = Arrangement.spacedBy(4.dp),
            )
        }

        val showTransport = when (uiState) {
            is PlaybackUiState.Ready,
            PlaybackUiState.Buffering,
            PlaybackUiState.Playing,
            PlaybackUiState.Paused,
            PlaybackUiState.Ended,
            -> true
            else -> false
        }

        // ---- Zone 2: centered primary playback controls ----
        if (!hasError && showTransport) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { if (seekEnabled) onSeekBy(-10_000L) },
                    enabled = seekEnabled,
                    modifier = Modifier.sizeIn(minWidth = 56.dp, minHeight = 56.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Replay10,
                        contentDescription = stringResource(R.string.player_control_rewind_10),
                        tint = Color.White.copy(alpha = seekControlIconAlpha(seekEnabled)),
                        modifier = Modifier.size(32.dp),
                    )
                }
                IconButton(
                    onClick = onPlayPause,
                    modifier = Modifier
                        .sizeIn(minWidth = 72.dp, minHeight = 72.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape),
                ) {
                    val icon = when (uiState) {
                        PlaybackUiState.Playing -> Icons.Filled.Pause
                        PlaybackUiState.Ended -> Icons.Filled.Replay
                        else -> Icons.Filled.PlayArrow
                    }
                    val labelRes = when (uiState) {
                        PlaybackUiState.Playing -> R.string.player_control_pause
                        PlaybackUiState.Ended -> R.string.player_control_replay
                        else -> R.string.player_control_play
                    }
                    Icon(icon, contentDescription = stringResource(labelRes), tint = Color.White, modifier = Modifier.size(44.dp))
                }
                IconButton(
                    onClick = { if (seekEnabled) onSeekBy(10_000L) },
                    enabled = seekEnabled,
                    modifier = Modifier.sizeIn(minWidth = 56.dp, minHeight = 56.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Forward10,
                        contentDescription = stringResource(R.string.player_control_forward_10),
                        tint = Color.White.copy(alpha = seekControlIconAlpha(seekEnabled)),
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }

        if (hasError) {
            val technicalMessage = when (uiState) {
                is PlaybackUiState.ResolutionFailed -> uiState.safeMessage
                is PlaybackUiState.PlaybackFailed -> uiState.safeMessage
                PlaybackUiState.Cancelled -> "Playback was cancelled."
            }
            // The overlay already inherits system-bar insets from its parent. Adding safeDrawing
            // again here left almost no height inside the 16:9 portrait surface and pushed the
            // action controls outside the visible area.
            PlayerErrorContent(
                technicalMessage = technicalMessage,
                onRetry = onRetry,
                onCancel = onCancel,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // ---- Bottom area: seek bar, time labels, secondary controls over a bottom scrim ----
        if (!hasError) Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (uiState is PlaybackUiState.ResolvingSource || uiState is PlaybackUiState.Preparing) {
                OutlinedButton(onClick = onCancel) { Text("Cancel", color = Color.White) }
            } else {
                if (isLandscape) {
                    // Zone 4: right-aligned utility actions — Cast, Parameters, Fullscreen.
                    UtilityActionsRow(
                        modifier = Modifier.fillMaxWidth(),
                        arrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    )
                }
                if (durationMs > 0L) {
                    // Zone 3: unified elapsed / total timestamp above its seek bar, left aligned.
                    Text(
                        text = "${formatTimestamp(positionMs.coerceIn(0L, durationMs), durationMs)} / " +
                            formatTimestamp(durationMs, durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PlaybackSeekBar(
                        positionMs = positionMs,
                        durationMs = durationMs,
                        bufferedMs = bufferedMs,
                        onSeek = onSeek,
                        enabled = seekEnabled,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (selectedSubtitleKey != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = onEarlier,
                            enabled = subtitleOffsetMs > SubtitleSync.MIN_OFFSET_MS,
                        ) { Text("Earlier", color = Color.White) }
                        Text(
                            text = SubtitleSync.formatOffsetMs(subtitleOffsetMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                        OutlinedButton(
                            onClick = onLater,
                            enabled = subtitleOffsetMs < SubtitleSync.MAX_OFFSET_MS,
                        ) { Text("Later", color = Color.White) }
                        OutlinedButton(
                            onClick = onResetOffset,
                            enabled = subtitleOffsetMs != 0L,
                        ) { Text("Reset", color = Color.White) }
                    }
                }
            }
        }
        if (customizeSubtitlesVisible) {
            SubtitleCustomizationScreen(
                appearance = subtitleAppearance,
                onAppearanceChange = onSubtitleAppearanceChange,
                onClose = { customizeSubtitlesVisible = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Centered error state with a friendly primary message. The typed technical text (already safe:
 * no URLs, headers, cookies or tokens) is available behind an explicit Details disclosure.
 */
@Composable
private fun PlayerErrorContent(
    technicalMessage: String,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var detailsExpanded by remember(technicalMessage) { mutableStateOf(false) }
    val friendlyMessage = friendlyPlayerErrorMessage(technicalMessage)
    val infoScrollState = rememberScrollState()
    var messageHeightPx by remember { mutableIntStateOf(0) }
    var toggleHeightPx by remember { mutableIntStateOf(0) }
    val gapPx = with(LocalDensity.current) { 8.dp.roundToPx() }

    // The information region is a short, bounded viewport. When Details expands, the technical
    // text is appended below the message and toggle, i.e. outside that viewport until scrolled.
    // Move the region to the measured top of the technical text so the beginning is immediately
    // visible; measured heights keep this correct across font scales and densities. Collapsing
    // restores the original scroll position. The pinned action row is unaffected.
    LaunchedEffect(detailsExpanded, messageHeightPx, toggleHeightPx) {
        if (!detailsExpanded) {
            infoScrollState.scrollTo(0)
        } else if (messageHeightPx > 0 && toggleHeightPx > 0) {
            infoScrollState.scrollTo(messageHeightPx + toggleHeightPx + gapPx * 2)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Message, Details toggle and technical text share only this bounded, scrollable region.
        // The actions below are outside it and stay pinned, so expanding details never pushes
        // them past the clipped 16:9 portrait player surface.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(infoScrollState),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = friendlyMessage,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.onGloballyPositioned { messageHeightPx = it.size.height },
            )
            if (friendlyMessage != technicalMessage) {
                TextButton(
                    onClick = { detailsExpanded = !detailsExpanded },
                    modifier = Modifier.onGloballyPositioned { toggleHeightPx = it.size.height },
                ) {
                    Text(
                        text = if (detailsExpanded) "Hide details" else "Details",
                        color = Color.White,
                    )
                }
                if (detailsExpanded) {
                    Text(
                        text = technicalMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Start,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 96.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onRetry) { Text("Retry", color = Color.White) }
            // Label matches the established onCancel contract: cancel this playback attempt.
            // Route exit remains the back arrow / system Back only.
            OutlinedButton(onClick = onCancel) { Text("Cancel", color = Color.White) }
        }
    }
}

/**
 * Thin custom seek bar: played / buffered / remaining are visually distinct, the thumb is small at
 * rest and grows during interaction, and seeking is driven by the exact pointer fraction so it
 * stays accurate. Buffered values come only from Media3's truthful buffered position; no buffer
 * segment is drawn when that information is unavailable.
 */
@Composable
private fun PlaybackSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val seekBarLabel = stringResource(R.string.player_control_seek_bar)
    var dragging by remember { mutableStateOf(false) }
    var previewFraction by remember { mutableFloatStateOf(0f) }
    val playedFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val fraction = if (dragging) previewFraction else playedFraction
    val bufferedFraction = bufferedFractionFor(bufferedMs, durationMs)

    Box(
        modifier = modifier
            .height(48.dp)
            .semantics {
                role = Role.ValuePicker
                contentDescription = seekBarLabel
                stateDescription = seekStateDescription(positionMs, durationMs)
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f,
                    range = 0f..1f,
                    steps = 0,
                )
                if (enabled && durationMs > 0L) {
                    setProgress { progress ->
                        onSeek(seekProgressToPosition(progress, durationMs))
                        true
                    }
                }
            }
            .pointerInput(durationMs, enabled) {
                if (!enabled || durationMs <= 0L) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Consume the down so a seek tap cannot also reach the video-surface tap layer.
                    down.consume()
                    val width = size.width.toFloat()
                    dragging = true
                    previewFraction = (down.position.x / width).coerceIn(0f, 1f)
                    onSeek(seekPositionFromFraction(previewFraction, durationMs))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull()
                        if (change != null) {
                            previewFraction = (change.position.x / width).coerceIn(0f, 1f)
                            onSeek(seekPositionFromFraction(previewFraction, durationMs))
                            change.consume()
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                    dragging = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(24.dp).alpha(if (enabled) 1f else 0.4f)) {
            val w = size.width
            val centerY = size.height / 2f
            val trackWidth = if (dragging) 4.dp.toPx() else 3.dp.toPx()
            // Remaining portion.
            drawLine(
                color = Color.White.copy(alpha = 0.24f),
                start = Offset(0f, centerY),
                end = Offset(w, centerY),
                strokeWidth = trackWidth,
                cap = StrokeCap.Round,
            )
            // Buffered portion (truthful; only drawn when ahead of the played position).
            if (bufferedFraction > fraction) {
                drawLine(
                    color = Color.White.copy(alpha = 0.5f),
                    start = Offset(fraction * w, centerY),
                    end = Offset(bufferedFraction * w, centerY),
                    strokeWidth = trackWidth,
                    cap = StrokeCap.Round,
                )
            }
            // Played portion uses CineFlow's accent red.
            if (fraction > 0f) {
                drawLine(
                    color = CineFlowAccent,
                    start = Offset(0f, centerY),
                    end = Offset(fraction * w, centerY),
                    strokeWidth = trackWidth,
                    cap = StrokeCap.Round,
                )
            }
            // Thumb: small at rest, prominent while the user is seeking.
            drawCircle(
                color = Color.White,
                radius = if (dragging) 10.dp.toPx() else 6.dp.toPx(),
                center = Offset(fraction * w, centerY),
            )
        }
    }
}

@Composable
private fun videoQualityStateFor(controller: RoutePlaybackController?): VideoQualityState {
    val fallback = remember { VideoQualityState() }
    if (controller == null) return fallback
    return controller.videoQualityState.collectAsStateWithLifecycle().value
}

private fun togglePlayPause(uiState: PlaybackUiState, playbackController: RoutePlaybackController?) {
    when (uiState) {
        PlaybackUiState.Playing -> playbackController?.pause()
        PlaybackUiState.Paused, PlaybackUiState.Ready, PlaybackUiState.Ended -> {
            if (uiState == PlaybackUiState.Ended) playbackController?.seekTo(0L)
            playbackController?.play()
        }
        else -> Unit
    }
}

// Pure helpers kept internal so focused JVM tests can verify seek accuracy and time formatting
// without a Compose/Android runtime.
internal fun seekPositionFromFraction(fraction: Float, durationMs: Long): Long = when {
    durationMs <= 0L -> 0L
    else -> (fraction.coerceIn(0f, 1f) * durationMs.toFloat()).toLong().coerceIn(0L, durationMs)
}

/**
 * Converts a TalkBack-reported seek progress (0..1) into a safe position in milliseconds.
 * Invalid or disabled durations yield 0; out-of-range progress is clamped.
 */
internal fun seekProgressToPosition(progress: Float, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    val safeProgress = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    return (safeProgress * durationMs.toFloat()).toLong().coerceIn(0L, durationMs)
}

/** User-friendly seek-bar state description for accessibility services. */
internal fun seekStateDescription(positionMs: Long, durationMs: Long): String =
    "${formatMs(positionMs.coerceAtLeast(0L))} of ${formatMs(durationMs.coerceAtLeast(0L))}"

internal fun bufferedFractionFor(bufferedMs: Long, durationMs: Long): Float = when {
    durationMs <= 0L || bufferedMs <= 0L -> 0f
    else -> (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

/**
 * Opacity for the ±10 s icons. The icons use an explicit white tint, which bypasses IconButton's
 * disabled content alpha; applying this alpha keeps disabled seek controls visibly dimmed while
 * leaving the enabled (streaming/default) appearance exactly as before.
 */
internal fun seekControlIconAlpha(seekEnabled: Boolean): Float = if (seekEnabled) 1f else 0.38f

internal const val TIMEOUT_SAFE_MESSAGE: String = "timed out while observing source."

/** Friendly primary copy for known typed errors; other messages are already user-facing. */
internal fun friendlyPlayerErrorMessage(safeMessage: String): String = when (safeMessage) {
    TIMEOUT_SAFE_MESSAGE -> "Couldn't load this episode. The source took too long to respond."
    "source resolver not available." -> "Playback isn't configured on this device."
    "invalid playback request." -> "This episode couldn't be opened."
    "capture unavailable." -> "The source couldn't be reached right now."
    "HLS candidates observed but a master playlist could not be reliably distinguished." ->
        "The video source couldn't be verified."
    "secure connection failed." -> "A secure connection couldn't be established."
    "source capture failed." -> "The source couldn't be loaded."
    else -> safeMessage
}

private fun safeResolutionErrorText(error: PlaybackResolutionError): String = when (error) {
    PlaybackResolutionError.NotImplemented -> "source resolver not available."
    PlaybackResolutionError.InvalidRequest -> "invalid playback request."
    PlaybackResolutionError.CaptureUnavailable -> "capture unavailable."
    PlaybackResolutionError.Timeout -> TIMEOUT_SAFE_MESSAGE
    PlaybackResolutionError.MasterPlaylistNotDistinguished ->
        "HLS candidates observed but a master playlist could not be reliably distinguished."
    PlaybackResolutionError.SecureConnectionFailed -> "secure connection failed."
    PlaybackResolutionError.SourceCaptureFailed -> "source capture failed."
}

internal fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}

/**
 * Formats one side of the unified timestamp: when the total duration is at least one hour both
 * elapsed and total use `H:MM:SS`; shorter durations consistently use `M:SS`.
 */
internal fun formatTimestamp(ms: Long, durationMs: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (durationMs >= 3_600_000L || h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}
