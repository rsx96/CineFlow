package com.cineflow.app.playback.model

import com.cineflow.app.domain.model.MovieDetails

/**
 * Immutable future player request for a selected movie.
 *
 * Contains only TMDB identifiers and safe display metadata required to identify/describe
 * the selection for a future CineFlow player. Independent of UI, navigation, network,
 * WebView, and playback implementation; contains no credentials, headers, cookies,
 * signed URLs, source-page URLs, stream URLs, or secrets.
 */
data class MoviePlaybackRequest(
    val movieId: Int,
    val movieTitle: String,
    val releaseDate: String?,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val runtimeMinutes: Int?,
) {
    init {
        require(movieId > 0) { "movieId must be positive" }
        require(movieTitle.isNotBlank()) { "movieTitle must not be blank" }
        require(movieTitle == movieTitle.trim()) { "movieTitle must be normalized" }
    }

    companion object {
        /**
         * Maps movie details to a safe playback request.
         * Returns null for invalid required identity (no fabricated IDs or titles).
         */
        fun from(details: MovieDetails): MoviePlaybackRequest? {
            if (details.id <= 0) return null
            val title = details.title.trim().takeIf { it.isNotEmpty() } ?: return null
            return try {
                MoviePlaybackRequest(
                    movieId = details.id,
                    movieTitle = title,
                    releaseDate = details.releaseDate?.trim()?.takeIf { it.isNotEmpty() },
                    overview = details.overview?.trim()?.takeIf { it.isNotEmpty() },
                    posterPath = details.posterPath?.trim()?.takeIf { it.isNotEmpty() },
                    backdropPath = details.backdropPath?.trim()?.takeIf { it.isNotEmpty() },
                    runtimeMinutes = details.runtime?.takeIf { it > 0 },
                )
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

/** Converts a validated movie request to the unified playback request. */
fun MoviePlaybackRequest.toPlaybackRequest(): PlaybackRequest = PlaybackRequest.Movie(this)
