package com.cineflow.app.ui.details

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.R
import com.cineflow.app.data.watchlist.WatchlistResult
import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.Season
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.ui.download.DownloadDialog
import com.cineflow.app.ui.download.DownloadUiPresentation
import com.cineflow.app.ui.download.episodeDownloadKey
import com.cineflow.app.ui.components.common.DetailErrorState
import com.cineflow.app.ui.components.common.DetailLoadingState
import com.cineflow.app.ui.components.common.DetailNotFoundState
import com.cineflow.app.ui.components.common.DetailStateScaffold
import com.cineflow.app.ui.components.watchlist.WatchlistSaveButton
import com.cineflow.app.ui.image.CineFlowTmdbImage
import com.cineflow.app.ui.image.TmdbImageType
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.TvDetailsUiState
import com.cineflow.app.ui.presentation.TvDetailsViewModel
import com.cineflow.app.ui.presentation.TvSeasonUiState
import com.cineflow.app.ui.presentation.isSelectableSeason
import com.cineflow.app.ui.presentation.PresentationFormatting
import com.cineflow.app.ui.presentation.WatchlistViewModel
import com.cineflow.app.ui.presentation.seasonDisplayName
import com.cineflow.app.ui.watchlist.savedTvShow
import com.cineflow.app.ui.theme.CineFlowShapes
import kotlinx.coroutines.launch

/**
 * Route-level TV Details destination boundary (M1.6.5).
 * Obtains the dedicated ViewModel for [tvId] and renders cinematic TV details
 * with season selection, episode presentation, and episode handoff selection.
 * Preserves M1.6.2 show-level data flow. No player screen/navigation or playback.
 */
@Composable
fun TvDetailsPlaceholderScreen(
    tvId: Int,
    onBack: () -> Unit,
    onPlayEpisode: (SelectedEpisode) -> Unit,
    onDownloadEpisode: (SelectedEpisode) -> Unit,
    modifier: Modifier = Modifier,
    playerOpen: Boolean = false,
    viewModel: TvDetailsViewModel = tvDetailsViewModel(tvId),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedSeasonNumber by viewModel.selectedSeasonNumber.collectAsStateWithLifecycle()
    val seasonUiState by viewModel.seasonUiState.collectAsStateWithLifecycle()
    val selectedEpisodeHandoff by viewModel.selectedEpisodeHandoff.collectAsStateWithLifecycle()

    val app = LocalContext.current.applicationContext as CineFlowApplication
    val downloadCoordinator = app.downloadLaunchCoordinator
    val downloadKey = selectedEpisodeHandoff?.let {
        episodeDownloadKey(it.tvShowId, it.seasonNumber, it.episodeNumber)
    }
    val downloadStates by downloadCoordinator.presentations.collectAsStateWithLifecycle()
    val downloadPresentation = downloadKey?.let { downloadStates[it] } ?: DownloadUiPresentation.Unavailable
    var showDownloadDialog by remember { mutableStateOf(false) }
    val watchlistViewModel: WatchlistViewModel = viewModel(
        factory = WatchlistViewModel.factory(app.watchlistRepository),
    )
    val savedItem by watchlistViewModel
        .savedItem(SavedContentType.TV, tvId)
        .collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var saveBusy by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val toggleWatchlist = {
        val details = (uiState as? TvDetailsUiState.Success)?.details
        if (!saveBusy && details != null) {
            saveBusy = true
            scope.launch {
                val result = if (savedItem != null) {
                    watchlistViewModel.remove(SavedContentType.TV, tvId)
                } else {
                    watchlistViewModel.add(savedTvShow(details, System.currentTimeMillis()))
                }
                saveFailed = result is WatchlistResult.Failure
                saveBusy = false
            }
        }
    }

    TvDetailsContent(
        uiState = uiState,
        seasonUiState = seasonUiState,
        selectedSeasonNumber = selectedSeasonNumber,
        selectedEpisodeHandoff = selectedEpisodeHandoff,
        playerOpen = playerOpen,
        onBack = onBack,
        onRetry = viewModel::retry,
        onSelectSeason = viewModel::selectSeason,
        onRetrySeason = viewModel::retrySeason,
        onSelectEpisode = viewModel::selectEpisode,
        onPlayEpisode = onPlayEpisode,
        onDownloadEpisode = { episode ->
            showDownloadDialog = true
            onDownloadEpisode(episode)
        },
        downloadPresentation = downloadPresentation,
        onToggleWatchlist = toggleWatchlist,
        isWatchlistSaved = savedItem != null,
        isWatchlistBusy = saveBusy,
        watchlistError = saveFailed,
        modifier = modifier,
    )

    if (showDownloadDialog && downloadKey != null &&
        downloadPresentation != DownloadUiPresentation.Unavailable
    ) {
        DownloadDialog(
            presentation = downloadPresentation,
            onSelectQuality = { index -> downloadCoordinator.selectVariant(downloadKey, index) },
            onConfirmDirectMedia = { downloadCoordinator.confirmDirectMedia(downloadKey) },
            onCancel = { downloadCoordinator.cancel(downloadKey) },
            onDismiss = {
                showDownloadDialog = false
                downloadCoordinator.dismiss(downloadKey)
            },
        )
    }
}

