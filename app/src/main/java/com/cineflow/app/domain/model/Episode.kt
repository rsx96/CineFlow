package com.cineflow.app.domain.model

data class Episode(
    val id: Int,
    val name: String,
    val overview: String? = null,
    val episodeNumber: Int? = null,
    val seasonNumber: Int? = null,
    val airDate: String? = null,
    val runtime: Int? = null,
    val stillPath: String? = null,
    val voteAverage: Double? = null,
    val voteCount: Int? = null,
)
