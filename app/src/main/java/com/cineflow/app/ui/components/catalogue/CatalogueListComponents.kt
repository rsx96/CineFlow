package com.cineflow.app.ui.components.catalogue

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cineflow.app.R
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.theme.CineFlowDimensions
import com.cineflow.app.ui.theme.CineFlowSpacing

/** Shared catalogue screen header. Callers supply their own title/subtitle strings. */
@Composable
fun CatalogueScreenHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.xs),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Shared horizontally scrolling genre filter. Selection state and callbacks remain owned by each
 * screen; [allGenresLabel] lets Movies and TV Shows keep their own "All" wording.
 */
@Composable
fun CatalogueGenreSelector(
    genres: List<Genre>,
    selectedGenreId: Int?,
    onSelectGenre: (Int?) -> Unit,
    allGenresLabel: String,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val background = MaterialTheme.colorScheme.background
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(CineFlowSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CatalogueGenreChip(
                label = allGenresLabel,
                selected = selectedGenreId == null,
                onClick = { onSelectGenre(null) },
            )
            genres.forEach { genre ->
                CatalogueGenreChip(
                    label = genre.name,
                    selected = selectedGenreId == genre.id,
                    onClick = { onSelectGenre(genre.id) },
                )
            }
        }

        if (scrollState.canScrollBackward) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(CineFlowSpacing.lg)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(background, Color.Transparent),
                        ),
                    ),
            )
        }
        if (scrollState.canScrollForward) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(CineFlowSpacing.lg)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, background),
                        ),
                    ),
            )
        }
    }
}

@Composable
private fun CatalogueGenreChip(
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

/**
 * Shared pagination footer. Loading/end-of-list/retry branching is identical for Movies and TV
 * Shows; the screen-specific error message mapper and load-more label are supplied by the caller.
 * Repository/ViewModel state ownership is unchanged.
 */
@Composable
fun CataloguePaginationFooter(
    isLoadingMore: Boolean,
    appendError: PresentationError?,
    canLoadMore: Boolean,
    appendErrorMessage: @Composable (PresentationError) -> String,
    loadMoreLabel: String,
    onLoadMore: () -> Unit,
    onRetryAppend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = CineFlowSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.sm),
    ) {
        when {
            isLoadingMore -> {
                CatalogueInlineLoadingState(message = stringResource(R.string.catalogue_loading))
            }

            appendError != null -> {
                CatalogueInlineErrorState(
                    onRetry = onRetryAppend,
                    message = appendErrorMessage(appendError),
                    canRetry = appendError.isRetryable,
                )
            }

            canLoadMore -> {
                Button(
                    onClick = onLoadMore,
                    modifier = Modifier.sizeIn(minHeight = CineFlowDimensions.minTouchTarget),
                ) {
                    Text(loadMoreLabel)
                }
            }
        }
        Spacer(modifier = Modifier.height(CineFlowSpacing.sm))
    }
}
