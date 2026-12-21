package com.cineflow.app.domain.model

/**
 * Full season details including episode list.
 */
data class SeasonDetails(
    val id: Int,
    val name: String,
    val overview: String? = null,
    val seasonNumber: Int? = null,
    val airDate: String? = null,
    val posterPath: String? = null,
    val episodes: List<Episode> = emptyList(),
    val voteAverage: Double? = null,
)
