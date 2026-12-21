package com.cineflow.app.playback.source

import java.net.URI

/**
 * Terminal boundary outcome for a resolution attempt.
 * Cancellation is distinct from failure.
 */
sealed interface PlaybackSourceResolutionResult {
    /** A valid HLS source URI captured through passive source observation. In-memory only. */
    data class Resolved(val sourceUri: URI) : PlaybackSourceResolutionResult

    data class Failed(val error: PlaybackResolutionError) : PlaybackSourceResolutionResult

    data object Cancelled : PlaybackSourceResolutionResult
}
