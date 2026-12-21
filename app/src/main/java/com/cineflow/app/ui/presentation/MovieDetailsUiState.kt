package com.cineflow.app.ui.presentation

import com.cineflow.app.domain.model.MovieDetails

/**
 * Explicit presentation state for the temporary Movie Details destination.
 * Retains the requested movie ID for predictable UI and retry handling.
 */
sealed interface MovieDetailsUiState {
    val movieId: Int

    data class Loading(override val movieId: Int) : MovieDetailsUiState

    data class Success(
        override val movieId: Int,
        val details: MovieDetails,
    ) : MovieDetailsUiState

    data class NotFound(override val movieId: Int) : MovieDetailsUiState

    data class Error(
        override val movieId: Int,
        val error: PresentationError,
    ) : MovieDetailsUiState
}
