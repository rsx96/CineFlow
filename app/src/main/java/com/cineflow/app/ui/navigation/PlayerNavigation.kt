package com.cineflow.app.ui.navigation

import com.cineflow.app.playback.model.PlaybackRequest

/**
 * Origin detail destination for a player session, used to restore the exact detail route on back.
 */
sealed interface PlayerOrigin {
    data class Movie(val route: MovieDetailsRoute) : PlayerOrigin
    data class Tv(val route: TvDetailsRoute) : PlayerOrigin
}

/**
 * Explicit navigation state for the placeholder player destination.
 * Holds the immutable playback request and the originating detail route.
 * Kept in-memory (not saved) to avoid unnecessary serialization of playback metadata.
 */
data class PlayerRoute(
    val request: PlaybackRequest,
    val origin: PlayerOrigin,
)

fun openPlayer(
    request: PlaybackRequest,
    origin: PlayerOrigin,
): PlayerRoute? = when (origin) {
    is PlayerOrigin.Movie -> if (origin.route.movieId > 0) PlayerRoute(request, origin) else null
    is PlayerOrigin.Tv -> if (origin.route.tvId > 0) PlayerRoute(request, origin) else null
}

fun closePlayer(): PlayerRoute? = null

/**
 * Back from player returns to the exact originating detail destination.
 */
fun backFromPlayer(
    currentPlayer: PlayerRoute?,
): Pair<PlayerRoute?, PlayerOrigin?> = if (currentPlayer != null) {
    null to currentPlayer.origin
} else {
    null to null
}
