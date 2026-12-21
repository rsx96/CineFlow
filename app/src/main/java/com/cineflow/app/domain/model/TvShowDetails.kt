package com.cineflow.app.domain.model

data class TvShowDetails(
    val id: Int,
    val name: String,
    val overview: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val firstAirDate: String? = null,
    val lastAirDate: String? = null,
    val genres: List<Genre> = emptyList(),
    val seasons: List<Season> = emptyList(),
    val numberOfSeasons: Int? = null,
    val numberOfEpisodes: Int? = null,
    val episodeRunTime: List<Int> = emptyList(),
    val status: String? = null,
    val tagline: String? = null,
    val voteAverage: Double? = null,
    val voteCount: Int? = null,
    val homepage: String? = null,
    val inProduction: Boolean? = null,
    val originalLanguage: String? = null,
    val originalName: String? = null,
)
