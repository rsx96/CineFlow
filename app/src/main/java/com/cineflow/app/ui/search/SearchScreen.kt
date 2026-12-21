package com.cineflow.app.ui.search

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.R
import com.cineflow.app.ui.components.catalogue.CatalogueScreenHeader
import com.cineflow.app.ui.components.catalogue.PosterCard
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting
import com.cineflow.app.ui.presentation.SearchCategory
import com.cineflow.app.ui.presentation.SearchUiState
import com.cineflow.app.ui.presentation.SearchViewModel
import com.cineflow.app.ui.theme.CineFlowDimensions
import com.cineflow.app.ui.theme.CineFlowShapes
import com.cineflow.app.ui.theme.CineFlowSpacing

/**
 * Functional Search screen. The [SearchViewModel] is the single source of truth for query,
 * category and results; only callbacks flow down to [SearchContent]. The ViewModel is obtained
 * the same way as Movies/TV Shows, so its state survives detail navigation and tab switches
 * within the same navigation owner.
 */
@Composable
fun SearchScreen(
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = searchViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SearchContent(
        uiState = uiState,
        onQueryChange = viewModel::onQueryChange,
        onSelectCategory = viewModel::selectCategory,
        // Manual retry reuses the ViewModel's existing query behavior; no automatic retry.
        onRetry = { viewModel.onQueryChange(uiState.query) },
        onMovieClick = onMovieClick,
        onTvClick = onTvClick,
        modifier = modifier,
    )
}

@Composable
fun searchViewModel(): SearchViewModel {
    val application = LocalContext.current.applicationContext as CineFlowApplication
    return viewModel(factory = SearchViewModel.factory(application.tmdbRepository))
}

private enum class SearchFullSpanMode {
    PreSearch,
    Loading,
    NoResults,
    Error,
}

@Composable
private fun rememberSearchAnimationsEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

/**
 * Single scrolling grid: header, field, category chips and state messages are full-span items,
 * results are regular cells. This avoids nested scrolling and keeps result state owned solely by
 * the ViewModel.
 */
@Composable
fun SearchContent(
    uiState: SearchUiState,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (SearchCategory) -> Unit,
    onRetry: () -> Unit,
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    // Search-only input hygiene: clear focus first, then explicitly ask the IME to hide.
    // Never touches the query, category or results — those remain owned by the ViewModel.
    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus()
        keyboardController?.hide()
    }
    val error = uiState.error
    val animationsEnabled = rememberSearchAnimationsEnabled()
    val transitionDurationMillis = if (animationsEnabled) 200 else 0

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            CatalogueScreenHeader(
                title = stringResource(R.string.search_placeholder_title),
                subtitle = stringResource(R.string.search_subtitle),
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            SearchTextField(
                query = uiState.query,
                onQueryChange = onQueryChange,
                onSearch = dismissKeyboard,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            SearchCategorySelector(
                category = uiState.category,
                onSelectCategory = onSelectCategory,
            )
        }

        val fullSpanMode = when {
            uiState.isLoading -> SearchFullSpanMode.Loading
            error != null -> SearchFullSpanMode.Error
            uiState.query.isBlank() -> SearchFullSpanMode.PreSearch
            !uiState.hasSearched -> SearchFullSpanMode.Loading
            uiState.isEmpty -> SearchFullSpanMode.NoResults
            else -> null
        }

        if (fullSpanMode != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                AnimatedContent(
                    targetState = fullSpanMode,
                    transitionSpec = {
                        fadeIn(
                            animationSpec = tween(
                                durationMillis = transitionDurationMillis,
                                easing = FastOutSlowInEasing,
                            ),
                        ) togetherWith fadeOut(
                            animationSpec = tween(
                                durationMillis = transitionDurationMillis,
                                easing = FastOutSlowInEasing,
                            ),
                        )
                    },
                    label = "searchFullSpanStateTransition",
                ) { mode ->
                    when (mode) {
                        SearchFullSpanMode.Loading -> SearchLoadingState(
                            message = stringResource(R.string.catalogue_loading),
                        )

                        SearchFullSpanMode.Error -> {
                            val currentError = uiState.error
                            if (currentError != null) {
                                SearchErrorState(
                                    onRetry = onRetry,
                                    title = searchErrorTitle(currentError),
                                    message = searchErrorMessage(currentError),
                                    canRetry = currentError.isRetryable,
                                )
                            }
                        }

                        SearchFullSpanMode.PreSearch -> SearchPreSearchState()

                        SearchFullSpanMode.NoResults -> SearchNoResultsState()
                    }
                }
            }
        } else {
            when (uiState.category) {
                SearchCategory.Movies -> items(items = uiState.movieResults, key = { it.id }) { movie ->
                    PosterCard(
                        title = movie.title,
                        posterPath = movie.posterPath,
                        year = PresentationFormatting.displayYear(movie.releaseDate),
                        rating = PresentationFormatting.compactRating(movie.voteAverage),
                        cardWidth = null,
                        contentDescription = movie.title,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = if (movie.id > 0) ({ dismissKeyboard(); onMovieClick(movie.id) }) else null,
                    )
                }

                SearchCategory.TvShows -> items(items = uiState.tvResults, key = { it.id }) { show ->
                    PosterCard(
                        title = show.name,
                        posterPath = show.posterPath,
                        year = PresentationFormatting.displayYear(show.firstAirDate),
                        rating = PresentationFormatting.compactRating(show.voteAverage),
                        cardWidth = null,
                        contentDescription = show.name,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = if (show.id > 0) ({ dismissKeyboard(); onTvClick(show.id) }) else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchTextField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        label = { Text(stringResource(R.string.search_field_label)) },
        singleLine = true,
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
            )
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.sizeIn(
                        minWidth = CineFlowDimensions.minTouchTarget,
                        minHeight = CineFlowDimensions.minTouchTarget,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.search_clear_query),
                    )
                }
            }
        },
        shape = CineFlowShapes.large,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedTextColor = MaterialTheme.colorScheme.onBackground,
            unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.35f),
            unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.20f),
        ),
        modifier = modifier,
    )
}

