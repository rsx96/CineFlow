package com.cineflow.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.cineflow.app.R
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.navigation.CineFlowDestination
import com.cineflow.app.playback.model.toPlaybackRequest
import com.cineflow.app.ui.details.MovieDetailsScreen
import com.cineflow.app.ui.details.TvDetailsPlaceholderScreen
import com.cineflow.app.ui.downloads.DownloadsScreen
import com.cineflow.app.ui.home.HomeScreen
import com.cineflow.app.ui.home.HomeSearchEntry
import com.cineflow.app.ui.theme.CineFlowSpacing
import com.cineflow.app.ui.debug.DebugHarnessTopBarAction
import com.cineflow.app.ui.movies.MoviesScreen
import com.cineflow.app.ui.navigation.MovieDetailsRoute
import com.cineflow.app.ui.navigation.PlayerOrigin
import com.cineflow.app.ui.navigation.PlayerRoute
import com.cineflow.app.ui.navigation.TvDetailsRoute
import com.cineflow.app.ui.navigation.LocalPlaybackRoute
import com.cineflow.app.ui.navigation.backFromLocalPlayer
import com.cineflow.app.ui.navigation.backFromMovieDetails
import com.cineflow.app.ui.navigation.backFromPlayer
import com.cineflow.app.ui.navigation.openLocalPlayer
import com.cineflow.app.ui.navigation.backFromTvDetails
import com.cineflow.app.ui.navigation.openMovieDetails
import com.cineflow.app.ui.navigation.openPlayer
import com.cineflow.app.ui.navigation.openTvDetails
import com.cineflow.app.ui.player.LocalPlayerScreen
import com.cineflow.app.ui.player.PlayerPlaceholderScreen
import com.cineflow.app.ui.search.SearchScreen
import com.cineflow.app.ui.tv.TvShowsScreen
import com.cineflow.app.ui.watchlist.WatchlistScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CineFlowApp() {
    val appContext = LocalContext.current.applicationContext
    val downloadCoordinator = (appContext as CineFlowApplication).downloadLaunchCoordinator

    var selectedDestination by rememberSaveable { mutableStateOf(CineFlowDestination.Home) }
    var movieDetailMovieId by rememberSaveable { mutableStateOf<Int?>(null) }
    var movieDetailOrigin by rememberSaveable { mutableStateOf<CineFlowDestination?>(null) }
    var tvDetailTvId by rememberSaveable { mutableStateOf<Int?>(null) }
    var tvDetailOrigin by rememberSaveable { mutableStateOf<CineFlowDestination?>(null) }
    var playerRoute by remember { mutableStateOf<PlayerRoute?>(null) }
    var localPlayerRoute by remember { mutableStateOf<LocalPlaybackRoute?>(null) }

    val movieDetailRoute = movieDetailMovieId?.let { id ->
        movieDetailOrigin?.let { origin -> MovieDetailsRoute(movieId = id, origin = origin) }
    }
    val tvDetailRoute = tvDetailTvId?.let { id ->
        tvDetailOrigin?.let { origin -> TvDetailsRoute(tvId = id, origin = origin) }
    }

    val onOpenMovie: (Int, CineFlowDestination) -> Unit = { movieId, origin ->
        openMovieDetails(movieId = movieId, origin = origin)?.let { route ->
            playerRoute = null
            tvDetailTvId = null
            tvDetailOrigin = null
            movieDetailMovieId = route.movieId
            movieDetailOrigin = route.origin
        }
    }
    val onOpenTv: (Int, CineFlowDestination) -> Unit = { tvId, origin ->
        openTvDetails(tvId = tvId, origin = origin)?.let { route ->
            playerRoute = null
            movieDetailMovieId = null
            movieDetailOrigin = null
            tvDetailTvId = route.tvId
            tvDetailOrigin = route.origin
        }
    }
    val onOpenMoviePlayer: (com.cineflow.app.playback.model.MoviePlaybackRequest) -> Unit = { request ->
        movieDetailRoute?.let { originRoute ->
            openPlayer(request.toPlaybackRequest(), PlayerOrigin.Movie(originRoute))?.let { route ->
                localPlayerRoute = null
                playerRoute = route
            }
        }
    }
    val onOpenTvPlayer: (com.cineflow.app.playback.model.SelectedEpisode) -> Unit = { episode ->
        tvDetailRoute?.let { originRoute ->
            openPlayer(episode.toPlaybackRequest(), PlayerOrigin.Tv(originRoute))?.let { route ->
                localPlayerRoute = null
                playerRoute = route
            }
        }
    }
    val onDownloadMovie: (com.cineflow.app.playback.model.MoviePlaybackRequest) -> Unit = { request ->
        downloadCoordinator.start(request.toPlaybackRequest())
    }
    val onDownloadEpisode: (com.cineflow.app.playback.model.SelectedEpisode) -> Unit = { episode ->
        downloadCoordinator.start(episode.toPlaybackRequest())
    }
    val onCloseDetails = {
        playerRoute = null
        when {
            movieDetailRoute != null -> {
                val (detail, destination) = backFromMovieDetails(movieDetailRoute, selectedDestination)
                movieDetailMovieId = detail?.movieId
                movieDetailOrigin = detail?.origin
                selectedDestination = destination
            }
            tvDetailRoute != null -> {
                val (detail, destination) = backFromTvDetails(tvDetailRoute, selectedDestination)
                tvDetailTvId = detail?.tvId
                tvDetailOrigin = detail?.origin
                selectedDestination = destination
            }
            else -> {
                val (_, destination) = backFromMovieDetails(null, selectedDestination)
                selectedDestination = destination
            }
        }
    }
    val onClosePlayer = {
        val (_, origin) = backFromPlayer(playerRoute)
        playerRoute = null
        when (origin) {
            is PlayerOrigin.Movie -> {
                // Return to the exact originating movie detail route.
                movieDetailMovieId = origin.route.movieId
                movieDetailOrigin = origin.route.origin
                tvDetailTvId = null
                tvDetailOrigin = null
                selectedDestination = origin.route.origin
            }
            is PlayerOrigin.Tv -> {
                // Return to the exact originating TV detail route.
                tvDetailTvId = origin.route.tvId
                tvDetailOrigin = origin.route.origin
                movieDetailMovieId = null
                movieDetailOrigin = null
                selectedDestination = origin.route.origin
            }
            null -> Unit
        }
    }
    val onOpenLocalPlayer: (String) -> Unit = { recordId ->
        openLocalPlayer(recordId)?.let { route ->
            playerRoute = null
            movieDetailMovieId = null
            movieDetailOrigin = null
            tvDetailTvId = null
            tvDetailOrigin = null
            localPlayerRoute = route
        }
    }
    val onCloseLocalPlayer = {
        backFromLocalPlayer(localPlayerRoute)
        localPlayerRoute = null
        selectedDestination = CineFlowDestination.Downloads
    }

    // Centralized back handling:
    // - Player open -> handled by PlayerPlaceholderScreen (fullscreen exit first, then route exit).
    // - Details open (movie or TV) -> return to recorded origin.
    // - Normal non-Home top-level destination -> return to Home (existing behavior).
    val detailsOpen = movieDetailRoute != null || tvDetailRoute != null
    val playerOpen = playerRoute != null
    val localPlayerOpen = localPlayerRoute != null
    BackHandler(enabled = !playerOpen && !localPlayerOpen && (detailsOpen || selectedDestination != CineFlowDestination.Home)) {
        onCloseDetails()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // Search is exposed in the top app-bar area on main browsing destinations rather than
            // occupying a bottom-navigation slot. Home uses a prominent full-width entry surface;
            // other non-Search destinations keep the compact icon action.
            if (!detailsOpen && !playerOpen && !localPlayerOpen) {
                TopAppBar(
                    title = {
                        if (selectedDestination == CineFlowDestination.Home) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = CineFlowSpacing.md),
                            ) {
                                HomeSearchEntry(
                                    onClick = { selectedDestination = CineFlowDestination.Search },
                                )
                            }
                        }
                    },
                    actions = {
                        if (selectedDestination == CineFlowDestination.Downloads) {
                            DebugHarnessTopBarAction()
                        }
                        if (selectedDestination != CineFlowDestination.Home &&
                            selectedDestination != CineFlowDestination.Search
                        ) {
                            IconButton(onClick = { selectedDestination = CineFlowDestination.Search }) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = stringResource(R.string.nav_search),
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            }
        },
        bottomBar = {
            if (!detailsOpen && !playerOpen && !localPlayerOpen) {
                CineFlowBottomBar(
                    selectedDestination = selectedDestination,
                    onDestinationSelected = { selectedDestination = it },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Keep the active top-level destination composed while details/player are shown so
            // browse UI state and activity-scoped ViewModels are preserved across round trips.
            when (selectedDestination) {
                CineFlowDestination.Home -> HomeScreen(
                    onMovieClick = { movieId -> onOpenMovie(movieId, CineFlowDestination.Home) },
                    onTvClick = { tvId -> onOpenTv(tvId, CineFlowDestination.Home) },
                    modifier = Modifier.fillMaxSize(),
                )
                CineFlowDestination.Movies -> MoviesScreen(
                    onMovieClick = { movieId -> onOpenMovie(movieId, CineFlowDestination.Movies) },
                    modifier = Modifier.fillMaxSize(),
                )
                CineFlowDestination.TvShows -> TvShowsScreen(
                    onTvClick = { tvId -> onOpenTv(tvId, CineFlowDestination.TvShows) },
                    modifier = Modifier.fillMaxSize(),
                )
                CineFlowDestination.Search -> SearchScreen(
                    onMovieClick = { movieId -> onOpenMovie(movieId, CineFlowDestination.Search) },
                    onTvClick = { tvId -> onOpenTv(tvId, CineFlowDestination.Search) },
                    modifier = Modifier.fillMaxSize(),
                )
                CineFlowDestination.Watchlist -> WatchlistScreen(
                    onMovieClick = { movieId -> onOpenMovie(movieId, CineFlowDestination.Watchlist) },
                    onTvClick = { tvId -> onOpenTv(tvId, CineFlowDestination.Watchlist) },
                    modifier = Modifier.fillMaxSize(),
                )
                CineFlowDestination.Downloads -> DownloadsScreen(
                    onOpen = onOpenLocalPlayer,
                    onBrowseMovies = { selectedDestination = CineFlowDestination.Movies },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            movieDetailRoute?.let { route ->
                MovieDetailsScreen(
                    movieId = route.movieId,
                    onBack = onCloseDetails,
                    onPlay = onOpenMoviePlayer,
                    onDownload = onDownloadMovie,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            tvDetailRoute?.let { route ->
                TvDetailsPlaceholderScreen(
                    tvId = route.tvId,
                    onBack = onCloseDetails,
                    onPlayEpisode = onOpenTvPlayer,
                    onDownloadEpisode = onDownloadEpisode,
                    playerOpen = playerOpen,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            playerRoute?.let { route ->
                PlayerPlaceholderScreen(
                    request = route.request,
                    onBack = onClosePlayer,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            localPlayerRoute?.let { route ->
                LocalPlayerScreen(
                    recordId = route.recordId,
                    onBack = onCloseLocalPlayer,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun CineFlowBottomBar(
    selectedDestination: CineFlowDestination,
    onDestinationSelected: (CineFlowDestination) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        NavigationBar(
            containerColor = Color.Transparent,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            val navItems = CineFlowDestination.entries.filter { it != CineFlowDestination.Search }
            navItems.forEach { destination ->
                val label = stringResource(destination.labelRes)
                val selected = destination == selectedDestination
                NavigationBarItem(
                    selected = selected,
                    onClick = { onDestinationSelected(destination) },
                    icon = { Icon(imageVector = destination.icon, contentDescription = label) },
                    label = {
                        Text(
                            text = label,
                            maxLines = 1,
                            softWrap = false,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}
