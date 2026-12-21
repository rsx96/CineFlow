package com.cineflow.app.domain.model

/**
 * Paginated TMDB response preserving API pagination metadata.
 */
data class PaginatedResult<T>(
    val page: Int,
    val results: List<T>,
    val totalPages: Int,
    val totalResults: Int,
)
