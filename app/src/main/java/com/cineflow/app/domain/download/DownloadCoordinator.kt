package com.cineflow.app.domain.download

import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.HlsPlaylistSession
import com.cineflow.app.domain.playlist.MediaPlaylistView
import com.cineflow.app.domain.playlist.PlaylistLoadFailure
import com.cineflow.app.domain.playlist.PlaylistLoadResult
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistRetrievalError
import com.cineflow.app.domain.playlist.QualityOption
import com.cineflow.app.domain.playlist.VariantLoadResult
import java.io.File
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Safe, URL-free projection of one [QualityOption] for later UI collection. */
data class QualityChoice(
    val index: Int,
    val displayLines: List<String>,
)

/** Safe, URL-free summary of a direct-media playlist. */
data class DirectMediaSummary(
    val segmentCount: Int,
    val totalDurationSeconds: Double?,
    val playlistType: String?,
)

sealed interface CoordinatorFailure {
    data class Playlist(val failure: PlaylistLoadFailure) : CoordinatorFailure
    data class Download(val failure: DownloadFailure, val progress: DownloadProgress) : CoordinatorFailure
}

sealed interface DownloadCoordinatorState {
    data object Idle : DownloadCoordinatorState
    data object LoadingPlaylist : DownloadCoordinatorState
    data class AwaitingQuality(val options: List<QualityChoice>) : DownloadCoordinatorState
    data class AwaitingDirectMedia(val summary: DirectMediaSummary) : DownloadCoordinatorState
    data class Downloading(val progress: DownloadProgress) : DownloadCoordinatorState
    data class Completed(val result: SegmentDownloadResult.Success) : DownloadCoordinatorState
    data class Failed(val failure: CoordinatorFailure) : DownloadCoordinatorState
    data object Cancelled : DownloadCoordinatorState
}

/**
 * Narrow engine seam. Implementations must treat [cancel] as durable: a download started after
 * cancellation has been accepted must not perform work. The production adapter supplied by the
 * composition layer delegates to the existing `HlsSegmentDownloadEngine`, whose `cancelled` flag is
 * sticky. No concrete data-layer type is referenced here.
 */
interface DownloadEngine {
    fun progress(): DownloadProgress

    /** Optional push channel for progress snapshots; no-op default preserves existing implementations. */
    fun setProgressListener(listener: (DownloadProgress) -> Unit) = Unit

    fun cancel()
    fun download(
        playlist: MediaPlaylist,
        view: MediaPlaylistView,
        referer: String,
    ): SegmentDownloadResult
}

fun interface EngineFactory {
    fun create(
        retriever: SegmentRetriever,
        outputDirectory: File,
        baseName: String,
    ): DownloadEngine
}

/**
 * Headless, one-operation playlist/download coordinator. No UI, player, WebView, or logging.
 *
 * All dependencies are injected interfaces; concrete implementations are supplied by composition.
 * Blocking component calls run on [ioDispatcher]. Cancellation is sticky for the operation: a
 * session or engine created/installed after cancellation is cancelled immediately and never started.
 * Terminal `Cancelled` cannot be replaced by a late result.
 */
