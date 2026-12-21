package com.cineflow.app.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cineflow.app.R
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.ui.download.DownloadUiPresentation
import com.cineflow.app.ui.components.common.DetailErrorState
import com.cineflow.app.ui.components.common.DetailLoadingState
import com.cineflow.app.ui.components.common.DetailNotFoundState
import com.cineflow.app.ui.components.common.DetailStateScaffold
import com.cineflow.app.ui.components.watchlist.WatchlistSaveButton
import com.cineflow.app.ui.image.CineFlowTmdbImage
import com.cineflow.app.ui.image.TmdbImageType
import com.cineflow.app.ui.presentation.MovieDetailsUiState
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting
import com.cineflow.app.ui.theme.CineFlowShapes
import com.cineflow.app.ui.theme.CineFlowTheme

/**
 * Cinematic Movie Details UI (M1.5.3).
 * Renders loading, success, not-found, and retryable error states.
 * No repository/ViewModel/networking/playback behavior.
 */
@Composable
fun MovieDetailsPlaceholder(
    uiState: MovieDetailsUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlay: (MoviePlaybackRequest) -> Unit = {},
    onDownload: (MoviePlaybackRequest) -> Unit = {},
    downloadPresentation: DownloadUiPresentation = DownloadUiPresentation.Unavailable,
    onToggleWatchlist: (() -> Unit)? = null,
    isWatchlistSaved: Boolean = false,
    isWatchlistBusy: Boolean = false,
    watchlistError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    when (uiState) {
        is MovieDetailsUiState.Loading -> DetailStateScaffold(
            title = stringResource(R.string.movie_details_placeholder_title),
            backContentDescription = stringResource(R.string.movie_details_back),
            onBack = onBack,
            modifier = modifier,
        ) {
            DetailLoadingState(
                message = stringResource(R.string.movie_details_loading),
                supportingText = stringResource(R.string.movie_details_placeholder_id, uiState.movieId),
            )
        }

        is MovieDetailsUiState.Success -> MovieDetailsSuccessContent(
            details = uiState.details,
            onBack = onBack,
            onPlay = onPlay,
            onDownload = onDownload,
            downloadPresentation = downloadPresentation,
            onToggleWatchlist = onToggleWatchlist,
            isWatchlistSaved = isWatchlistSaved,
            isWatchlistBusy = isWatchlistBusy,
            watchlistError = watchlistError,
            modifier = modifier,
        )

        is MovieDetailsUiState.NotFound -> DetailStateScaffold(
            title = stringResource(R.string.movie_details_placeholder_title),
            backContentDescription = stringResource(R.string.movie_details_back),
            onBack = onBack,
            modifier = modifier,
        ) {
            DetailNotFoundState(
                message = stringResource(R.string.movie_details_not_found),
                supportingText = stringResource(R.string.movie_details_placeholder_id, uiState.movieId),
            )
        }

        is MovieDetailsUiState.Error -> DetailStateScaffold(
            title = stringResource(R.string.movie_details_placeholder_title),
            backContentDescription = stringResource(R.string.movie_details_back),
            onBack = onBack,
            modifier = modifier,
        ) {
            DetailErrorState(
                title = stringResource(R.string.catalogue_error_title),
                message = movieDetailsErrorMessage(uiState.error),
                supportingText = stringResource(R.string.movie_details_placeholder_id, uiState.movieId),
                retryLabel = stringResource(R.string.catalogue_retry),
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun movieDetailsErrorMessage(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration -> stringResource(R.string.home_error_missing_configuration)
    PresentationError.Network -> stringResource(R.string.home_error_network)
    PresentationError.NotFound -> stringResource(R.string.movie_details_not_found)
    is PresentationError.RateLimited -> stringResource(R.string.home_error_rate_limited)
    is PresentationError.Http -> stringResource(R.string.home_error_http)
    PresentationError.Parsing -> stringResource(R.string.home_error_parsing)
}

@Composable
private fun MovieDetailsSuccessContent(
    details: MovieDetails,
    onBack: () -> Unit,
    onPlay: (MoviePlaybackRequest) -> Unit,
    onDownload: (MoviePlaybackRequest) -> Unit,
    downloadPresentation: DownloadUiPresentation,
    onToggleWatchlist: (() -> Unit)?,
    isWatchlistSaved: Boolean,
    isWatchlistBusy: Boolean,
    watchlistError: Boolean,
    modifier: Modifier = Modifier,
) {
    val presentation = details.toPresentation()
    val playbackRequest = MoviePlaybackRequest.from(details)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()),
    ) {
        MovieDetailsBackdropHeader(
            title = presentation.title,
            backdropPath = presentation.backdropPath,
            onBack = onBack,
        )
        MovieDetailsBody(
            presentation = presentation,
            playbackRequest = playbackRequest,
            onPlay = onPlay,
            onDownload = onDownload,
            downloadPresentation = downloadPresentation,
            onToggleWatchlist = onToggleWatchlist,
            isWatchlistSaved = isWatchlistSaved,
            isWatchlistBusy = isWatchlistBusy,
            watchlistError = watchlistError,
        )
    }
}

@Composable
private fun MovieDetailsBackdropHeader(
    title: String,
    backdropPath: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f),
    ) {
        CineFlowTmdbImage(
            imagePath = backdropPath,
            type = TmdbImageType.Backdrop,
            contentDescription = if (backdropPath != null) {
                stringResource(R.string.movie_details_backdrop)
            } else {
                null
            },
            modifier = Modifier.fillMaxSize(),
            aspectRatio = 16f / 9f,
            contentScale = ContentScale.Crop,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.35f),
                            0.4f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.85f),
                        ),
                    ),
                ),
        )
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .padding(8.dp)
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .align(Alignment.TopStart),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = Color.Black.copy(alpha = 0.35f),
                contentColor = Color.White,
            ),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.movie_details_back),
            )
        }
    }
}

