package com.cineflow.app.domain.model

data class MovieDetails(
    val id: Int,
    val title: String,
    val overview: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val releaseDate: String? = null,
    val runtime: Int? = null,
    val genres: List<Genre> = emptyList(),
    val tagline: String? = null,
    val status: String? = null,
    val voteAverage: Double? = null,
    val voteCount: Int? = null,
    val homepage: String? = null,
    val imdbId: String? = null,
    val originalLanguage: String? = null,
    val originalTitle: String? = null,
)
