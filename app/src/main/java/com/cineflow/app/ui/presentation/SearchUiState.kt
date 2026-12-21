package com.cineflow.app.ui.presentation

import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.TvShow

/** Which TMDB search category the current query is applied to. */
enum class SearchCategory {
    Movies,
    TvShows,
}

/**
 * Immutable Search state. Query/results live in the ViewModel (not composable `remember`) so they
 * survive detail navigation and tab switches. Pagination metadata is stored but no paging is
 * executed in this milestone.
 */
data class SearchUiState(
    val query: String = "",
    val category: SearchCategory = SearchCategory.Movies,
    val movieResults: List<Movie> = emptyList(),
    val tvResults: List<TvShow> = emptyList(),
    val isLoading: Boolean = false,
    val error: PresentationError? = null,
    val hasSearched: Boolean = false,
    val movieCurrentPage: Int = 0,
    val movieTotalPages: Int = 0,
    val tvCurrentPage: Int = 0,
    val tvTotalPages: Int = 0,
) {
    /** Derived, not stored: no-results only applies to a completed, successful, empty search. */
    val isEmpty: Boolean
        get() = hasSearched && !isLoading && error == null && movieResults.isEmpty() && tvResults.isEmpty()
}
