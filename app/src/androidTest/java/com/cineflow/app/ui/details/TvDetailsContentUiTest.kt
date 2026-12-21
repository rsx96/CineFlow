package com.cineflow.app.ui.details

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Season
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.ui.download.DownloadUiPresentation
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.TvDetailsUiState
import com.cineflow.app.ui.presentation.TvSeasonUiState
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvDetailsContentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun showDetails(): TvShowDetails = TvShowDetails(
        id = 100,
        name = "Dark",
        overview = "A time-bending mystery.",
        seasons = listOf(
            Season(id = 1, name = "Season 1", seasonNumber = 1, episodeCount = 1),
        ),
    )

    private fun episode(): Episode = Episode(
        id = 1001,
        name = "Secrets",
        overview = "Episode overview",
        episodeNumber = 1,
        seasonNumber = 1,
    )

    private fun handoff(): SelectedEpisode = SelectedEpisode(
        tvShowId = 100,
        seasonNumber = 1,
        episodeNumber = 1,
        episodeId = 1001,
        tvShowName = "Dark",
        seasonDisplayName = "Season 1",
        episodeTitle = "Secrets",
        episodeOverview = "Episode overview",
        episodeStillPath = null,
        episodeRuntimeMinutes = 52,
        episodeAirDate = "2017-12-01",
    )

    private fun render(
        uiState: TvDetailsUiState,
        seasonUiState: TvSeasonUiState = TvSeasonUiState.None,
        selectedSeasonNumber: Int? = null,
        selectedEpisodeHandoff: SelectedEpisode? = null,
        playerOpen: Boolean = false,
        onBack: () -> Unit = {},
        onRetry: () -> Unit = {},
        onSelectSeason: (Int) -> Unit = {},
        onRetrySeason: () -> Unit = {},
        onSelectEpisode: (Episode) -> Unit = {},
        onPlayEpisode: (SelectedEpisode) -> Unit = {},
        onDownloadEpisode: (SelectedEpisode) -> Unit = {},
        downloadPresentation: DownloadUiPresentation = DownloadUiPresentation.Unavailable,
    ) {
        composeRule.setContent {
            CineFlowTheme {
                TvDetailsContent(
                    uiState = uiState,
                    seasonUiState = seasonUiState,
                    selectedSeasonNumber = selectedSeasonNumber,
                    selectedEpisodeHandoff = selectedEpisodeHandoff,
                    playerOpen = playerOpen,
                    onBack = onBack,
                    onRetry = onRetry,
                    onSelectSeason = onSelectSeason,
                    onRetrySeason = onRetrySeason,
                    onSelectEpisode = onSelectEpisode,
                    onPlayEpisode = onPlayEpisode,
                    onDownloadEpisode = onDownloadEpisode,
                    downloadPresentation = downloadPresentation,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun loadingState_showsLoadingAndBackInvokesCallback() {
        var back = 0
        render(
            uiState = TvDetailsUiState.Loading(tvId = 100),
            onBack = { back++ },
        )

        composeRule.onNodeWithText("Loading TV details.").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, back)
    }

    @Test
    fun notFoundState_showsMessage() {
        render(TvDetailsUiState.NotFound(tvId = 404))

        composeRule.onNodeWithText("TV details not found.").assertIsDisplayed()
    }

    @Test
    fun errorState_showsRetryAndInvokesCallback() {
        var retries = 0
        render(
            uiState = TvDetailsUiState.Error(tvId = 100, error = PresentationError.Network),
            onRetry = { retries++ },
        )

        composeRule.onNodeWithText("Something went wrong").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retries)
    }

    @Test
    fun successState_withSelectedEpisode_showsStickyCallbacksOnly() {
        val plays = mutableListOf<SelectedEpisode>()
        val downloads = mutableListOf<SelectedEpisode>()
        val ep = episode()
        render(
            uiState = TvDetailsUiState.Success(tvId = 100, details = showDetails()),
            seasonUiState = TvSeasonUiState.Success(seasonNumber = 1, episodes = listOf(ep)),
            selectedSeasonNumber = 1,
            selectedEpisodeHandoff = handoff(),
            onPlayEpisode = { plays += it },
            onDownloadEpisode = { downloads += it },
        )

        composeRule.onNodeWithText("Dark").assertIsDisplayed()
        composeRule.onNodeWithText("Play").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Download").assertIsDisplayed().performClick()

        assertEquals(1, plays.size)
        assertEquals(1001, plays.single().episodeId)
        assertEquals(1, downloads.size)
        assertEquals(1001, downloads.single().episodeId)
    }

    @Test
    fun seasonError_showsRetrySeasonCallback() {
        var retrySeason = 0
        render(
            uiState = TvDetailsUiState.Success(tvId = 100, details = showDetails()),
            seasonUiState = TvSeasonUiState.Error(seasonNumber = 1, error = PresentationError.Network),
            selectedSeasonNumber = 1,
            onRetrySeason = { retrySeason++ },
        )

        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retrySeason)
    }

    @Test
    fun seasonSelection_invokesCallbackWithSelectedSeasonNumber() {
        var selectedSeason: Int? = null
        val details = TvShowDetails(
            id = 100,
            name = "Dark",
            overview = "A time-bending mystery.",
            seasons = listOf(
                Season(id = 1, name = "Season 1", seasonNumber = 1, episodeCount = 1),
                Season(id = 2, name = "Season 2", seasonNumber = 2, episodeCount = 1),
            ),
        )

        render(
            uiState = TvDetailsUiState.Success(tvId = 100, details = details),
            seasonUiState = TvSeasonUiState.Success(seasonNumber = 1, episodes = listOf(episode())),
            selectedSeasonNumber = 1,
            onSelectSeason = { selectedSeason = it },
        )

        composeRule.onNodeWithText("Season 1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 2").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(2, selectedSeason)
    }

    @Test
    fun episodeSelection_invokesCallbackWithSelectedEpisode() {
        val selectedEpisodes = mutableListOf<Episode>()
        val episodes = listOf(
            episode(),
            Episode(
                id = 1002,
                name = "The Trap",
                overview = "Second episode overview",
                episodeNumber = 2,
                seasonNumber = 1,
            ),
        )

        render(
            uiState = TvDetailsUiState.Success(tvId = 100, details = showDetails()),
            seasonUiState = TvSeasonUiState.Success(seasonNumber = 1, episodes = episodes),
            selectedSeasonNumber = 1,
            onSelectEpisode = { selectedEpisodes += it },
        )

        composeRule.onNodeWithText("The Trap").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(1, selectedEpisodes.size)
        assertEquals(1002, selectedEpisodes.single().id)
    }
}
