package com.cineflow.app.ui.watchlist

import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.SavedItem
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.ui.presentation.PresentationFormatting

/** Pure mapping from existing detail models to the minimal M6.1 saved-item snapshot. */
internal fun savedMovie(details: MovieDetails, addedAtMillis: Long): SavedItem = SavedItem(
    contentType = SavedContentType.MOVIE,
    contentId = details.id,
    title = details.title,
    addedAtMillis = addedAtMillis,
    posterPath = details.posterPath,
    year = PresentationFormatting.displayYear(details.releaseDate),
    rating = details.voteAverage,
)

internal fun savedTvShow(details: TvShowDetails, addedAtMillis: Long): SavedItem = SavedItem(
    contentType = SavedContentType.TV,
    contentId = details.id,
    title = details.name,
    addedAtMillis = addedAtMillis,
    posterPath = details.posterPath,
    year = PresentationFormatting.displayYear(details.firstAirDate),
    rating = details.voteAverage,
)

internal data class WatchlistSections(
    val movies: List<SavedItem>,
    val tvShows: List<SavedItem>,
)

internal fun groupSavedItems(items: List<SavedItem>): WatchlistSections = WatchlistSections(
    movies = items.filter { it.contentType == SavedContentType.MOVIE },
    tvShows = items.filter { it.contentType == SavedContentType.TV },
)
