package com.cineflow.app.ui.details

import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.ui.presentation.MovieDetailsUiState
import com.cineflow.app.ui.presentation.PresentationFormatting

internal data class MovieDetailsPresentation(
    val title: String,
    val overview: String?,
    val tagline: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val releaseYear: String?,
    val runtimeMinutes: Int?,
    val rating: String?,
    val genres: List<String>,
)

internal fun MovieDetails.toPresentation(): MovieDetailsPresentation = MovieDetailsPresentation(
    title = title,
    overview = overview?.trim()?.takeIf { it.isNotEmpty() },
    tagline = tagline?.trim()?.takeIf { it.isNotEmpty() },
    posterPath = posterPath,
    backdropPath = backdropPath,
    releaseYear = PresentationFormatting.validatedYear(releaseDate),
    runtimeMinutes = runtime?.takeIf { it > 0 },
    rating = PresentationFormatting.finiteCompactRating(voteAverage),
    genres = genres.mapNotNull { it.name.trim().takeIf(String::isNotEmpty) },
)


internal fun visibleMetadataItems(
    releaseYear: String?,
    runtimeText: String?,
    rating: String?,
): List<String> = listOfNotNull(
    releaseYear?.takeIf { it.isNotBlank() },
    runtimeText?.takeIf { it.isNotBlank() },
    rating?.takeIf { it.isNotBlank() },
)

internal fun shouldShowGenres(genres: List<String>): Boolean = genres.any { it.isNotBlank() }

internal fun shouldShowPlayPlaceholder(uiState: MovieDetailsUiState): Boolean =
    uiState is MovieDetailsUiState.Success
