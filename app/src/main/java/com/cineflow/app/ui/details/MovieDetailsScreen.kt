package com.cineflow.app.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.data.watchlist.WatchlistResult
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.ui.download.DownloadDialog
import com.cineflow.app.ui.download.DownloadUiPresentation
import com.cineflow.app.ui.download.movieDownloadKey
import com.cineflow.app.ui.presentation.MovieDetailsUiState
import com.cineflow.app.ui.presentation.MovieDetailsViewModel
import com.cineflow.app.ui.presentation.WatchlistViewModel
import com.cineflow.app.ui.watchlist.savedMovie
import kotlinx.coroutines.launch

/**
 * Route-level Movie Details destination boundary.
 * Obtains the dedicated ViewModel for [movieId] and renders the Movie Details UI.
 * Download starts here through the app-scoped owner; the player is never opened for it.
 */
@Composable
fun MovieDetailsScreen(
    movieId: Int,
    onBack: () -> Unit,
    onPlay: (MoviePlaybackRequest) -> Unit,
    onDownload: (MoviePlaybackRequest) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MovieDetailsViewModel = movieDetailsViewModel(movieId),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val app = LocalContext.current.applicationContext as CineFlowApplication
    val watchlistViewModel: WatchlistViewModel = viewModel(
        factory = WatchlistViewModel.factory(app.watchlistRepository),
    )
    val savedItem by watchlistViewModel
        .savedItem(SavedContentType.MOVIE, movieId)
        .collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    var saveBusy by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }

    val downloadCoordinator = app.downloadLaunchCoordinator
    val downloadKey = movieDownloadKey(movieId)
    val downloadStates by downloadCoordinator.presentations.collectAsStateWithLifecycle()
    val downloadPresentation = downloadStates[downloadKey] ?: DownloadUiPresentation.Unavailable
    var showDownloadDialog by remember { mutableStateOf(false) }

    val toggleWatchlist = {
        val details = (uiState as? MovieDetailsUiState.Success)?.details
        if (!saveBusy && details != null) {
            saveBusy = true
            scope.launch {
                val result = if (savedItem != null) {
                    watchlistViewModel.remove(SavedContentType.MOVIE, movieId)
                } else {
                    watchlistViewModel.add(savedMovie(details, System.currentTimeMillis()))
                }
                saveFailed = result is WatchlistResult.Failure
                saveBusy = false
            }
        }
    }

    MovieDetailsPlaceholder(
        uiState = uiState,
        onBack = onBack,
        onRetry = viewModel::retry,
        onPlay = onPlay,
        onDownload = { request ->
            showDownloadDialog = true
            onDownload(request)
        },
        downloadPresentation = downloadPresentation,
        onToggleWatchlist = toggleWatchlist,
        isWatchlistSaved = savedItem != null,
        isWatchlistBusy = saveBusy,
        watchlistError = saveFailed,
        modifier = modifier,
    )

    if (showDownloadDialog && downloadPresentation != DownloadUiPresentation.Unavailable) {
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
private fun movieDetailsViewModel(movieId: Int): MovieDetailsViewModel {
    val app = LocalContext.current.applicationContext as CineFlowApplication
    return viewModel(
        key = "movie-details-$movieId",
        factory = MovieDetailsViewModel.factory(
            repository = app.tmdbRepository,
            movieId = movieId,
        ),
    )
}
