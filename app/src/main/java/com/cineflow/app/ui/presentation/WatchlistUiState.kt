package com.cineflow.app.ui.presentation

import com.cineflow.app.data.watchlist.WatchlistError
import com.cineflow.app.domain.model.SavedItem

/**
 * Immutable Watchlist presentation state.
 *
 * [items] mirrors the repository snapshot (the repository remains the single source of truth);
 * [error] describes a failed load and [operationError] the most recent failed add/remove. Both are
 * derived into display conditions rather than duplicated as boolean flags.
 */
data class WatchlistUiState(
    val isLoading: Boolean = true,
    val items: List<SavedItem> = emptyList(),
    val error: WatchlistError? = null,
    val operationError: WatchlistError? = null,
) {
    /** Successful, loaded but empty — deliberately distinct from loading and from failure. */
    val isEmpty: Boolean
        get() = !isLoading && error == null && items.isEmpty()

    val hasContent: Boolean
        get() = items.isNotEmpty()
}
