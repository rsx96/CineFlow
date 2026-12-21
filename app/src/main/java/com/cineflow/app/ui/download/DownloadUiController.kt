package com.cineflow.app.ui.download

import com.cineflow.app.domain.download.CoordinatorFailure
import com.cineflow.app.domain.download.DownloadCoordinator
import com.cineflow.app.domain.download.DownloadCoordinatorState
import com.cineflow.app.domain.download.DownloadFailure
import com.cineflow.app.domain.download.DownloadProgress
import com.cineflow.app.domain.download.OutputFormat
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.domain.playlist.PlaylistLoadFailure
import com.cineflow.app.domain.playlist.PlaylistRetrievalError
import com.cineflow.app.playback.model.PlaybackRequest
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Stable identity keys shared by the app-scoped owner and the details UIs. */
internal fun movieDownloadKey(movieId: Int): String = "movie-$movieId"

internal fun episodeDownloadKey(tvId: Int, seasonNumber: Int, episodeNumber: Int): String =
    "tv-$tvId-s$seasonNumber-e$episodeNumber"

/** Stable, filesystem-safe base name derived from validated content identity, never a guessed title. */
internal fun downloadBaseName(request: PlaybackRequest): String = when (request) {
    is PlaybackRequest.Movie -> movieDownloadKey(request.request.movieId)
    is PlaybackRequest.TvEpisode -> {
        val e = request.episode
        episodeDownloadKey(e.tvShowId, e.seasonNumber, e.episodeNumber)
    }
}

/**
 * Builds a catalog record from an already-finalized download result and the playback request that
 * started it. Returns null when the finalized filename does not match the deterministic identity,
 * so no guessed or mismatched metadata is ever persisted.
 */
internal fun completedDownloadItem(
    request: PlaybackRequest,
    result: SegmentDownloadResult.Success,
    completedAtMillis: Long = System.currentTimeMillis(),
): DownloadedItem? {
    val baseName = downloadBaseName(request)
    if (result.outputFile.nameWithoutExtension != baseName) return null
    return runCatching {
        when (request) {
            is PlaybackRequest.Movie -> DownloadedItem(
                mediaType = DownloadMediaType.MOVIE,
                contentId = request.request.movieId,
                fileName = baseName,
                format = result.format.name,
                sizeBytes = result.bytesWritten,
                completedAtMillis = completedAtMillis,
                title = request.request.movieTitle,
                posterPath = request.request.posterPath,
            )
            is PlaybackRequest.TvEpisode -> DownloadedItem(
                mediaType = DownloadMediaType.TV_EPISODE,
                contentId = request.episode.tvShowId,
                seasonNumber = request.episode.seasonNumber,
                episodeNumber = request.episode.episodeNumber,
                fileName = baseName,
                format = result.format.name,
                sizeBytes = result.bytesWritten,
                completedAtMillis = completedAtMillis,
                title = request.episode.episodeTitle,
                posterPath = request.episode.episodeStillPath,
            )
        }
    }.getOrNull()
}

/** UI-safe projection; it carries no URL, Referer, header, token, or secret. */
sealed interface DownloadUiPresentation {
    data object Unavailable : DownloadUiPresentation

    /** Source resolution is running; no download operation has started yet. */
    data object Resolving : DownloadUiPresentation

    data object Loading : DownloadUiPresentation
    data class QualityOptions(val options: List<com.cineflow.app.domain.download.QualityChoice>) : DownloadUiPresentation
    data class DirectMedia(val summary: com.cineflow.app.domain.download.DirectMediaSummary) : DownloadUiPresentation
    data class Downloading(val progress: DownloadProgress) : DownloadUiPresentation
    data class Completed(val format: OutputFormat, val bytesWritten: Long) : DownloadUiPresentation
    data class Failed(val message: String) : DownloadUiPresentation
    data object Cancelled : DownloadUiPresentation
}

/** Narrow seam used by the app-scoped owner; the real controller is unchanged in behavior. */
interface DownloadOperationController {
    val state: StateFlow<DownloadUiPresentation>
    fun start(uri: URI): Boolean
    fun selectVariant(index: Int)
    fun confirmDirectMedia()
    fun cancel()

    /** Release coroutines after a terminal state without overwriting that state. */
    fun release()
}

/**
 * Route-scoped owner of one download operation; ownership is now held by the app-scoped
 * `DownloadLaunchCoordinator`. The coordinator remains headless; this holder only maps its state
 * to UI-safe presentation and owns the command coroutines. A fresh coordinator is created per
 * [start] call; repeated starts and commands while one is running are ignored. [dispose] explicitly
 * cancels an operation because caller-Job cancellation after `load()` is not observed while
 * awaiting selection.
 */
