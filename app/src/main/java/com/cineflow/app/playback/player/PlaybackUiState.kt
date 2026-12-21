package com.cineflow.app.playback.player

/**
 * Route-scoped playback UI states backed by actual resolver outcomes and Media3 player callbacks.
 *
 * Does not contain resolved source URIs, signed query parameters, cookies, tokens, or headers.
 */
sealed interface PlaybackUiState {
    /** Source capture/resolution in progress. */
    data object ResolvingSource : PlaybackUiState

    /** Resolution failed with a safe, typed reason. */
    data class ResolutionFailed(val safeMessage: String) : PlaybackUiState

    /** Resolution cancelled by user/navigation. */
    data object Cancelled : PlaybackUiState

    /** HLS source resolved in memory; player is being acquired/prepared. */
    data object Preparing : PlaybackUiState

    /** Media3 reports buffering. */
    data object Buffering : PlaybackUiState

    /** Media3 reports ready (not yet confirmed playing). */
    data object Ready : PlaybackUiState

    /** Media3 confirms playback is actively playing. */
    data object Playing : PlaybackUiState

    /** Media3 reports paused/ready but not playing. */
    data object Paused : PlaybackUiState

    /** Media3 reports playback ended. */
    data object Ended : PlaybackUiState

    /** Playback/player failure with safe user-facing message. */
    data class PlaybackFailed(val safeMessage: String) : PlaybackUiState
}
