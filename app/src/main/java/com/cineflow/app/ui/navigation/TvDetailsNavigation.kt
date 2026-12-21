package com.cineflow.app.ui.navigation

import com.cineflow.app.navigation.CineFlowDestination

/**
 * Explicit, predictable navigation state for the temporary TV Details destination.
 * Details are an overlay flow (not a top-level bottom-nav destination).
 */
data class TvDetailsRoute(
    val tvId: Int,
    val origin: CineFlowDestination,
)

fun openTvDetails(
    tvId: Int,
    origin: CineFlowDestination,
): TvDetailsRoute? = if (tvId > 0) TvDetailsRoute(tvId = tvId, origin = origin) else null

fun closeTvDetails(): TvDetailsRoute? = null

/**
 * Back behavior:
 * - If TV details are open, close them and return to the recorded origin.
 * - Otherwise preserve existing top-level behavior (non-Home -> Home).
 */
fun backFromTvDetails(
    currentDetail: TvDetailsRoute?,
    selectedDestination: CineFlowDestination,
): Pair<TvDetailsRoute?, CineFlowDestination> = if (currentDetail != null) {
    null to currentDetail.origin
} else if (selectedDestination != CineFlowDestination.Home) {
    null to CineFlowDestination.Home
} else {
    null to CineFlowDestination.Home
}
