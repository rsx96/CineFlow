package com.cineflow.app.ui.details

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.ui.download.DownloadUiPresentation
import com.cineflow.app.ui.presentation.MovieDetailsUiState
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MovieDetailsContentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun details(id: Int = 42) = MovieDetails(
        id = id,
        title = "The Odyssey",
        overview = "A sweeping epic adventure.",
        posterPath = "/poster.jpg",
        backdropPath = "/backdrop.jpg",
        releaseDate = "2026-07-17",
        runtime = 148,
        genres = listOf(Genre(12, "Adventure")),
        tagline = "Every journey demands a return.",
        voteAverage = 8.4,
    )

    private fun render(
        state: MovieDetailsUiState,
        onBack: () -> Unit = {},
        onRetry: () -> Unit = {},
        onPlay: (MoviePlaybackRequest) -> Unit = {},
        onDownload: (MoviePlaybackRequest) -> Unit = {},
        downloadPresentation: DownloadUiPresentation = DownloadUiPresentation.Unavailable,
        onToggleWatchlist: (() -> Unit)? = null,
        isWatchlistSaved: Boolean = false,
        isWatchlistBusy: Boolean = false,
        watchlistError: Boolean = false,
    ) {
        composeRule.setContent {
            CineFlowTheme {
                MovieDetailsPlaceholder(
                    uiState = state,
                    onBack = onBack,
                    onRetry = onRetry,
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
        composeRule.waitForIdle()
    }

    @Test
    fun loadingState_showsLoadingAndBackInvokesCallback() {
        var back = 0
        render(
            state = MovieDetailsUiState.Loading(movieId = 7),
            onBack = { back++ },
        )

        composeRule.onNodeWithText("Loading movie details.").assertIsDisplayed()
        composeRule.onNodeWithText("TMDB Movie ID: 7").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, back)
    }

    @Test
    fun notFoundState_showsMessage() {
        render(MovieDetailsUiState.NotFound(movieId = 404))

        composeRule.onNodeWithText("Movie details not found.").assertIsDisplayed()
        composeRule.onNodeWithText("TMDB Movie ID: 404").assertIsDisplayed()
    }

    @Test
    fun errorState_showsRetryAndInvokesCallback() {
        var retries = 0
        render(
            state = MovieDetailsUiState.Error(movieId = 9, error = PresentationError.Network),
            onRetry = { retries++ },
        )

        composeRule.onNodeWithText("Something went wrong").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retries)
    }

    @Test
    fun successState_showsContentAndPlayDownloadCallbacksOnly() {
        val playRequests = mutableListOf<MoviePlaybackRequest>()
        val downloadRequests = mutableListOf<MoviePlaybackRequest>()
        render(
            state = MovieDetailsUiState.Success(movieId = 42, details = details()),
            onPlay = { playRequests += it },
            onDownload = { downloadRequests += it },
        )

        composeRule.onNodeWithText("The Odyssey").assertIsDisplayed()
        composeRule.onNodeWithText("A sweeping epic adventure.").assertIsDisplayed()
        composeRule.onNodeWithText("Play").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Download").assertIsDisplayed().performClick()

        assertEquals(1, playRequests.size)
        assertEquals(42, playRequests.single().movieId)
        assertEquals(1, downloadRequests.size)
        assertEquals(42, downloadRequests.single().movieId)
    }

    @Test
    fun watchlistCallbacksAndError_areDisplayed() {
        var toggles = 0
        render(
            state = MovieDetailsUiState.Success(movieId = 42, details = details()),
            onToggleWatchlist = { toggles++ },
            isWatchlistSaved = false,
            watchlistError = true,
        )

        composeRule.onNodeWithText("Couldn't save. Please try again.").assertIsDisplayed()
        composeRule.onNodeWithText("Add to watchlist").performClick()
        assertEquals(1, toggles)
    }
}