@Composable
private fun SearchCategorySelector(
    category: SearchCategory,
    onSelectCategory: (SearchCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CineFlowSpacing.sm),
    ) {
        SearchCategoryChip(
            label = stringResource(R.string.nav_movies),
            selected = category == SearchCategory.Movies,
            onClick = { onSelectCategory(SearchCategory.Movies) },
        )
        SearchCategoryChip(
            label = stringResource(R.string.nav_tv_shows),
            selected = category == SearchCategory.TvShows,
            onClick = { onSelectCategory(SearchCategory.TvShows) },
        )
    }
}

@Composable
private fun SearchCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier.semantics { this.selected = selected },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
            selectedLabelColor = MaterialTheme.colorScheme.onBackground,
        ),
    )
}

@Composable
private fun searchErrorTitle(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration ->
        stringResource(R.string.search_error_missing_configuration_title)
    else -> stringResource(R.string.catalogue_error_title)
}

@Composable
private fun searchErrorMessage(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration ->
        stringResource(R.string.search_error_missing_configuration)
    PresentationError.Network -> stringResource(R.string.search_error_network)
    PresentationError.NotFound, is PresentationError.RateLimited, is PresentationError.Http,
    PresentationError.Parsing -> stringResource(R.string.catalogue_error_message)
}

@Composable
private fun SearchStateIcon(
    imageVector: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier = Modifier
            .size(72.dp)
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun SearchPreSearchState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CineFlowSpacing.lg, vertical = CineFlowSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.md),
    ) {
        SearchStateIcon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
        )
        Text(
            text = stringResource(R.string.search_empty_query_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.search_empty_query_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SearchNoResultsState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CineFlowSpacing.lg, vertical = CineFlowSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.md),
    ) {
        SearchStateIcon(
            imageVector = Icons.Outlined.SearchOff,
            contentDescription = null,
        )
        Text(
            text = stringResource(R.string.search_no_results_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.search_no_results_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SearchLoadingState(
    message: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CineFlowSpacing.lg, vertical = CineFlowSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.md),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(40.dp),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SearchErrorState(
    onRetry: () -> Unit,
    title: String,
    message: String,
    canRetry: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CineFlowSpacing.lg, vertical = CineFlowSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.sm),
    ) {
        SearchStateIcon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (canRetry) {
            Button(
                onClick = onRetry,
                modifier = Modifier
                    .padding(top = CineFlowSpacing.sm)
                    .sizeIn(
                        minWidth = CineFlowDimensions.minTouchTarget,
                        minHeight = CineFlowDimensions.minTouchTarget,
                    ),
            ) {
                Text(stringResource(R.string.catalogue_retry))
            }
        }
    }
}