class DownloadCoordinator(
    private val sourceUri: URI,
    private val referer: String,
    private val outputDirectory: File,
    private val baseName: String,
    private val playlistRetriever: PlaylistRetriever,
    private val segmentRetriever: SegmentRetriever,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val engineFactory: EngineFactory,
) {
    private val _state = MutableStateFlow<DownloadCoordinatorState>(DownloadCoordinatorState.Idle)
    val state: StateFlow<DownloadCoordinatorState> = _state.asStateFlow()

    private val commandMutex = Mutex()
    private val lifecycleLock = Any()

    @Volatile private var cancellationAccepted = false
    private var operation: Operation? = null

    private inner class Operation(val session: HlsPlaylistSession) {
        var engine: DownloadEngine? = null
        var playlist: MediaPlaylist? = null
        var view: MediaPlaylistView? = null

        fun cancelResources() {
            val engineToCancel: DownloadEngine?
            synchronized(lifecycleLock) {
                engineToCancel = engine
            }
            // Cancellation of synchronous components is called outside the lifecycle lock.
            session.cancel()
            engineToCancel?.cancel()
        }
    }

    /** Load and inspect the captured URI. Returns the resulting state. */
    suspend fun load(): DownloadCoordinatorState = commandMutex.withLock {
        if (_state.value != DownloadCoordinatorState.Idle) return@withLock currentState()
        if (isCancelled()) {
            publishCancelled()
            return@withLock DownloadCoordinatorState.Cancelled
        }

        val op = installOperation(HlsPlaylistSession(playlistRetriever, referer))
            ?: return@withLock currentState()
        publish(DownloadCoordinatorState.LoadingPlaylist)

        val result: PlaylistLoadResult? = if (isCancelled()) {
            acceptCancellation(op)
            null
        } else {
            try {
                onIo(op) { op.session.load(sourceUri) }
            } catch (e: CancellationException) {
                acceptCancellation(op)
                throw e
            }
        }
        if (result == null) return@withLock currentState()

        when (result) {
            is PlaylistLoadResult.Master -> publish(
                DownloadCoordinatorState.AwaitingQuality(result.view.options.map { it.toChoice() }),
            )
            is PlaylistLoadResult.DirectMedia -> {
                op.playlist = result.playlist
                op.view = result.view
                publish(DownloadCoordinatorState.AwaitingDirectMedia(result.view.toSummary()))
            }
            is PlaylistLoadResult.Failure -> {
                if (isRetrievalCancelled(result.failure)) {
                    acceptCancellation(op)
                } else {
                    publish(DownloadCoordinatorState.Failed(CoordinatorFailure.Playlist(result.failure)))
                }
                clearOperation(op)
            }
        }
        currentState()
    }

    /** Load the variant at [index] after an explicit selection, then start the download. */
    suspend fun selectVariant(index: Int): DownloadCoordinatorState = commandMutex.withLock {
        if (_state.value !is DownloadCoordinatorState.AwaitingQuality) return@withLock currentState()
        val op = currentOperation() ?: return@withLock currentState()

        val loaded: VariantLoadResult? = if (isCancelled()) {
            acceptCancellation(op)
            null
        } else {
            try {
                onIo(op) { op.session.selectVariant(index) }
            } catch (e: CancellationException) {
                acceptCancellation(op)
                throw e
            }
        }
        if (loaded == null) return@withLock currentState()

        when (loaded) {
            is VariantLoadResult.Loaded -> startDownloadLocked(op, loaded.playlist, loaded.view)
            is VariantLoadResult.Failure -> {
                if (isRetrievalCancelled(loaded.failure)) {
                    acceptCancellation(op)
                } else {
                    publish(DownloadCoordinatorState.Failed(CoordinatorFailure.Playlist(loaded.failure)))
                }
                clearOperation(op)
                currentState()
            }
        }
    }

    /** Start the download from a direct-media playlist after explicit confirmation. */
    suspend fun confirmDirectMedia(): DownloadCoordinatorState = commandMutex.withLock {
        if (_state.value !is DownloadCoordinatorState.AwaitingDirectMedia) return@withLock currentState()
        val op = currentOperation() ?: return@withLock currentState()
        val playlist = op.playlist ?: return@withLock currentState()
        val view = op.view ?: return@withLock currentState()
        startDownloadLocked(op, playlist, view)
    }

    private suspend fun startDownloadLocked(
        op: Operation,
        playlist: MediaPlaylist,
        view: MediaPlaylistView,
    ): DownloadCoordinatorState {
        if (isCancelled()) {
            acceptCancellation(op)
            return currentState()
        }

        // Creation happens without holding the lifecycle lock; installation is guarded.
        val engine = engineFactory.create(segmentRetriever, outputDirectory, baseName)
        if (!installEngine(op, engine)) return currentState()

        engine.setProgressListener { progress -> publishProgress(op, progress) }
        publish(DownloadCoordinatorState.Downloading(engine.progress()))
        if (isCancelled()) {
            acceptCancellation(op)
            return currentState()
        }

        val result = try {
            onIo(op) { engine.download(playlist, view, referer) }
        } catch (e: CancellationException) {
            acceptCancellation(op)
            throw e
        } finally {
            engine.setProgressListener {}
            clearEngine(op, engine)
        }

        if (isCancelled()) {
            acceptCancellation(op)
            return currentState()
        }
        when (result) {
            is SegmentDownloadResult.Success -> publish(DownloadCoordinatorState.Completed(result))
            is SegmentDownloadResult.Failure -> if (result.failure == DownloadFailure.CANCELLED) {
                acceptCancellation(op)
            } else {
                publish(DownloadCoordinatorState.Failed(CoordinatorFailure.Download(result.failure, result.progress)))
            }
        }
        clearOperation(op)
        return currentState()
    }

    /** Accept cancellation once, cancel installed resources, and make `Cancelled` terminal. */
    fun cancel() {
        val current = _state.value
        if (current is DownloadCoordinatorState.Completed ||
            current is DownloadCoordinatorState.Failed ||
            current is DownloadCoordinatorState.Cancelled
        ) return
        acceptCancellation(null)
    }

    private fun acceptCancellation(explicitOperation: Operation?) {
        val target = explicitOperation ?: synchronized(lifecycleLock) { operation }
        synchronized(lifecycleLock) {
            if (cancellationAccepted) return
            cancellationAccepted = true
        }
        target?.cancelResources()
        publishCancelled()
    }

    private fun installOperation(session: HlsPlaylistSession): Operation? {
        val op = Operation(session)
        synchronized(lifecycleLock) {
            if (cancellationAccepted) {
                session.cancel()
                return null
            }
            operation = op
        }
        return op
    }

    private fun installEngine(op: Operation, engine: DownloadEngine): Boolean {
        synchronized(lifecycleLock) {
            if (cancellationAccepted) {
                engine.cancel()
                return false
            }
            op.engine = engine
            return true
        }
    }

    private fun clearEngine(op: Operation, engine: DownloadEngine) {
        synchronized(lifecycleLock) {
            if (op.engine === engine) op.engine = null
        }
    }

    private fun clearOperation(op: Operation) {
        synchronized(lifecycleLock) {
            if (operation === op) operation = null
        }
    }

    private fun currentOperation(): Operation? = synchronized(lifecycleLock) { operation }

    private fun isCancelled(): Boolean = synchronized(lifecycleLock) { cancellationAccepted }

    private fun publish(state: DownloadCoordinatorState) {
        synchronized(lifecycleLock) {
            if (!cancellationAccepted) _state.value = state
        }
    }

    /** Push progress only while this operation is still the active, downloading one. */
    private fun publishProgress(op: Operation, progress: DownloadProgress) {
        synchronized(lifecycleLock) {
            if (cancellationAccepted || operation !== op) return
            if (_state.value !is DownloadCoordinatorState.Downloading) return
            _state.value = DownloadCoordinatorState.Downloading(progress)
        }
    }

    private fun publishCancelled() {
        synchronized(lifecycleLock) {
            _state.value = DownloadCoordinatorState.Cancelled
        }
    }

    private fun currentState(): DownloadCoordinatorState = synchronized(lifecycleLock) {
        if (cancellationAccepted) DownloadCoordinatorState.Cancelled else _state.value
    }

    private suspend fun <T> onIo(op: Operation, block: () -> T): T = withContext(ioDispatcher) {
        // A blocking call cannot observe coroutine cancellation by itself. The continuation's
        // cancellation handler fires at cancellation-request time and reaches the synchronous
        // session/engine while they are still executing.
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { acceptCancellation(op) }
            cont.resumeWith(runCatching { block() })
        }
    }

    private fun QualityOption.toChoice() = QualityChoice(index, displayLines())

    private fun MediaPlaylistView.toSummary() = DirectMediaSummary(
        segmentCount = segmentCount,
        totalDurationSeconds = totalDurationSeconds,
        playlistType = playlistType,
    )

    private fun isRetrievalCancelled(failure: PlaylistLoadFailure): Boolean =
        failure is PlaylistLoadFailure.Retrieval &&
            failure.failure.error == PlaylistRetrievalError.CANCELLED
}