@Composable
private fun tvDetailsViewModel(tvId: Int): TvDetailsViewModel {
    val app = LocalContext.current.applicationContext as CineFlowApplication
    return viewModel(
        key = "tv-details-$tvId",
        factory = TvDetailsViewModel.factory(
            repository = app.tmdbRepository,
            tvId = tvId,
        ),
    )
}

@Composable
fun TvDetailsContent(
    uiState: TvDetailsUiState,
    seasonUiState: TvSeasonUiState,
    selectedSeasonNumber: Int?,
    selectedEpisodeHandoff: SelectedEpisode?,
    playerOpen: Boolean = false,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onRetrySeason: () -> Unit,
    onSelectEpisode: (Episode) -> Unit,
    onPlayEpisode: (SelectedEpisode) -> Unit = {},
    onDownloadEpisode: (SelectedEpisode) -> Unit = {},
    downloadPresentation: DownloadUiPresentation = DownloadUiPresentation.Unavailable,
    onToggleWatchlist: (() -> Unit)? = null,
    isWatchlistSaved: Boolean = false,
    isWatchlistBusy: Boolean = false,
    watchlistError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    when (uiState) {
        is TvDetailsUiState.Loading -> DetailStateScaffold(
            title = stringResource(R.string.tv_details_placeholder_title),
            backContentDescription = stringResource(R.string.tv_details_back),
            onBack = onBack,
            modifier = modifier,
        ) {
            DetailLoadingState(message = stringResource(R.string.tv_details_loading))
        }

        is TvDetailsUiState.Success -> TvDetailsSuccessContent(
            details = uiState.details,
            seasonUiState = seasonUiState,
            selectedSeasonNumber = selectedSeasonNumber,
            selectedEpisodeHandoff = selectedEpisodeHandoff,
            playerOpen = playerOpen,
            onBack = onBack,
            onSelectSeason = onSelectSeason,
            onRetrySeason = onRetrySeason,
            onSelectEpisode = onSelectEpisode,
            onPlayEpisode = onPlayEpisode,
            onDownloadEpisode = onDownloadEpisode,
            downloadPresentation = downloadPresentation,
            onToggleWatchlist = onToggleWatchlist,
            isWatchlistSaved = isWatchlistSaved,
            isWatchlistBusy = isWatchlistBusy,
            watchlistError = watchlistError,
            modifier = modifier,
        )

        is TvDetailsUiState.NotFound -> DetailStateScaffold(
            title = stringResource(R.string.tv_details_placeholder_title),
            backContentDescription = stringResource(R.string.tv_details_back),
            onBack = onBack,
            modifier = modifier,
        ) {
            DetailNotFoundState(message = stringResource(R.string.tv_details_not_found))
        }

        is TvDetailsUiState.Error -> DetailStateScaffold(
            title = stringResource(R.string.tv_details_placeholder_title),
            backContentDescription = stringResource(R.string.tv_details_back),
            onBack = onBack,
            modifier = modifier,
        ) {
            DetailErrorState(
                title = stringResource(R.string.catalogue_error_title),
                message = tvDetailsErrorMessage(uiState.error),
                retryLabel = stringResource(R.string.catalogue_retry),
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun tvDetailsErrorMessage(error: PresentationError): String = when (error) {
    PresentationError.MissingConfiguration -> stringResource(R.string.home_error_missing_configuration)
    PresentationError.Network -> stringResource(R.string.home_error_network)
    PresentationError.NotFound -> stringResource(R.string.tv_details_not_found)
    is PresentationError.RateLimited -> stringResource(R.string.home_error_rate_limited)
    is PresentationError.Http -> stringResource(R.string.home_error_http)
    PresentationError.Parsing -> stringResource(R.string.home_error_parsing)
}

@Composable
private fun TvDetailsSuccessContent(
    details: TvShowDetails,
    seasonUiState: TvSeasonUiState,
    selectedSeasonNumber: Int?,
    selectedEpisodeHandoff: SelectedEpisode?,
    playerOpen: Boolean,
    onBack: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onRetrySeason: () -> Unit,
    onSelectEpisode: (Episode) -> Unit,
    onPlayEpisode: (SelectedEpisode) -> Unit,
    onDownloadEpisode: (SelectedEpisode) -> Unit,
    downloadPresentation: DownloadUiPresentation,
    onToggleWatchlist: (() -> Unit)?,
    isWatchlistSaved: Boolean,
    isWatchlistBusy: Boolean,
    watchlistError: Boolean,
    modifier: Modifier = Modifier,
) {
    val presentation = details.toPresentation()
    var overviewExpanded by remember(details.id) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // Single source of truth for the selected episode: the existing ViewModel handoff, guarded
    // against a season that no longer matches the displayed season. No duplicate UI selection.
    val activeHandoff = selectedEpisodeHandoff?.takeIf {
        isHandoffActiveForSeason(it, selectedSeasonNumber, seasonUiState.seasonNumber)
    }
    // While the player route is open the TV screen stays composed underneath it. Do not imply that
    // the selected episode is currently playing by leaving the Play bar visible in that state.
    val showStickyBar = shouldShowStickyPlayBar(playerOpen, activeHandoff != null)

    // A season change rebuilds the episode list; reset the scroll offset so the new season is
    // presented from the top instead of inheriting the previous season's scroll position.
    LaunchedEffect(selectedSeasonNumber) {
        if (selectedSeasonNumber != null) listState.scrollToItem(0)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wideLayout = maxWidth >= 600.dp
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // Reserve space only while the sticky bar is actually rendered.
                contentPadding = PaddingValues(
                    bottom = if (showStickyBar) 96.dp else 16.dp,
                ),
            ) {
                item(key = "tv-backdrop") {
                    TvDetailsBackdropHeader(
                        backdropPath = presentation.backdropPath,
                        onBack = onBack,
                    )
                }
                item(key = "tv-identity") {
                    TvDetailsIdentity(
                        presentation = presentation,
                        wideLayout = wideLayout,
                        overviewExpanded = overviewExpanded,
                        onToggleOverview = { overviewExpanded = !overviewExpanded },
                    )
                }
                if (onToggleWatchlist != null) {
                    item(key = "tv-watchlist") {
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
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                item(key = "tv-season-selector") {
                    TvSeasonSelectorSection(
                        seasons = details.seasons,
                        selectedSeasonNumber = selectedSeasonNumber,
                        onSelectSeason = onSelectSeason,
                    )
                }
                tvSeasonEpisodes(
                    seasonUiState = seasonUiState,
                    activeSelectedEpisode = activeHandoff,
                    onRetrySeason = onRetrySeason,
                    onSelectEpisode = onSelectEpisode,
                )
            }
        }

        // Sticky action bar. System-bar insets are already applied by the parent Scaffold, so no
        // extra navigation-bar padding is added here (avoids double padding on the S9).
        if (showStickyBar) {
            activeHandoff?.let { handoff ->
                TvSelectedEpisodeStickyBar(
                    episode = handoff,
                    onPlay = { onPlayEpisode(handoff) },
                    onDownload = { onDownloadEpisode(handoff) },
                    downloadPresentation = downloadPresentation,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@Composable
private fun TvSelectedEpisodeStickyBar(
    episode: SelectedEpisode,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    downloadPresentation: DownloadUiPresentation,
    modifier: Modifier = Modifier,
) {
    val downloadBusy = when (downloadPresentation) {
        DownloadUiPresentation.Resolving,
        DownloadUiPresentation.Loading,
        is DownloadUiPresentation.QualityOptions,
        is DownloadUiPresentation.DirectMedia,
        is DownloadUiPresentation.Downloading,
        -> true
        else -> false
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selectedEpisodeBadge(episode),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = episode.episodeTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onPlay,
                modifier = Modifier.sizeIn(minWidth = 96.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.tv_details_play))
            }
            OutlinedButton(
                onClick = onDownload,
                modifier = Modifier.sizeIn(minWidth = 96.dp, minHeight = 48.dp),
            ) {
                Text(text = if (downloadBusy) "Downloading…" else "Download")
            }
        }
    }
}

@Composable
private fun TvDetailsBackdropHeader(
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
                stringResource(R.string.tv_details_backdrop)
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
                contentDescription = stringResource(R.string.tv_details_back),
            )
        }
    }
}

@Composable
private fun TvDetailsIdentity(
    presentation: TvDetailsPresentation,
    wideLayout: Boolean,
    overviewExpanded: Boolean,
    onToggleOverview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val supporting = presentation.toSupportingMetadata()
    val episodeRuntimeText = PresentationFormatting.runtime(supporting.episodeRuntimeMinutes)
    // Rating gets its own highlighted line below; the metadata line carries the air-date range.
    val metadata = visibleTvMetadataItems(
        firstAirYear = formatTvShowYears(
            presentation.firstAirYear,
            presentation.lastAirDate,
            presentation.inProduction,
        ),
        rating = null,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            TvDetailsPoster(
                posterPath = presentation.posterPath,
                modifier = Modifier.width(if (wideLayout) 168.dp else 112.dp),
            )
            TvDetailsPrimaryInfo(
                presentation = presentation,
                metadata = metadata,
                modifier = Modifier.weight(1f),
            )
        }

        if (shouldShowTvTagline(presentation.tagline)) {
            Text(
                text = presentation.tagline.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (hasAnyTvSupportingMetadata(supporting)) {
            TvDetailsSupportingMetadata(
                metadata = supporting,
                episodeRuntimeText = episodeRuntimeText,
            )
        }

        if (shouldShowTvOverview(presentation.overview)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.tv_details_overview),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = presentation.overview.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (overviewExpanded) Int.MAX_VALUE else TV_OVERVIEW_COLLAPSED_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                if (shouldShowOverviewReadMore(presentation.overview)) {
                    TextButton(
                        onClick = onToggleOverview,
                        modifier = Modifier.sizeIn(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (overviewExpanded) R.string.tv_details_read_less else R.string.tv_details_read_more,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvDetailsPoster(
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
                stringResource(R.string.tv_details_poster)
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
private fun TvDetailsPrimaryInfo(
    presentation: TvDetailsPresentation,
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

        presentation.rating?.let { rating ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = Color(0xFFFFC107),
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = rating,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        if (metadata.isNotEmpty()) {
            Text(
                text = metadata.joinToString(" • "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (shouldShowTvGenres(presentation.genres)) {
            Text(
                text = presentation.genres.joinToString(" • "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TvDetailsSupportingMetadata(
    metadata: TvSupportingMetadata,
    episodeRuntimeText: String?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        metadata.seasons?.let { MetaChip(stringResource(R.string.tv_details_seasons, it)) }
        metadata.episodes?.let { MetaChip(stringResource(R.string.tv_details_episodes, it)) }
        metadata.status?.takeIf { it.isNotBlank() }?.let { MetaChip(stringResource(R.string.tv_details_status, it)) }
        episodeRuntimeText?.let { MetaChip(stringResource(R.string.tv_details_episode_runtime, it)) }
    }
}

@Composable
private fun MetaChip(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = CineFlowShapes.small,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun TvSeasonSelectorSection(
    seasons: List<Season>,
    selectedSeasonNumber: Int?,
    onSelectSeason: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // isSelectableSeason only requires a non-null season number, so TMDB season 0 (Specials)
    // remains selectable whenever it is supplied.
    val selectableSeasons = seasons.filter(::isSelectableSeason)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.tv_details_season_selector),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )

        if (selectableSeasons.isEmpty()) {
            Text(
                text = stringResource(R.string.tv_details_no_seasons),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        TvSeasonDropdown(
            seasons = selectableSeasons,
            selectedSeasonNumber = selectedSeasonNumber,
            onSelectSeason = onSelectSeason,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TvSeasonDropdown(
    seasons: List<Season>,
    selectedSeasonNumber: Int?,
    onSelectSeason: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSheet by remember { mutableStateOf(false) }
    val selectedSeason = seasons.firstOrNull { it.seasonNumber == selectedSeasonNumber }
    val selectedLabel = selectedSeason?.let(::seasonDisplayName)
        ?: stringResource(R.string.tv_details_season_selector)

    // Neutral outlined control (the red primary colour is reserved for the Play action).
    OutlinedButton(
        onClick = { showSheet = true },
        modifier = modifier
            .fillMaxWidth()
            .sizeIn(minHeight = 48.dp),
    ) {
        Text(
            text = selectedLabel,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Filled.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            // Keeps the sheet clear of status/navigation bars and gesture areas.
            contentWindowInsets = { WindowInsets.safeDrawing },
        ) {
            Text(
                text = stringResource(R.string.tv_details_choose_season),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn {
                items(items = seasons, key = { "sheet-season-${it.seasonNumber ?: it.id}" }) { season ->
                    val seasonNumber = season.seasonNumber ?: return@items
                    val selected = seasonNumber == selectedSeasonNumber
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // Season 0 is included whenever TMDB supplies it; the ViewModel
                                    // keeps its own validation and generation guards.
                                    onSelectSeason(seasonNumber)
                                    showSheet = false
                                }
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else Color.Transparent,
                                )
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = seasonSheetLabel(season),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val count = season.episodeCount
                                if (count != null && count > 0) {
                                    Text(
                                        text = stringResource(R.string.tv_details_episodes, count),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/**
 * Episode content as items of the single screen-level LazyColumn: no nested scroll container,
 * stable keys, and a scroll reset driven by the selected season in [TvDetailsSuccessContent].
 */
private fun LazyListScope.tvSeasonEpisodes(
    seasonUiState: TvSeasonUiState,
    activeSelectedEpisode: SelectedEpisode?,
    onRetrySeason: () -> Unit,
    onSelectEpisode: (Episode) -> Unit,
) {
    when (seasonUiState) {
        TvSeasonUiState.None -> Unit

        is TvSeasonUiState.Loading -> item(key = "episodes-loading") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                )
                Text(
                    text = stringResource(R.string.tv_details_episodes_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        is TvSeasonUiState.Success -> {
            items(
                items = seasonUiState.episodes,
                key = { "episode-${tvEpisodeStableKey(it)}" },
            ) { episode ->
                val isSelected = activeSelectedEpisode != null &&
                    activeSelectedEpisode.episodeId == episode.id &&
                    episode.id > 0
                EpisodeRow(
                    episode = episode,
                    selected = isSelected,
                    onSelect = { onSelectEpisode(episode) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        is TvSeasonUiState.Empty -> item(key = "episodes-empty") {
            Text(
                text = stringResource(R.string.tv_details_no_episodes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }

        is TvSeasonUiState.Error -> item(key = "episodes-error") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tvDetailsErrorMessage(seasonUiState.error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (seasonUiState.error.isRetryable) {
                    Button(
                        onClick = onRetrySeason,
                        modifier = Modifier.sizeIn(minHeight = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.catalogue_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: Episode,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val presentation = episode.toPresentation()
    // Independent per-episode state; keys match the lazy-list keys.
    var descriptionExpanded by remember(episode.id) { mutableStateOf(false) }
    var hasVisualOverflow by remember(episode.id) { mutableStateOf(false) }
    val episodeNumberText = formatTvEpisodeNumber(presentation.episodeNumber)
    val titleText = presentation.title ?: stringResource(R.string.tv_details_episode_number_fallback)
    val meta = episodeMetadataItems(presentation.runtimeText, presentation.airDate, presentation.rating)
    val overview = presentation.overview

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .sizeIn(minHeight = 64.dp)
            .semantics { this.selected = selected },
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        shape = CineFlowShapes.medium,
    ) {
        Column(modifier = Modifier.animateContentSize()) {
            // Only this top row selects the episode; the description action below is separate.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .clickable(
                        onClick = onSelect,
                        role = Role.Button,
                        onClickLabel = titleText,
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // 16:9 is preserved; selection is shown as a checkmark on the still so the title
                // gets the full remaining width instead of competing with an inline label.
                Box(modifier = Modifier.width(112.dp)) {
                    CineFlowTmdbImage(
                        imagePath = presentation.stillPath,
                        type = TmdbImageType.EpisodeStill,
                        contentDescription = if (presentation.stillPath != null) {
                            stringResource(R.string.tv_details_episode_still)
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        aspectRatio = 16f / 9f,
                        contentScale = ContentScale.Crop,
                    )
                    if (selected) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(22.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = stringResource(R.string.tv_details_episode_selected_label),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(3.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (episodeNumberText != null) {
                            Text(
                                text = episodeNumberText,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (selected) {
                        Text(
                            text = stringResource(R.string.tv_details_episode_selected_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (overview != null) {
                // Full card width below the thumbnail row; not part of the selection click area.
                Column(modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (descriptionExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { result ->
                            if (!descriptionExpanded) hasVisualOverflow = result.hasVisualOverflow
                        },
                    )
                    if (hasVisualOverflow || descriptionExpanded) {
                        TextButton(
                            onClick = { descriptionExpanded = !descriptionExpanded },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                            modifier = Modifier.sizeIn(minHeight = 40.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (descriptionExpanded) R.string.tv_details_read_less else R.string.tv_details_read_more,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