class DownloadUiController(
    private val scope: CoroutineScope,
    private val coordinatorFactory: (URI) -> DownloadCoordinator,
    private val onCompleted: (SegmentDownloadResult.Success) -> Unit = {},
) : DownloadOperationController {
    private val _state = MutableStateFlow<DownloadUiPresentation>(DownloadUiPresentation.Unavailable)
    override val state: StateFlow<DownloadUiPresentation> = _state.asStateFlow()

    @Volatile private var disposed = false
    @Volatile private var completionRecorded = false
    private var coordinator: DownloadCoordinator? = null
    private var activeCommand: Job? = null
    private var collectionJob: Job? = null

    override fun start(uri: URI): Boolean {
        if (disposed || coordinator != null) return false
        val created = coordinatorFactory(uri)
        coordinator = created
        completionRecorded = false
        _state.value = DownloadUiPresentation.Loading
        collectionJob = created.state
            .onEach { value -> if (!disposed) _state.value = value.toPresentation() }
            .launchIn(scope)
        activeCommand = scope.launch {
            try {
                created.load().let { /* state is observed through coordinator.state */ }
            } catch (_: CancellationException) {
                // Cancellation is presented by the collected state flow.
            } catch (_: Throwable) {
                if (!disposed) _state.value = DownloadUiPresentation.Failed("The playlist could not be opened.")
            }
        }
        return true
    }

    override fun selectVariant(index: Int) {
        val current = coordinator ?: return
        if (disposed || _state.value !is DownloadUiPresentation.QualityOptions) return
        launchCommand { current.selectVariant(index) }
    }

    override fun confirmDirectMedia() {
        val current = coordinator ?: return
        if (disposed || _state.value !is DownloadUiPresentation.DirectMedia) return
        launchCommand { current.confirmDirectMedia() }
    }

    override fun cancel() {
        if (disposed) return
        coordinator?.cancel()
        activeCommand?.cancel()
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        coordinator?.cancel()
        activeCommand?.cancel()
        collectionJob?.cancel()
        scope.cancel()
        _state.value = DownloadUiPresentation.Cancelled
    }

    override fun release() {
        collectionJob?.cancel()
        activeCommand?.cancel()
        scope.cancel()
    }

    private fun launchCommand(block: suspend () -> Unit) {
        if (disposed || activeCommand?.isActive == true) return
        activeCommand = scope.launch {
            try {
                block().let { /* state is observed through coordinator.state */ }
            } catch (_: CancellationException) {
                // Cancellation is presented by the collected state flow.
            } catch (_: Throwable) {
                if (!disposed) _state.value = DownloadUiPresentation.Failed("The download could not be started.")
            }
        }
    }

    private fun DownloadCoordinatorState.toPresentation(): DownloadUiPresentation = when (this) {
        DownloadCoordinatorState.Idle,
        DownloadCoordinatorState.LoadingPlaylist,
        -> DownloadUiPresentation.Loading
        is DownloadCoordinatorState.AwaitingQuality -> DownloadUiPresentation.QualityOptions(options)
        is DownloadCoordinatorState.AwaitingDirectMedia -> DownloadUiPresentation.DirectMedia(summary)
        is DownloadCoordinatorState.Downloading -> DownloadUiPresentation.Downloading(progress)
        is DownloadCoordinatorState.Completed -> {
            if (!completionRecorded) {
                completionRecorded = true
                // Catalog persistence is a distinct, non-fatal outcome: never alter the successful
                // download presentation if recording fails or the callback throws.
                try {
                    onCompleted(result)
                } catch (_: Throwable) {
                }
            }
            DownloadUiPresentation.Completed(result.format, result.bytesWritten)
        }
        is DownloadCoordinatorState.Failed -> DownloadUiPresentation.Failed(failure.safeMessage())
        DownloadCoordinatorState.Cancelled -> DownloadUiPresentation.Cancelled
    }

    private fun CoordinatorFailure.safeMessage(): String = when (this) {
        is CoordinatorFailure.Playlist -> when (failure) {
            is PlaylistLoadFailure.Retrieval -> when (failure.failure.error) {
                PlaylistRetrievalError.CANCELLED -> "The playlist load was cancelled."
                PlaylistRetrievalError.TIMEOUT -> "The playlist request timed out."
                PlaylistRetrievalError.RESPONSE_TOO_LARGE -> "The playlist was too large."
                PlaylistRetrievalError.UNSUPPORTED_CONTENT_TYPE,
                PlaylistRetrievalError.MALFORMED_RESPONSE,
                -> "The playlist response was invalid."
                else -> "The playlist could not be loaded."
            }
            is PlaylistLoadFailure.Parse -> "The playlist contains unsupported or invalid data."
            PlaylistLoadFailure.NoUsableVariants -> "No usable stream variants were found."
            PlaylistLoadFailure.InvalidSelection -> "The selected quality is unavailable."
        }
        is CoordinatorFailure.Download -> when (failure) {
            DownloadFailure.PREFLIGHT_REJECTED -> "This stream cannot be downloaded safely."
            DownloadFailure.DESTINATION_COLLISION -> "A file with this name already exists."
            DownloadFailure.TIMEOUT -> "The download timed out."
            DownloadFailure.NETWORK_ERROR,
            DownloadFailure.HTTP_ERROR,
            -> "The download could not reach the source."
            DownloadFailure.RESPONSE_TOO_LARGE,
            DownloadFailure.TRUNCATED_RESPONSE,
            DownloadFailure.UNEXPECTED_CONTENT_LENGTH,
            DownloadFailure.CONTENT_RANGE_MISMATCH,
            -> "The downloaded data was incomplete or invalid."
            DownloadFailure.WRITE_FAILED -> "The file could not be written."
            DownloadFailure.WORKER_FAILED,
            DownloadFailure.INVALID_CONFIGURATION,
            -> "The download could not be completed."
            DownloadFailure.CANCELLED -> "The download was cancelled."
        }
    }
}
