package com.cineflow.app.playback.source

import com.cineflow.app.playback.model.PlaybackRequest
import java.net.URI

/**
 * Builds Vidcore source-page URLs from validated playback request identity.
 * Pure/testable: no Android, WebView, network, or logging.
 */
object VidcoreSourcePageUrlBuilder {
    const val ORIGIN: String = "https://vidcore.io"

    fun build(request: PlaybackRequest): URI? = when (request) {
        is PlaybackRequest.Movie -> buildMovie(request.request.movieId)
        is PlaybackRequest.TvEpisode -> buildEpisode(
            tvId = request.episode.tvShowId,
            seasonNumber = request.episode.seasonNumber,
            episodeNumber = request.episode.episodeNumber,
        )
    }

    fun buildMovie(movieId: Int): URI? {
        if (movieId <= 0) return null
        return URI.create("$ORIGIN/movie/$movieId")
    }

    fun buildEpisode(tvId: Int, seasonNumber: Int, episodeNumber: Int): URI? {
        if (tvId <= 0) return null
        if (seasonNumber < 0) return null
        if (episodeNumber <= 0) return null
        // Season 0 is preserved as supplied by validated request identity.
        return URI.create("$ORIGIN/tv/$tvId/$seasonNumber/$episodeNumber")
    }
}
