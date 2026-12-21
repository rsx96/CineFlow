package com.cineflow.app.playback.cast

import android.content.Intent
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.source.PlaybackResolutionError
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.PlaybackSourceResolver
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Production online cast handoff coordinator.
 *
 * - Uses existing [PlaybackSourceResolver] (no new WebView/capture/resolver implementation).
 * - Resolves only after explicit disclosure confirmation.
 * - Keeps resolved URL transiently in memory only (never logged/persisted/exposed).
 * - Launches WVC only after a second explicit confirmation.
 */
internal class OnlineCastHandoffCoordinator(
    private val resolver: PlaybackSourceResolver,
    private val intentBuilder: (URI, String) -> Intent = { uri, title ->
        WvcCastIntentFactory.buildIntent(uri, title)
    },
) {
    private val _state = MutableStateFlow<OnlineCastHandoffState>(OnlineCastHandoffState.Idle)
    val state: StateFlow<OnlineCastHandoffState> = _state.asStateFlow()

    private val pendingIntent = AtomicReference<Intent?>(null)
    private val primedSourceUri = AtomicReference<URI?>(null)
    @Volatile private var resolving: Boolean = false

    /**
     * Stores an already-resolved source transiently for cast reuse.
     * Avoids a second capture session when the player already resolved this route.
     */
    fun primeResolvedSource(sourceUri: URI) {
        primedSourceUri.set(sourceUri)
    }

    fun hasPrimedSource(): Boolean = primedSourceUri.get() != null

    /**
     * Invalidates any primed/resolved handoff source for the current playback attempt.
     * Used when playback retries, starts a new resolution, cancels, or fails.
     * Keeps disclosure state intact (disclosure is a user-intent step), but clears
     * any prepared/launchable handoff so a stale source cannot be reused.
     */
    fun invalidatePrimedSourceForPlaybackChange() {
        primedSourceUri.set(null)
        pendingIntent.set(null)
        // If user already prepared/launched-ready handoff from an old source, force restart.
        when (_state.value) {
            is OnlineCastHandoffState.ReadyToLaunch,
            OnlineCastHandoffState.Launched,
            OnlineCastHandoffState.Launching,
            -> _state.value = OnlineCastHandoffState.Idle
            else -> Unit
        }
    }

    fun requestCast() {
        if (_state.value is OnlineCastHandoffState.Idle ||
            _state.value is OnlineCastHandoffState.AwaitingDisclosure ||
            _state.value is OnlineCastHandoffState.ReadyToLaunch ||
            _state.value is OnlineCastHandoffState.Cancelled ||
            _state.value is OnlineCastHandoffState.Failed ||
            _state.value is OnlineCastHandoffState.WvcNotInstalled ||
            _state.value is OnlineCastHandoffState.Launched
        ) {
            clearPending()
            _state.value = OnlineCastHandoffState.AwaitingDisclosure
        }
    }

    fun dismissDisclosure() {
        if (_state.value is OnlineCastHandoffState.AwaitingDisclosure) {
            _state.value = OnlineCastHandoffState.Idle
        }
    }

    /**
     * Resolves source after explicit disclosure confirmation.
     * Caller should invoke from a coroutine scope tied to UI lifecycle/route.
     */
    suspend fun confirmAndResolve(request: PlaybackRequest, title: String) {
        if (_state.value !is OnlineCastHandoffState.AwaitingDisclosure) return
        if (resolving) return
        resolving = true
        clearPending()
        _state.value = OnlineCastHandoffState.Resolving
        try {
            // D2: never start a second capture. Cast reuses only the already-resolved
            // source from the current playback attempt.
            val primed = primedSourceUri.get()
            val result = if (primed != null) {
                PlaybackSourceResolutionResult.Resolved(primed)
            } else {
                PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.CaptureUnavailable)
            }
            // Late/superseded result: only the active resolving operation may publish state.
            if (_state.value !is OnlineCastHandoffState.Resolving) {
                clearPending()
                return
            }
            when (result) {
                is PlaybackSourceResolutionResult.Resolved -> {
                    // Build intent now but do not launch. Keep only transiently in memory.
                    val intent = intentBuilder(result.sourceUri, title)
                    pendingIntent.set(intent)
                    _state.value = OnlineCastHandoffState.ReadyToLaunch(title = title)
                }
                is PlaybackSourceResolutionResult.Failed -> {
                    clearPending()
                    _state.value = OnlineCastHandoffState.Failed(safeResolutionErrorText(result.error))
                }
                PlaybackSourceResolutionResult.Cancelled -> {
                    clearPending()
                    _state.value = OnlineCastHandoffState.Cancelled
                }
            }
        } catch (e: CancellationException) {
            clearPending()
            // Do not overwrite a newer explicit state (e.g. reset/invalidation) with Cancelled.
            if (_state.value is OnlineCastHandoffState.Resolving) {
                _state.value = OnlineCastHandoffState.Cancelled
            }
            throw e
        } catch (_: Throwable) {
            clearPending()
            if (_state.value is OnlineCastHandoffState.Resolving) {
                _state.value = OnlineCastHandoffState.Failed("Could not prepare cast handoff.")
            }
        } finally {
            resolving = false
        }
    }

    /** Consumes pending intent for the explicit second action. Returns null when not ready. */
    fun consumeLaunchIntent(): Intent? = pendingIntent.getAndSet(null)

    fun markLaunching() {
        if (_state.value is OnlineCastHandoffState.ReadyToLaunch) {
            _state.value = OnlineCastHandoffState.Launching
        }
    }

    fun onLaunchSuccess() {
        if (_state.value !is OnlineCastHandoffState.Launching) return
        clearPending()
        _state.value = OnlineCastHandoffState.Launched
    }

    fun onLaunchMissingApp() {
        if (_state.value !is OnlineCastHandoffState.Launching) return
        clearPending()
        _state.value = OnlineCastHandoffState.WvcNotInstalled
    }

    fun onLaunchFailure() {
        if (_state.value !is OnlineCastHandoffState.Launching) return
        clearPending()
        _state.value = OnlineCastHandoffState.Failed("Could not open Web Video Caster.")
    }

    fun cancel() {
        clearPending()
        _state.value = OnlineCastHandoffState.Cancelled
    }

    fun reset() {
        clearPending()
        primedSourceUri.set(null)
        resolving = false
        _state.value = OnlineCastHandoffState.Idle
    }

    fun clearTransientState() {
        clearPending()
        primedSourceUri.set(null)
        resolving = false
        // Do not force UI state change here; caller decides. Used for route disposal.
    }

    private fun clearPending() {
        pendingIntent.set(null)
    }
}

internal fun safeResolutionErrorText(error: PlaybackResolutionError): String = when (error) {
    PlaybackResolutionError.InvalidRequest -> "This title cannot be cast right now."
    PlaybackResolutionError.CaptureUnavailable -> "Cast is temporarily unavailable. Try again."
    PlaybackResolutionError.Timeout -> "Casting took too long to prepare. Try again."
    PlaybackResolutionError.MasterPlaylistNotDistinguished -> "Could not confirm a castable stream for this title."
    PlaybackResolutionError.SecureConnectionFailed -> "Could not establish a secure connection for casting."
    PlaybackResolutionError.SourceCaptureFailed -> "Could not prepare cast for this title."
    PlaybackResolutionError.NotImplemented -> "Casting is not available for this title."
}
