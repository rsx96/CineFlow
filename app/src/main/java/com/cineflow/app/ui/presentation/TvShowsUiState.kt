package com.cineflow.app.ui.presentation

import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.TvShow

data class TvShowsUiState(
    val genres: List<Genre> = emptyList(),
    val genreError: PresentationError? = null,
    val selectedGenreId: Int? = null,
    val isInitialLoading: Boolean = false,
    val items: List<TvShow> = emptyList(),
    val isEmpty: Boolean = false,
    val error: PresentationError? = null,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val isLoadingMore: Boolean = false,
    val appendError: PresentationError? = null,
) {
    val canLoadMore: Boolean
        get() = !isInitialLoading && !isLoadingMore && error == null && appendError == null &&
            currentPage in 1 until totalPages && items.isNotEmpty()
}