@Composable
private fun MovieDetailsBody(
    presentation: MovieDetailsPresentation,
    playbackRequest: MoviePlaybackRequest?,
    onPlay: (MoviePlaybackRequest) -> Unit,
    onDownload: (MoviePlaybackRequest) -> Unit,
    downloadPresentation: DownloadUiPresentation,
    onToggleWatchlist: (() -> Unit)?,
    isWatchlistSaved: Boolean,
    isWatchlistBusy: Boolean,
    watchlistError: Boolean,
    modifier: Modifier = Modifier,
) {
    val runtimeText = PresentationFormatting.runtime(presentation.runtimeMinutes)
    val metadata = visibleMetadataItems(
        releaseYear = presentation.releaseYear,
        runtimeText = runtimeText,
        rating = presentation.rating,
    )

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val wideLayout = maxWidth >= 600.dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (wideLayout) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    MovieDetailsPoster(
                        posterPath = presentation.posterPath,
                        modifier = Modifier.width(160.dp),
                    )
                    MovieDetailsPrimaryInfo(
                        presentation = presentation,
                        metadata = metadata,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    MovieDetailsPoster(
                        posterPath = presentation.posterPath,
                        modifier = Modifier.width(120.dp),
                    )
                    MovieDetailsPrimaryInfo(
                        presentation = presentation,
                        metadata = metadata,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (!presentation.tagline.isNullOrBlank()) {
                Text(
                    text = presentation.tagline,
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            MovieDetailsActions(
                playbackRequest = playbackRequest,
                onPlay = onPlay,
                onDownload = onDownload,
                downloadPresentation = downloadPresentation,
            )

            if (onToggleWatchlist != null) {
                WatchlistSaveButton(
                    isSaved = isWatchlistSaved,
                    isBusy = isWatchlistBusy,
                    onToggle = onToggleWatchlist,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (watchlistError) {
                    Text(
                        text = stringResource(R.string.watchlist_save_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            if (!presentation.overview.isNullOrBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.movie_details_overview),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = presentation.overview,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MovieDetailsPoster(
    posterPath: String?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = CineFlowShapes.medium,
    ) {
        CineFlowTmdbImage(
            imagePath = posterPath,
            type = TmdbImageType.Poster,
            contentDescription = if (posterPath != null) {
                stringResource(R.string.movie_details_poster)
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
            aspectRatio = 2f / 3f,
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun MovieDetailsPrimaryInfo(
    presentation: MovieDetailsPresentation,
    metadata: List<String>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = presentation.title,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )

        if (metadata.isNotEmpty()) {
            Text(
                text = metadata.joinToString(" • "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (shouldShowGenres(presentation.genres)) {
            Text(
                text = presentation.genres.joinToString(" • "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MovieDetailsActions(
    playbackRequest: MoviePlaybackRequest?,
    onPlay: (MoviePlaybackRequest) -> Unit,
    onDownload: (MoviePlaybackRequest) -> Unit,
    downloadPresentation: DownloadUiPresentation,
    modifier: Modifier = Modifier,
) {
    val enabled = playbackRequest != null
    val downloadBusy = when (downloadPresentation) {
        DownloadUiPresentation.Resolving,
        DownloadUiPresentation.Loading,
        is DownloadUiPresentation.QualityOptions,
        is DownloadUiPresentation.DirectMedia,
        is DownloadUiPresentation.Downloading,
        -> true
        else -> false
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { playbackRequest?.let(onPlay) },
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.movie_details_play))
            }
            OutlinedButton(
                onClick = { playbackRequest?.let(onDownload) },
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
            ) {
                Text(text = if (downloadBusy) "Downloading…" else "Download")
            }
        }
        if (!enabled) {
            Text(
                text = stringResource(R.string.movie_details_play_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun MovieDetailsSuccessPreview() {
    CineFlowTheme {
        MovieDetailsPlaceholder(
            uiState = MovieDetailsUiState.Success(
                movieId = 42,
                details = MovieDetails(
                    id = 42,
                    title = "The Odyssey",
                    overview = "A sweeping epic adventure across perilous seas and mythic trials.",
                    posterPath = "/poster.jpg",
                    backdropPath = "/backdrop.jpg",
                    releaseDate = "2026-07-17",
                    runtime = 148,
                    genres = listOf(Genre(12, "Adventure"), Genre(18, "Drama")),
                    tagline = "Every journey demands a return.",
                    voteAverage = 8.4,
                ),
            ),
            onBack = {},
            onRetry = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun MovieDetailsLoadingPreview() {
    CineFlowTheme {
        MovieDetailsPlaceholder(
            uiState = MovieDetailsUiState.Loading(movieId = 7),
            onBack = {},
            onRetry = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun MovieDetailsNotFoundPreview() {
    CineFlowTheme {
        MovieDetailsPlaceholder(
            uiState = MovieDetailsUiState.NotFound(movieId = 404),
            onBack = {},
            onRetry = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun MovieDetailsErrorPreview() {
    CineFlowTheme {
        MovieDetailsPlaceholder(
            uiState = MovieDetailsUiState.Error(
                movieId = 9,
                error = PresentationError.Network,
            ),
            onBack = {},
            onRetry = {},
        )
    }
}
