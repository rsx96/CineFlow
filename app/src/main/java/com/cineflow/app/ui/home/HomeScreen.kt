package com.cineflow.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.ui.components.catalogue.CatalogueInlineErrorState
import com.cineflow.app.ui.components.catalogue.CatalogueInlineLoadingState
import com.cineflow.app.ui.components.catalogue.ContentRail
import com.cineflow.app.ui.components.catalogue.HeroSection
import com.cineflow.app.ui.components.catalogue.PosterCard
import com.cineflow.app.ui.components.catalogue.SectionHeader
import com.cineflow.app.ui.presentation.HomeSectionUiState
import com.cineflow.app.ui.presentation.HomeUiState
import com.cineflow.app.ui.presentation.HomeViewModel
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting

@Composable
fun HomeScreen(
    onMovieClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onTvClick: ((Int) -> Unit)? = null,
    viewModel: HomeViewModel = homeViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeContent(
        uiState = uiState,
        onRetry = viewModel::retry,
        onMovieClick = onMovieClick,
        onTvClick = onTvClick,
        modifier = modifier,
    )
}

@Composable
fun homeViewModel(): HomeViewModel {
    val application = LocalContext.current.applicationContext as CineFlowApplication
    return viewModel(factory = HomeViewModel.factory(application.tmdbRepository))
}

@Composable
fun HomeContent(
    uiState: HomeUiState,
    onRetry: () -> Unit,
    onMovieClick: (Int) -> Unit,
    onTvClick: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val hero = selectHomeHero(uiState.trendingMovies)
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (hero != null) {
            HeroSection(
                title = hero.title,
                backdropPath = hero.backdropPath,
                overview = hero.overview,
            )
        } else {
            HeroSection(
                title = stringResource(R.string.home_hero_fallback_title),
                backdropPath = null,
                overview = stringResource(R.string.home_hero_fallback_overview),
            )
        }

        MovieSection(
            title = stringResource(R.string.home_section_trending_movies),
            state = uiState.trendingMovies,
            onRetry = onRetry,
            onMovieClick = onMovieClick,
        )
        MovieSection(
            title = stringResource(R.string.home_section_popular_movies),
            state = uiState.popularMovies,
            onRetry = onRetry,
            onMovieClick = onMovieClick,
        )
        TvSection(
            title = stringResource(R.string.home_section_trending_tv),
            state = uiState.trendingTv,
            onRetry = onRetry,
            onTvClick = onTvClick,
        )
        TvSection(
            title = stringResource(R.string.home_section_popular_tv),
            state = uiState.popularTv,
            onRetry = onRetry,
            onTvClick = onTvClick,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
}

internal data class HomeHeroUi(
    val title: String,
    val backdropPath: String?,
    val overview: String?,
)

internal fun selectHomeHero(trendingMovies: HomeSectionUiState<Movie>): HomeHeroUi? {
    val movie = (trendingMovies as? HomeSectionUiState.Success)?.items?.firstOrNull() ?: return null
    return HomeHeroUi(
        title = movie.title,
        backdropPath = movie.backdropPath,
        overview = movie.overview?.takeIf { it.isNotBlank() },
    )
}

@Composable
private fun MovieSection(
    title: String,
    state: HomeSectionUiState<Movie>,
    onRetry: () -> Unit,
    onMovieClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            HomeSectionUiState.Loading -> {
                SectionHeader(title = title)
                CatalogueInlineLoadingState()
            }

            is HomeSectionUiState.Success -> {
                ContentRail(
                    title = title,
                    items = state.items,
                    key = { it.id },
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) { movie ->
                    PosterCard(
                        title = movie.title,
                        posterPath = movie.posterPath,
                        year = PresentationFormatting.displayYear(movie.releaseDate),
                        rating = PresentationFormatting.compactRating(movie.voteAverage),
                        cardWidth = 140.dp,
                        contentDescription = movie.title,
                        onClick = moviePosterClickHandler(movie.id, onMovieClick),
                    )
                }
            }

            HomeSectionUiState.Empty -> {
                SectionHeader(title = title)
                HomeSectionEmptyState(message = stringResource(R.string.home_section_empty))
            }

            is HomeSectionUiState.Error -> {
                SectionHeader(title = title)
                CatalogueInlineErrorState(
                    onRetry = onRetry,
                    message = homeErrorMessage(state.error),
                )
            }
        }
    }
}

@Composable
private fun TvSection(
    title: String,
    state: HomeSectionUiState<TvShow>,
    onRetry: () -> Unit,
    onTvClick: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            HomeSectionUiState.Loading -> {
                SectionHeader(title = title)
                CatalogueInlineLoadingState()
            }

            is HomeSectionUiState.Success -> {
                ContentRail(
                    title = title,
                    items = state.items,
                    key = { it.id },
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) { show ->
                    PosterCard(
                        title = show.name,
                        posterPath = show.posterPath,
                        year = PresentationFormatting.displayYear(show.firstAirDate),
                        rating = PresentationFormatting.compactRating(show.voteAverage),
                        cardWidth = 140.dp,
                        contentDescription = show.name,
                        onClick = tvPosterClickHandler(show.id, onTvClick),
                    )
                }
            }

            HomeSectionUiState.Empty -> {
                SectionHeader(title = title)
                HomeSectionEmptyState(message = stringResource(R.string.home_section_empty))
            }

            is HomeSectionUiState.Error -> {
                SectionHeader(title = title)
                CatalogueInlineErrorState(
                    onRetry = onRetry,
                    message = homeErrorMessage(state.error),
                )
            }
        }
    }
}

@Composable
private fun HomeSectionEmptyState(
    message: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

internal fun homeErrorMessageRes(error: PresentationError): Int = when (error) {
    PresentationError.MissingConfiguration -> R.string.home_error_missing_configuration
    PresentationError.Network -> R.string.home_error_network
    PresentationError.NotFound -> R.string.home_error_not_found
    is PresentationError.RateLimited -> R.string.home_error_rate_limited
    is PresentationError.Http -> R.string.home_error_http
    PresentationError.Parsing -> R.string.home_error_parsing
}

internal fun homeSectionEmptyMessageRes(): Int = R.string.home_section_empty

internal fun moviePosterClickHandler(movieId: Int, onMovieClick: (Int) -> Unit): (() -> Unit)? =
    if (movieId > 0) ({ onMovieClick(movieId) }) else null

internal fun tvPosterClickHandler(tvId: Int, onTvClick: ((Int) -> Unit)?): (() -> Unit)? =
    if (tvId > 0 && onTvClick != null) ({ onTvClick(tvId) }) else null

@Composable
internal fun homeErrorMessage(error: PresentationError): String = stringResource(homeErrorMessageRes(error))
