package com.cineflow.app.ui.presentation

import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.TvShow

/**
 * Independent per-section state. Failures in one section must not hide successful sections.
 */
sealed interface HomeSectionUiState<out T> {
    data object Loading : HomeSectionUiState<Nothing>
    data class Success<T>(val items: List<T>) : HomeSectionUiState<T>
    data object Empty : HomeSectionUiState<Nothing>
    data class Error(val error: PresentationError) : HomeSectionUiState<Nothing>
}

data class HomeUiState(
    val trendingMovies: HomeSectionUiState<Movie> = HomeSectionUiState.Loading,
    val popularMovies: HomeSectionUiState<Movie> = HomeSectionUiState.Loading,
    val trendingTv: HomeSectionUiState<TvShow> = HomeSectionUiState.Loading,
    val popularTv: HomeSectionUiState<TvShow> = HomeSectionUiState.Loading,
)
