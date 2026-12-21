package com.cineflow.app.ui.navigation

import com.cineflow.app.navigation.CineFlowDestination

/**
 * Explicit, predictable navigation state for the temporary Movie Details destination.
 * Details are an overlay flow (not a top-level bottom-nav destination).
 */
data class MovieDetailsRoute(
    val movieId: Int,
    val origin: CineFlowDestination,
)

fun openMovieDetails(
    movieId: Int,
    origin: CineFlowDestination,
): MovieDetailsRoute? = if (movieId > 0) MovieDetailsRoute(movieId = movieId, origin = origin) else null

fun closeMovieDetails(): MovieDetailsRoute? = null

/**
 * Back behavior:
 * - If details are open, close them and return to the recorded origin.
 * - Otherwise preserve existing top-level behavior (non-Home -> Home).
 */
fun backFromMovieDetails(
    currentDetail: MovieDetailsRoute?,
    selectedDestination: CineFlowDestination,
): Pair<MovieDetailsRoute?, CineFlowDestination> = if (currentDetail != null) {
    null to currentDetail.origin
} else if (selectedDestination != CineFlowDestination.Home) {
    null to CineFlowDestination.Home
} else {
    null to CineFlowDestination.Home
}
