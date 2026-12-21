package com.cineflow.app.ui.presentation

import com.cineflow.app.domain.model.TvShowDetails

/**
 * Explicit presentation state for the TV Details destination.
 * Retains the requested TV ID for predictable UI and retry handling.
 */
sealed interface TvDetailsUiState {
    val tvId: Int

    data class Loading(override val tvId: Int) : TvDetailsUiState

    data class Success(
        override val tvId: Int,
        val details: TvShowDetails,
    ) : TvDetailsUiState

    data class NotFound(override val tvId: Int) : TvDetailsUiState

    data class Error(
        override val tvId: Int,
        val error: PresentationError,
    ) : TvDetailsUiState
}
