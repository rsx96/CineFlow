package com.cineflow.app.playback.source

import com.cineflow.app.playback.model.PlaybackRequest

/**
 * Immutable lifecycle state for playback source resolution.
 *
 * Represents idle/resolving/resolved/failed/cancelled states. "Resolved" means a source URI
 * was captured through the typed boundary; it does not imply playback readiness or Media3 setup.
 */
sealed interface PlaybackResolutionState {

    /** No resolution in progress. */
    data object Idle : PlaybackResolutionState

    /** Resolution has started for the given playback request. */
    data class Resolving(val request: PlaybackRequest) : PlaybackResolutionState

    /**
     * A valid HLS source was captured and resolved through the boundary.
     * Contains only the in-memory resolved source contract (no UI/player state).
     */
    data class Resolved(
        val request: PlaybackRequest,
        val result: PlaybackSourceResolutionResult.Resolved,
    ) : PlaybackResolutionState

    /** Resolution failed with typed, safe error information. */
    data class Failed(
        val request: PlaybackRequest,
        val error: PlaybackResolutionError,
    ) : PlaybackResolutionState

    /** Resolution was cancelled; distinct from an ordinary failure. */
    data class Cancelled(val request: PlaybackRequest) : PlaybackResolutionState
}
