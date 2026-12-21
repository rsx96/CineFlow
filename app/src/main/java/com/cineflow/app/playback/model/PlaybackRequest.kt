package com.cineflow.app.playback.model

/**
 * Unified immutable playback request for future CineFlow player navigation/source resolution.
 *
 * Represents content identity and safe display metadata only. Reuses validated underlying
 * contracts without duplicating or weakening them. Contains no source-page URLs, media/stream
 * URLs, credentials, headers, cookies, tokens, secrets, UI types, player instances, or
 * network implementation details.
 */
sealed interface PlaybackRequest {
    /** Movie playback request variant preserving the full validated [MoviePlaybackRequest]. */
    data class Movie(val request: MoviePlaybackRequest) : PlaybackRequest

    /** TV episode playback request variant preserving the full validated [SelectedEpisode] contract. */
    data class TvEpisode(val episode: SelectedEpisode) : PlaybackRequest
}

/** Converts a validated TV episode handoff to the unified playback request. */
fun SelectedEpisode.toPlaybackRequest(): PlaybackRequest = PlaybackRequest.TvEpisode(this)
