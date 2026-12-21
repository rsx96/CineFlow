package com.cineflow.app.ui.movies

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
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.ui.components.catalogue.CatalogueEmptyState
import com.cineflow.app.ui.components.catalogue.CatalogueErrorState
import com.cineflow.app.ui.components.catalogue.CatalogueGenreSelector
import com.cineflow.app.ui.components.catalogue.CatalogueInlineErrorState
import com.cineflow.app.ui.components.catalogue.CatalogueLoadingState
import com.cineflow.app.ui.components.catalogue.CataloguePaginationFooter
import com.cineflow.app.ui.components.catalogue.CatalogueScreenHeader
import com.cineflow.app.ui.components.catalogue.PosterCard
import com.cineflow.app.ui.presentation.MoviesUiState
import com.cineflow.app.ui.presentation.MoviesViewModel
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting

@Composable
fun MoviesScreen(
    onMovieClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MoviesViewModel = moviesViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    MoviesContent(
        uiState = uiState,
        onSelectGenre = viewModel::selectGenre,
        onRetry = viewModel::retry,
        onLoadMore = viewModel::loadNextPage,
        onRetryAppend = viewModel::retryAppend,
        onMovieClick = onMovieClick,
        modifier = modifier,
    )
}

@Composable
fun moviesViewModel(): MoviesViewModel {
    val application = LocalContext.current.applicationContext as CineFlowApplication
    return viewModel(factory = MoviesViewModel.factory(application.tmdbRepository))
}

@Composable
fun MoviesContent(
    uiState: MoviesUiState,
    onSelectGenre: (Int?) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryAppend: () -> Unit,
    onMovieClick: (Int) -> Unit,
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
                title = stringResource(R.string.movies_title),
                subtitle = stringResource(R.string.movies_subtitle),
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            CatalogueGenreSelector(
                genres = uiState.genres,
                selectedGenreId = uiState.selectedGenreId,
                onSelectGenre = onSelectGenre,
                allGenresLabel = stringResource(R.string.movies_genre_all),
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
                        title = moviesErrorTitle(uiState.error),
                        message = moviesErrorMessage(uiState.error),
                        canRetry = uiState.error.isRetryable,
                    )
                }
            }

            uiState.isEmpty && uiState.items.isEmpty() && uiState.error == null && !uiState.isInitialLoading -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogueEmptyState(
                        title = stringResource(R.string.catalogue_empty_title),
                        message = stringResource(R.string.movies_empty_results),
                    )
                }
            }

            else -> {
                items(items = uiState.items, key = { it.id }) { movie ->
                    PosterCard(
                        title = movie.title,
                        posterPath = movie.posterPath,
                        year = PresentationFormatting.displayYear(movie.releaseDate),
                        rating = PresentationFormatting.compactRating(movie.voteAverage),
                        cardWidth = null,
                        contentDescription = movie.title,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = moviePosterClickHandler(movie.id, onMovieClick),
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    CataloguePaginationFooter(
                        isLoadingMore = uiState.isLoadingMore,
                        appendError = uiState.appendError,
                        canLoadMore = uiState.canLoadMore,
                        appendErrorMessage = { moviesErrorMessage(it) },
                        loadMoreLabel = stringResource(R.string.movies_load_more),
                        onLoadMore = onLoadMore,
                        onRetryAppend = onRetryAppend,
                    )
                }
            }
        }
    }
}


@Composable
internal fun moviesErrorTitle(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration -> "TMDB configuration required"
    else -> stringResource(R.string.catalogue_error_title)
}

@Composable
internal fun moviesErrorMessage(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration -> "Add a TMDB read access token to load the movie catalogue."
    PresentationError.Network -> "Check your connection and try again."
    PresentationError.NotFound -> "The requested movies could not be found."
    is PresentationError.RateLimited -> "Too many requests. Please wait and try again."
    is PresentationError.Http -> "The movie service returned an error. Please try again."
    PresentationError.Parsing -> "Movie data could not be read. Please try again."
}

internal fun shouldShowLoadMore(state: MoviesUiState): Boolean = state.canLoadMore

internal fun isGenreSelected(selectedGenreId: Int?, genreId: Int?): Boolean = selectedGenreId == genreId

internal fun moviePosterClickHandler(movieId: Int, onMovieClick: (Int) -> Unit): (() -> Unit)? =
    if (movieId > 0) ({ onMovieClick(movieId) }) else null
