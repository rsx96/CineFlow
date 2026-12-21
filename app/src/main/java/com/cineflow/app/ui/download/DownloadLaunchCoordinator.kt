package com.cineflow.app.ui.download

import android.content.Context
import com.cineflow.app.data.download.DefaultDownloadComponents
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.domain.download.DownloadCoordinator
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.player.VidcorePlaybackHeaders
import com.cineflow.app.playback.source.PlaybackResolutionError
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.PlaybackSourceResolver
import com.cineflow.app.playback.source.VidcorePlaybackSourceResolver
import java.io.File
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Narrow query used by the Downloads screen to reject deletion of an active download. */
interface ActiveDownloadQuery {
    fun isActive(id: String): Boolean
}

/**
 * App-scoped owner of download operations. It resolves a source with the existing standalone
 * VidCore resolver, then starts the existing download flow. Its lifetime is the application's, so
 * leaving a details screen does not cancel an accepted download. This does not survive process
 * death and adds no foreground service or WorkManager migration.
 *
 * Operations are keyed by the deterministic download identity. A second request for the same
 * active key is rejected rather than starting a competing capture or engine operation. Explicit
 * [cancel] is the only user-driven cancellation; disposal of UI never calls it.
 */
class DownloadLaunchCoordinator(
    private val scope: CoroutineScope,
    private val resolver: PlaybackSourceResolver,
    private val directory: File?,
    private val repository: DownloadRepository,
    private val controllerFactory: (
        PlaybackRequest,
        URI,
        (SegmentDownloadResult.Success) -> Unit,
    ) -> DownloadOperationController,
) : ActiveDownloadQuery {

    private class Operation {
        var job: Job? = null
        var controller: DownloadOperationController? = null
        var collector: Job? = null
    }

    private val operations = linkedMapOf<String, Operation>()
    private val _presentations = MutableStateFlow<Map<String, DownloadUiPresentation>>(emptyMap())

    /** Presentations for all requested downloads, including terminal outcomes. */
    val presentations: StateFlow<Map<String, DownloadUiPresentation>> = _presentations.asStateFlow()

    /** Number of currently active (non-terminal) operations; exposed for deterministic tests. */
    internal val activeOperationCount: Int get() = operations.size

    /** Authoritative activity query: terminal operations are removed from [operations] by `finalize`. */
    override fun isActive(id: String): Boolean = operations.containsKey(id)

    /** Returns false when the identity is already active or the destination is unavailable. */
    fun start(request: PlaybackRequest): Boolean {
        val key = downloadBaseName(request)
        if (operations.containsKey(key)) return false
        if (directory == null) {
            publish(key, DownloadUiPresentation.Failed("Downloads are unavailable on this device."))
            return false
        }

        val operation = Operation()
        operations[key] = operation
        publish(key, DownloadUiPresentation.Resolving)

        operation.job = scope.launch {
            if (!isActive) return@launch
            val result = resolver.resolve(request)
            if (!isActive) return@launch

            when (result) {
                is PlaybackSourceResolutionResult.Resolved -> {
                    val controller = controllerFactory(request, result.sourceUri) { finalized ->
                        record(request, finalized)
                    }
                    val collector = controller.state
                        .onEach { presentation ->
                            publish(key, presentation)
                            if (presentation.isTerminal()) finalize(key)
                        }
                        .launchIn(scope)

                    if (operations[key] !== operation) {
                        collector.cancel()
                        controller.release()
                        return@launch
                    }
                    operation.controller = controller
                    operation.collector = collector
                    controller.start(result.sourceUri)
                }
                is PlaybackSourceResolutionResult.Failed -> {
                    publish(key, DownloadUiPresentation.Failed(safeResolutionMessage(result.error)))
                    finalize(key)
                }
                PlaybackSourceResolutionResult.Cancelled -> {
                    publish(key, DownloadUiPresentation.Cancelled)
                    finalize(key)
                }
            }
        }
        return true
    }

    fun selectVariant(key: String, index: Int) {
        operations[key]?.controller?.selectVariant(index)
    }

    fun confirmDirectMedia(key: String) {
        operations[key]?.controller?.confirmDirectMedia()
    }

    /** Explicit, intentional cancellation. UI disposal never calls this. */
    fun cancel(key: String) {
        val operation = operations.remove(key) ?: return
        operation.job?.cancel()
        operation.controller?.cancel()
        operation.collector?.cancel()
        operation.controller?.release()
        publish(key, DownloadUiPresentation.Cancelled)
    }

    /** Removes a terminal presentation snapshot; active operations are never affected. */
    fun dismiss(key: String) {
        if (_presentations.value[key]?.isTerminal() == true) {
            _presentations.update { it - key }
        }
    }

    private fun record(request: PlaybackRequest, finalized: SegmentDownloadResult.Success) {
        completedDownloadItem(request, finalized)?.let { item ->
            scope.launch { repository.add(item) }
        }
    }

    private fun publish(key: String, presentation: DownloadUiPresentation) {
        _presentations.update { current -> current + (key to presentation) }
    }

    private fun finalize(key: String) {
        val operation = operations.remove(key) ?: return
        operation.collector?.cancel()
        operation.controller?.release()
    }

    private fun DownloadUiPresentation.isTerminal(): Boolean = when (this) {
        is DownloadUiPresentation.Completed,
        is DownloadUiPresentation.Failed,
        DownloadUiPresentation.Cancelled,
        -> true
        else -> false
    }

    private fun safeResolutionMessage(error: PlaybackResolutionError): String = when (error) {
        PlaybackResolutionError.NotImplemented -> "Source resolution is not available."
        PlaybackResolutionError.InvalidRequest -> "This item cannot be resolved for download."
        PlaybackResolutionError.CaptureUnavailable -> "Source capture is unavailable right now."
        PlaybackResolutionError.Timeout -> "Finding the source timed out. Please try again."
        PlaybackResolutionError.MasterPlaylistNotDistinguished ->
            "A downloadable source could not be confirmed."
        PlaybackResolutionError.SecureConnectionFailed ->
            "A secure connection could not be established."
        PlaybackResolutionError.SourceCaptureFailed -> "The source could not be reached."
    }

    companion object {
        /** Production composition: one app-scoped owner using the existing components. */
        fun create(appContext: Context, repository: DownloadRepository): DownloadLaunchCoordinator {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val directory = DefaultDownloadComponents.ensureDownloadDirectory(appContext.filesDir)
            return DownloadLaunchCoordinator(
                scope = scope,
                resolver = VidcorePlaybackSourceResolver(appContext),
                directory = directory,
                repository = repository,
                controllerFactory = { request, uri, onCompleted ->
                    DownloadUiController(
                        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                        coordinatorFactory = { sourceUri ->
                            DownloadCoordinator(
                                sourceUri = sourceUri,
                                referer = VidcorePlaybackHeaders.REFERER,
                                outputDirectory = requireNotNull(directory),
                                baseName = downloadBaseName(request),
                                playlistRetriever = DefaultDownloadComponents.playlistRetriever(),
                                segmentRetriever = DefaultDownloadComponents.segmentRetriever(),
                                engineFactory = DefaultDownloadComponents.engineFactory,
                            )
                        },
                        onCompleted = onCompleted,
                    )
                },
            )
        }
    }
}
