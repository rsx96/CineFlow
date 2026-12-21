package com.cineflow.app.ui.details

import com.cineflow.app.domain.model.Season
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.ui.presentation.PresentationFormatting

internal data class TvDetailsPresentation(
    val id: Int,
    val title: String,
    val overview: String?,
    val tagline: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val firstAirYear: String?,
    val lastAirDate: String?,
    val inProduction: Boolean?,
    val rating: String?,
    val genres: List<String>,
    val numberOfSeasons: Int?,
    val numberOfEpisodes: Int?,
    val status: String?,
    val episodeRuntimeMinutes: Int?,
)

internal fun TvShowDetails.toPresentation(): TvDetailsPresentation = TvDetailsPresentation(
    id = id,
    title = name,
    overview = overview?.trim()?.takeIf { it.isNotEmpty() },
    tagline = tagline?.trim()?.takeIf { it.isNotEmpty() },
    posterPath = posterPath,
    backdropPath = backdropPath,
    firstAirYear = PresentationFormatting.validatedYear(firstAirDate),
    lastAirDate = lastAirDate?.trim()?.takeIf { it.isNotEmpty() },
    inProduction = inProduction,
    rating = PresentationFormatting.oneDecimalRating(voteAverage),
    genres = genres.mapNotNull { it.name.trim().takeIf(String::isNotEmpty) },
    numberOfSeasons = numberOfSeasons?.takeIf { it > 0 },
    numberOfEpisodes = numberOfEpisodes?.takeIf { it > 0 },
    status = status?.trim()?.takeIf { it.isNotEmpty() },
    episodeRuntimeMinutes = episodeRunTime.firstOrNull { it > 0 },
)

/** Ongoing-series label only when the source data explicitly supports it. */
internal fun formatTvShowYears(
    firstAirYear: String?,
    lastAirDate: String?,
    inProduction: Boolean?,
): String? {
    val start = firstAirYear ?: return null
    if (inProduction == true) return "$start–Present"
    val end = PresentationFormatting.validatedYear(lastAirDate)
    return if (end != null && end != start) "$start–$end" else start
}

internal fun visibleTvMetadataItems(
    firstAirYear: String?,
    rating: String?,
): List<String> = listOfNotNull(
    firstAirYear?.takeIf { it.isNotBlank() },
    rating?.takeIf { it.isNotBlank() },
)

internal fun shouldShowTvGenres(genres: List<String>): Boolean = genres.any { it.isNotBlank() }

internal fun shouldShowTvTagline(tagline: String?): Boolean = !tagline.isNullOrBlank()

internal fun shouldShowTvOverview(overview: String?): Boolean = !overview.isNullOrBlank()

/** Character threshold above which an overview gets a Read more / Read less toggle. */
internal const val TV_OVERVIEW_PREVIEW_MAX_CHARS: Int = 260

/** Collapsed overview line count; prevents long descriptions from creating very tall cards. */
internal const val TV_OVERVIEW_COLLAPSED_MAX_LINES: Int = 3

internal fun shouldShowOverviewReadMore(overview: String?): Boolean =
    !overview.isNullOrBlank() && overview.trim().length > TV_OVERVIEW_PREVIEW_MAX_CHARS

/** Label for the sticky Play bar and selection banner, derived only from the existing handoff. */
internal fun selectedEpisodeBadge(episode: SelectedEpisode): String =
    "S${episode.seasonNumber} E${episode.episodeNumber}"

/** The sticky Play bar must not imply the selection is playing while the player route is open. */
internal fun shouldShowStickyPlayBar(playerOpen: Boolean, hasActiveHandoff: Boolean): Boolean =
    !playerOpen && hasActiveHandoff

/**
 * Sheet row label: "Season 7 · Cult" when TMDB supplied a distinct name, otherwise "Season 7".
 * Season 0 stays visible as Specials whenever it is supplied.
 */
internal fun seasonSheetLabel(season: Season): String {
    val name = season.name.trim()
    val number = season.seasonNumber
    return when {
        number == null -> name.ifEmpty { "Season" }
        number == 0 -> if (name.isEmpty() || name.equals("Specials", ignoreCase = true)) {
            "Specials"
        } else {
            "Specials · $name"
        }
        name.isEmpty() || name.equals("Season $number", ignoreCase = true) -> "Season $number"
        else -> "Season $number · $name"
    }
}

/**
 * A selection banner is only valid when its handoff belongs to both the currently selected
 * season and the season whose episodes are actually displayed (guards against stale handoffs).
 */
internal fun isHandoffActiveForSeason(
    handoff: SelectedEpisode?,
    selectedSeasonNumber: Int?,
    displayedSeasonNumber: Int?,
): Boolean = handoff != null &&
    handoff.seasonNumber == selectedSeasonNumber &&
    handoff.seasonNumber == displayedSeasonNumber

internal data class TvSupportingMetadata(
    val seasons: Int? = null,
    val episodes: Int? = null,
    val status: String? = null,
    val episodeRuntimeMinutes: Int? = null,
)

internal fun TvDetailsPresentation.toSupportingMetadata(): TvSupportingMetadata = TvSupportingMetadata(
    seasons = numberOfSeasons?.takeIf { it > 0 },
    episodes = numberOfEpisodes?.takeIf { it > 0 },
    status = status?.trim()?.takeIf { it.isNotEmpty() },
    episodeRuntimeMinutes = episodeRuntimeMinutes?.takeIf { it > 0 },
)

internal fun hasAnyTvSupportingMetadata(metadata: TvSupportingMetadata): Boolean =
    metadata.seasons != null || metadata.episodes != null || !metadata.status.isNullOrBlank() || metadata.episodeRuntimeMinutes != null

internal data class TvEpisodePresentation(
    val id: Int,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val title: String?,
    val overview: String?,
    val stillPath: String?,
    val runtimeText: String?,
    val airDate: String?,
    val rating: String?,
)

internal fun com.cineflow.app.domain.model.Episode.toPresentation(): TvEpisodePresentation = TvEpisodePresentation(
    id = id,
    seasonNumber = seasonNumber,
    episodeNumber = episodeNumber,
    title = name.trim().takeIf { it.isNotEmpty() },
    overview = overview?.trim()?.takeIf { it.isNotEmpty() },
    stillPath = stillPath,
    runtimeText = PresentationFormatting.runtime(runtime),
    airDate = airDate?.trim()?.takeIf { it.isNotEmpty() },
    rating = PresentationFormatting.oneDecimalRating(voteAverage),
)

internal fun tvEpisodeStableKey(episode: com.cineflow.app.domain.model.Episode): Any =
    if (episode.id > 0) episode.id else "${episode.seasonNumber}:${episode.episodeNumber}:${episode.name}"

internal fun formatTvEpisodeNumber(episodeNumber: Int?): String? =
    episodeNumber?.takeIf { it >= 0 }?.toString()

internal fun episodeMetadataItems(runtimeText: String?, airDate: String?, rating: String?): List<String> =
    listOfNotNull(
        runtimeText?.takeIf { it.isNotBlank() },
        airDate?.takeIf { it.isNotBlank() },
        rating?.takeIf { it.isNotBlank() },
    )
