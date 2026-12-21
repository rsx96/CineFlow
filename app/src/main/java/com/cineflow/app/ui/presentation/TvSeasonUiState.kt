package com.cineflow.app.ui.presentation

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Season

/**
 * Presentation state for the selected season's episode content within TV Details.
 * Kept separate from show-level [TvDetailsUiState] to preserve existing show data flow.
 */
sealed interface TvSeasonUiState {
    val seasonNumber: Int?

    /** No season is selected/requested (e.g. show has no seasons). */
    data object None : TvSeasonUiState {
        override val seasonNumber: Int? = null
    }

    data class Loading(override val seasonNumber: Int) : TvSeasonUiState

    data class Success(
        override val seasonNumber: Int,
        val episodes: List<Episode>,
    ) : TvSeasonUiState

    data class Empty(override val seasonNumber: Int) : TvSeasonUiState

    data class Error(
        override val seasonNumber: Int,
        val error: PresentationError,
    ) : TvSeasonUiState
}

internal fun selectDefaultSeasonNumber(seasons: List<Season>): Int? {
    val validSeasons = seasons.filter { it.seasonNumber != null }
    if (validSeasons.isEmpty()) return null

    val firstRegularWithEpisodes = validSeasons.firstOrNull { season ->
        season.seasonNumber != 0 && (season.episodeCount ?: 0) > 0
    }
    if (firstRegularWithEpisodes != null) return firstRegularWithEpisodes.seasonNumber

    return validSeasons.first().seasonNumber
}

internal fun seasonDisplayName(season: Season): String {
    val name = season.name.trim()
    if (name.isNotEmpty()) return name
    return when (val number = season.seasonNumber) {
        0 -> "Specials"
        null -> "Season"
        else -> "Season $number"
    }
}

internal fun isSelectableSeason(season: Season): Boolean = season.seasonNumber != null
