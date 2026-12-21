package com.cineflow.app.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.vector.ImageVector
import com.cineflow.app.R

/**
 * Top-level destinations for CineFlow's bootstrap navigation.
 * Centralized here so routes, labels and icons stay consistent.
 */
enum class CineFlowDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    Home(route = "home", labelRes = R.string.nav_home, icon = Icons.Filled.Home),
    Movies(route = "movies", labelRes = R.string.nav_movies, icon = Icons.Filled.Movie),
    TvShows(route = "tv_shows", labelRes = R.string.nav_tv_shows, icon = Icons.Filled.LiveTv),
    Search(route = "search", labelRes = R.string.nav_search, icon = Icons.Filled.Search),
    Watchlist(route = "watchlist", labelRes = R.string.nav_watchlist, icon = Icons.Filled.Bookmark),
    Downloads(route = "downloads", labelRes = R.string.nav_downloads, icon = Icons.Filled.Download),
}
