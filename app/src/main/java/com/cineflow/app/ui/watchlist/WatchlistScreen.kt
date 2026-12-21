package com.cineflow.app.ui.watchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.R
import com.cineflow.app.data.watchlist.WatchlistError
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.SavedItem
import com.cineflow.app.ui.components.catalogue.CatalogueEmptyState
import com.cineflow.app.ui.components.catalogue.CatalogueErrorState
import com.cineflow.app.ui.components.catalogue.CatalogueLoadingState
import com.cineflow.app.ui.components.catalogue.CatalogueScreenHeader
import com.cineflow.app.ui.components.catalogue.PosterCard
import com.cineflow.app.ui.components.catalogue.SectionHeader
import com.cineflow.app.ui.presentation.PresentationFormatting
import com.cineflow.app.ui.presentation.WatchlistUiState
import com.cineflow.app.ui.presentation.WatchlistViewModel

/**
 * Dedicated Watchlist tab. The ViewModel remains the single source of truth; the screen only
 * renders its snapshot and reports clicks. No TMDB metadata is fetched or refreshed here.
 */
@Composable
fun WatchlistScreen(
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WatchlistViewModel = watchlistViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    WatchlistContent(
        uiState = uiState,
        onRetry = viewModel::load,
        onItemClick = { item ->
            if (item.contentType == SavedContentType.MOVIE) {
                onMovieClick(item.contentId)
            } else {
                onTvClick(item.contentId)
            }
        },
        onDismissOperationError = viewModel::clearOperationError,
        modifier = modifier,
    )
}

@Composable
fun watchlistViewModel(): WatchlistViewModel {
    val application = LocalContext.current.applicationContext as CineFlowApplication
    return viewModel(factory = WatchlistViewModel.factory(application.watchlistRepository))
}

/** Stateless content overload used by both the screen and Compose UI tests. */
@Composable
fun WatchlistContent(
    uiState: WatchlistUiState,
    onRetry: () -> Unit,
    onItemClick: (SavedItem) -> Unit,
    onDismissOperationError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = remember(uiState.items) { groupSavedItems(uiState.items) }
    val error = uiState.error

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            CatalogueScreenHeader(
                title = stringResource(R.string.watchlist_title),
                subtitle = stringResource(R.string.watchlist_subtitle),
            )
        }

        if (uiState.operationError != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                WatchlistOperationError(
                    onDismiss = onDismissOperationError,
                )
            }
        }

        when {
            uiState.isLoading -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueLoadingState()
                }
            }

            error != null -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueErrorState(
                        title = stringResource(R.string.watchlist_error_title),
                        message = stringResource(R.string.watchlist_error_message),
                        onRetry = onRetry,
                        canRetry = watchlistErrorRetryable(error),
                    )
                }
            }

            uiState.isEmpty -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueEmptyState(
                        title = stringResource(R.string.watchlist_empty_title),
                        message = stringResource(R.string.watchlist_empty_message),
                    )
                }
            }

            else -> {
                if (sections.movies.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(title = stringResource(R.string.watchlist_section_movies))
                    }
                    items(items = sections.movies, key = { it.key }) { item ->
                        SavedItemCard(item = item, onClick = onItemClick)
                    }
                }
                if (sections.tvShows.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(title = stringResource(R.string.watchlist_section_tv_shows))
                    }
                    items(items = sections.tvShows, key = { it.key }) { item ->
                        SavedItemCard(item = item, onClick = onItemClick)
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedItemCard(
    item: SavedItem,
    onClick: (SavedItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    PosterCard(
        title = item.title,
        posterPath = item.posterPath,
        year = item.year,
        rating = item.rating?.let(PresentationFormatting::compactRating),
        cardWidth = null,
        contentDescription = item.title,
        modifier = modifier.fillMaxWidth(),
        onClick = { onClick(item) },
    )
}

@Composable
private fun WatchlistOperationError(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.watchlist_operation_error),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = onDismiss) {
            Text(text = stringResource(R.string.watchlist_dismiss))
        }
    }
}

internal fun watchlistErrorRetryable(error: WatchlistError): Boolean =
    error is WatchlistError.Storage
