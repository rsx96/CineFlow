package com.cineflow.app.domain.model

/**
 * Season summary as returned in TV show details.
 */
data class Season(
    val id: Int,
    val name: String,
    val overview: String? = null,
    val seasonNumber: Int? = null,
    val episodeCount: Int? = null,
    val airDate: String? = null,
    val posterPath: String? = null,
    val voteAverage: Double? = null,
)
