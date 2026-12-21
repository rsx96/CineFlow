package com.cineflow.app.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.R
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.ui.components.catalogue.CatalogueEmptyState
import com.cineflow.app.ui.components.catalogue.CatalogueErrorState
import com.cineflow.app.ui.components.catalogue.CatalogueGenreSelector
import com.cineflow.app.ui.components.catalogue.CatalogueInlineErrorState
import com.cineflow.app.ui.components.catalogue.CatalogueLoadingState
import com.cineflow.app.ui.components.catalogue.CataloguePaginationFooter
import com.cineflow.app.ui.components.catalogue.CatalogueScreenHeader
import com.cineflow.app.ui.components.catalogue.PosterCard
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting
import com.cineflow.app.ui.presentation.TvShowsUiState
import com.cineflow.app.ui.presentation.TvShowsViewModel

@Composable
fun TvShowsScreen(
    modifier: Modifier = Modifier,
    onTvClick: ((Int) -> Unit)? = null,
    viewModel: TvShowsViewModel = tvShowsViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    TvShowsContent(
        uiState = uiState,
        onSelectGenre = viewModel::selectGenre,
        onRetry = viewModel::retry,
        onLoadMore = viewModel::loadNextPage,
        onRetryAppend = viewModel::retryAppend,
        onTvClick = onTvClick,
        modifier = modifier,
    )
}

@Composable
fun tvShowsViewModel(): TvShowsViewModel {
    val application = LocalContext.current.applicationContext as CineFlowApplication
    return viewModel(factory = TvShowsViewModel.factory(application.tmdbRepository))
}

@Composable
fun TvShowsContent(
    uiState: TvShowsUiState,
    onSelectGenre: (Int?) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryAppend: () -> Unit,
    onTvClick: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            CatalogueScreenHeader(
                title = stringResource(R.string.tv_title),
                subtitle = stringResource(R.string.tv_subtitle),
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            CatalogueGenreSelector(
                genres = uiState.genres,
                selectedGenreId = uiState.selectedGenreId,
                onSelectGenre = onSelectGenre,
                allGenresLabel = stringResource(R.string.tv_genre_all),
            )
        }

        // Non-blocking genre notice: catalogue stays usable without filters.
        if (uiState.genreError != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                CatalogueInlineErrorState(
                    onRetry = onRetry,
                    message = stringResource(R.string.catalogue_genre_error),
                    canRetry = uiState.genreError.isRetryable,
                )
            }
        }

        when {
            uiState.isInitialLoading && uiState.items.isEmpty() -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueLoadingState(message = stringResource(R.string.catalogue_loading))
                }
            }

            uiState.error != null && uiState.items.isEmpty() -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueErrorState(
                        onRetry = onRetry,
                        title = tvErrorTitle(uiState.error),
                        message = tvErrorMessage(uiState.error),
                        canRetry = uiState.error.isRetryable,
                    )
                }
            }

            uiState.isEmpty && uiState.items.isEmpty() && uiState.error == null && !uiState.isInitialLoading -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueEmptyState(
                        title = stringResource(R.string.catalogue_empty_title),
                        message = stringResource(R.string.tv_empty_results),
                    )
                }
            }

            else -> {
                items(items = uiState.items, key = { it.id }) { show ->
                    PosterCard(
                        title = show.name,
                        posterPath = show.posterPath,
                        year = PresentationFormatting.displayYear(show.firstAirDate),
                        rating = PresentationFormatting.compactRating(show.voteAverage),
                        cardWidth = null,
                        contentDescription = show.name,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = tvPosterClickHandler(show.id, onTvClick),
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    CataloguePaginationFooter(
                        isLoadingMore = uiState.isLoadingMore,
                        appendError = uiState.appendError,
                        canLoadMore = uiState.canLoadMore,
                        appendErrorMessage = { tvErrorMessage(it) },
                        loadMoreLabel = stringResource(R.string.tv_load_more),
                        onLoadMore = onLoadMore,
                        onRetryAppend = onRetryAppend,
                    )
                }
            }
        }
    }
}


@Composable
internal fun tvErrorTitle(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration -> "TMDB configuration required"
    else -> stringResource(R.string.catalogue_error_title)
}

@Composable
internal fun tvErrorMessage(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration -> "Add a TMDB read access token to load the TV catalogue."
    PresentationError.Network -> "Check your connection and try again."
    PresentationError.NotFound -> "The requested TV shows could not be found."
    is PresentationError.RateLimited -> "Too many requests. Please wait and try again."
    is PresentationError.Http -> "The TV service returned an error. Please try again."
    PresentationError.Parsing -> "TV data could not be read. Please try again."
}

internal fun tvPosterClickHandler(tvId: Int, onTvClick: ((Int) -> Unit)?): (() -> Unit)? =
    if (tvId > 0 && onTvClick != null) ({ onTvClick(tvId) }) else null

internal fun shouldShowTvLoadMore(state: TvShowsUiState): Boolean = state.canLoadMore

internal fun isTvGenreSelected(selectedGenreId: Int?, genreId: Int?): Boolean = selectedGenreId == genreId
